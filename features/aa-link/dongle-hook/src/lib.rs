//! mib2link: aa-proxy-rs WASM hook (world `packet-hook`, wit/world.wit is a
//! copy of aa-proxy-rs/wit/world.wit).
//!
//! Path of one message:
//!   phone app --WebSocket /ws {"type":"script_event","topic":"mib2link",
//!   "payload":"limit=80 osm"}--> aa-proxy-rs --> `ws-script-handler` (queue)
//!   --> next `modify-packet` call of the phone side (proxy-type
//!   mobile-device) --> `host.send` = one extra frame towards the head unit:
//!   channel 0, flags ENCRYPTED|FIRST|LAST, message id 0x4D32, payload =
//!   the text. The MIB2 AndroidAuto blob (RC40, link.c) consumes that type
//!   in its control channel wrapper and never shows it to the VW library.
//!
//! aa-proxy-rs discards packets sent from `ws-script-handler` (web.rs drops
//! the effects), so the handler only queues and the packet hook sends. In
//! the phone-side proxy task `host.send` goes to the head unit (ctx.hu_tx is
//! the sender to the opposite endpoint, proxy.rs).
//!
//! 0.2 (RC43): file access for the maintenance page of the app.
//!   "b:<base64>"  binary request, queued and sent like the text messages as
//!                 control message 0x4D34 (link.c link_bin)
//!   "get"         answers of the radio collected so far: "r <n>" and one
//!                 base64 line per answer (op, seq, status, data)
//! The radio answers with control message 0x4D33 towards the phone. The hook
//! copies it into the outbox and replaces the frame by a PingRequest
//! (timestamp 0), which the phone answers like any other ping: aa-proxy-rs
//! cannot drop a packet on the read path (a WASM "drop" becomes SendBack,
//! which forwards it), so the phone never sees an unknown control message.
//!
//! Apart from that frame the hook never drops or changes a packet.

wit_bindgen::generate!({ path: "wit", world: "packet-hook" });

use aa::packet::host;
use aa::packet::types::ProxyType;
use std::sync::Mutex;
use std::time::Instant;

/// Message id on the control channel, "M2". Far away from the ids Android
/// Auto uses there (1..26).
pub const LINK_MSG_ID: u16 = 0x4D32;
pub const BIN_MSG_ID: u16 = 0x4D34;
pub const REPLY_MSG_ID: u16 = 0x4D33;
const PING_REQUEST: u16 = 0x000B;
const MAX_BIN: usize = 48;
const MAX_BIN_LEN: usize = 8200;
const BIN_PER_PACKET: usize = 8;
const MAX_OUT: usize = 256;
const MAX_GET: usize = 96 * 1024;
const TOPIC: &str = "mib2link";
const FLAG_FIRST: u8 = 1;
const FLAG_LAST: u8 = 2;
const FLAG_ENCRYPTED: u8 = 8;
const MAX_TEXT: usize = 200;
const MAX_QUEUE: usize = 8;
/// A queued value older than this is not sent any more (no AA session).
const MAX_AGE_MS: u128 = 10_000;

struct Entry {
    key: String,
    text: String,
    at: Instant,
}

struct State {
    queue: Vec<Entry>,
    bin: std::collections::VecDeque<(Vec<u8>, Instant)>,
    out: std::collections::VecDeque<Vec<u8>>,
    /// binary requests sent / answers caught / answers lost (outbox full)
    btx: u32,
    brx: u32,
    blost: u32,
    /// messages accepted from the WebSocket / frames sent to the head unit / dropped as too old
    rx: u32,
    tx: u32,
    old: u32,
    /// encrypted service channel packets seen from the phone side and from the head unit side
    md: u32,
    hu: u32,
    last_md: Option<Instant>,
}

static STATE: Mutex<State> = Mutex::new(State {
    queue: Vec::new(),
    bin: std::collections::VecDeque::new(),
    out: std::collections::VecDeque::new(),
    btx: 0,
    brx: 0,
    blost: 0,
    rx: 0,
    tx: 0,
    old: 0,
    md: 0,
    hu: 0,
    last_md: None,
});

/// "key=value": key [a-z0-9_]{1,16}, whole text printable ASCII, at most 200 bytes.
fn parse(text: &str) -> Option<(&str, &str)> {
    let t = text.trim();
    if t.is_empty() || t.len() > MAX_TEXT || !t.bytes().all(|b| (0x20..0x7f).contains(&b)) {
        return None;
    }
    let (k, v) = t.split_once('=')?;
    if k.is_empty()
        || k.len() > 16
        || !k.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'_')
    {
        return None;
    }
    Some((k, v))
}

fn status(s: &State, head: &str) -> String {
    let live = match s.last_md {
        Some(t) if t.elapsed().as_millis() < 3000 => 1,
        _ => 0,
    };
    format!(
        "{head} aa={live} q={} rx={} tx={} old={} md={} hu={} bq={} btx={} ob={} brx={} blost={}",
        s.queue.len(),
        s.rx,
        s.tx,
        s.old,
        s.md,
        s.hu,
        s.bin.len(),
        s.btx,
        s.out.len(),
        s.brx,
        s.blost
    )
}

const B64: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

fn b64_enc(d: &[u8], out: &mut String) {
    for c in d.chunks(3) {
        let n = (c[0] as u32) << 16 | (*c.get(1).unwrap_or(&0) as u32) << 8 | *c.get(2).unwrap_or(&0) as u32;
        out.push(B64[(n >> 18) as usize & 63] as char);
        out.push(B64[(n >> 12) as usize & 63] as char);
        out.push(if c.len() > 1 { B64[(n >> 6) as usize & 63] as char } else { '=' });
        out.push(if c.len() > 2 { B64[n as usize & 63] as char } else { '=' });
    }
}

fn b64_dec(t: &str) -> Option<Vec<u8>> {
    let t = t.trim().trim_end_matches('=');
    let mut out = Vec::with_capacity(t.len() * 3 / 4);
    let (mut acc, mut bits) = (0u32, 0u32);
    for b in t.bytes() {
        let v = match b {
            b'A'..=b'Z' => b - b'A',
            b'a'..=b'z' => b - b'a' + 26,
            b'0'..=b'9' => b - b'0' + 52,
            b'+' | b'-' => 62,
            b'/' | b'_' => 63,
            _ => return None,
        } as u32;
        acc = acc << 6 | v;
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push((acc >> bits) as u8);
        }
    }
    Some(out)
}

fn frame(id: u16, body: &[u8]) -> Packet {
    let mut payload = Vec::with_capacity(2 + body.len());
    payload.extend_from_slice(&id.to_be_bytes());
    payload.extend_from_slice(body);
    Packet {
        proxy_type: ProxyType::HeadUnit,
        channel: 0,
        packet_flags: FLAG_ENCRYPTED | FLAG_FIRST | FLAG_LAST,
        final_length: None,
        message_id: id,
        payload,
    }
}

struct Hook;

impl Guest for Hook {
    fn on_create() {
        host::info("mib2link 0.2 loaded: topic mib2link -> head unit ch 0 type 0x4d32/0x4d34, answers 0x4d33");
    }

    fn on_destroy() {}

    fn custom_configs() -> Vec<CustomConfigSection> {
        Vec::new()
    }

    fn on_config_changed(_name: String, _value: String) {}

    fn modify_packet(_ctx: ModifyContext, pkt: Packet, _cfg: ConfigView) -> Decision {
        // RC43 answer of the radio on its way to the phone: keep it, hand a ping on
        if pkt.proxy_type == ProxyType::HeadUnit
            && pkt.channel == 0
            && pkt.packet_flags & (FLAG_FIRST | FLAG_LAST) == (FLAG_FIRST | FLAG_LAST)
            && pkt.payload.len() >= 6
            && pkt.payload[0..2] == REPLY_MSG_ID.to_be_bytes()
        {
            {
                let mut s = STATE.lock().unwrap();
                if s.out.len() < MAX_OUT {
                    s.out.push_back(pkt.payload[2..].to_vec());
                    s.brx = s.brx.wrapping_add(1);
                } else {
                    s.blost = s.blost.wrapping_add(1);
                }
            }
            let mut ping = frame(PING_REQUEST, &[0x08, 0x00]);
            ping.proxy_type = pkt.proxy_type;
            ping.packet_flags = pkt.packet_flags;
            host::replace_current(&ping);
            return Decision::Forward;
        }
        // Only an encrypted, complete (or last) frame of a service channel proves
        // that the TLS session to both sides is up and no fragment of this
        // channel is in flight on our side.
        let ready = pkt.channel != 0
            && pkt.packet_flags & FLAG_ENCRYPTED != 0
            && pkt.packet_flags & FLAG_LAST != 0;
        if !ready {
            return Decision::Forward;
        }
        let mut out = Vec::new();
        let mut bins: Vec<Vec<u8>> = Vec::new();
        {
            let mut s = STATE.lock().unwrap();
            match pkt.proxy_type {
                ProxyType::HeadUnit => {
                    s.hu = s.hu.wrapping_add(1);
                    return Decision::Forward;
                }
                ProxyType::MobileDevice => {
                    s.md = s.md.wrapping_add(1);
                    s.last_md = Some(Instant::now());
                }
            }
            if s.queue.is_empty() && s.bin.is_empty() {
                return Decision::Forward;
            }
            let mut nb = 0;
            while nb < BIN_PER_PACKET {
                let Some((b, at)) = s.bin.pop_front() else { break };
                if at.elapsed().as_millis() > MAX_AGE_MS {
                    s.old = s.old.wrapping_add(1);
                    continue;
                }
                s.btx = s.btx.wrapping_add(1);
                bins.push(b);
                nb += 1;
            }
            for e in std::mem::take(&mut s.queue) {
                if e.at.elapsed().as_millis() > MAX_AGE_MS {
                    s.old = s.old.wrapping_add(1);
                    continue;
                }
                s.tx = s.tx.wrapping_add(1);
                out.push(e.text);
            }
        }
        for text in out {
            host::send(&frame(LINK_MSG_ID, text.as_bytes()));
        }
        for b in bins {
            host::send(&frame(BIN_MSG_ID, &b));
        }
        Decision::Forward
    }

    /// Returns "" for foreign topics (aa-proxy-rs then treats the event as not handled).
    fn ws_script_handler(topic: String, payload: String) -> String {
        if topic != TOPIC {
            return String::new();
        }
        let mut s = STATE.lock().unwrap();
        let t = payload.trim();
        if t == "?" {
            return status(&s, "ok");
        }
        if t == "get" {
            let mut r = String::new();
            let mut n = 0;
            while let Some(a) = s.out.front() {
                if !r.is_empty() && r.len() + a.len() * 4 / 3 + 8 > MAX_GET {
                    break;
                }
                let a = s.out.pop_front().unwrap();
                r.push('\n');
                b64_enc(&a, &mut r);
                n += 1;
            }
            return format!("r {n} more={}{}", s.out.len(), r);
        }
        if let Some(b) = t.strip_prefix("b:") {
            let Some(d) = b64_dec(b) else { return status(&s, "err bad-base64") };
            if d.len() < 3 || d.len() > MAX_BIN_LEN {
                return status(&s, "err bad-length");
            }
            if s.bin.len() >= MAX_BIN {
                return status(&s, "err queue-full");
            }
            s.bin.push_back((d, Instant::now()));
            return status(&s, "ok");
        }
        let Some((key, _)) = parse(&payload) else {
            return status(&s, "err bad-message");
        };
        let e = Entry { key: key.to_string(), text: payload.trim().to_string(), at: Instant::now() };
        s.rx = s.rx.wrapping_add(1);
        // one pending value per key: the newest wins
        if let Some(old) = s.queue.iter_mut().find(|q| q.key == e.key) {
            *old = e;
        } else if s.queue.len() < MAX_QUEUE {
            s.queue.push(e);
        } else {
            return status(&s, "err queue-full");
        }
        status(&s, "ok")
    }
}

export!(Hook);
