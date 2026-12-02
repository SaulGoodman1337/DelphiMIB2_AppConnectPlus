use anyhow::{bail, Result};
use wasmtime::component::{Component, HasSelf, Linker, ResourceTable};
use wasmtime::{Config, Engine, Store, StoreLimits, StoreLimitsBuilder};
use wasmtime_wasi::{WasiCtx, WasiCtxBuilder, WasiCtxView, WasiView};

wasmtime::component::bindgen!({ path: "../../dongle-hook/wit", world: "packet-hook" });

use aa::packet::host;
use aa::packet::types::ProxyType;

struct St {
    sent: Vec<Packet>,
    replaced: Vec<Packet>,
    logs: Vec<String>,
    limits: StoreLimits,
    wasi: WasiCtx,
    table: ResourceTable,
}

impl WasiView for St {
    fn ctx(&mut self) -> WasiCtxView<'_> {
        WasiCtxView { ctx: &mut self.wasi, table: &mut self.table }
    }
}

impl host::Host for St {
    fn replace_current(&mut self, pkt: Packet) {
        self.replaced.push(pkt);
    }
    fn send(&mut self, pkt: Packet) {
        self.sent.push(pkt);
    }
    fn info(&mut self, msg: String) {
        self.logs.push(msg);
    }
    fn error(&mut self, msg: String) {
        self.logs.push(format!("ERROR {msg}"));
    }
    fn send_ws_event(&mut self, _topic: String, _payload: String) -> bool {
        true
    }
    fn rest_call(&mut self, _m: String, _p: String, _b: String) -> String {
        String::new()
    }
    fn rest_call_async(&mut self, _m: String, _p: String, _b: String) -> String {
        String::new()
    }
    fn rest_result_topic(&mut self) -> String {
        "rest".into()
    }
    fn get_config(&mut self, _name: String) -> Option<String> {
        None
    }
}

fn pkt(side: ProxyType, channel: u8, flags: u8) -> Packet {
    Packet { proxy_type: side, channel, packet_flags: flags, final_length: None, message_id: 0x8001, payload: vec![0x80, 0x01, 1, 2, 3] }
}

fn main() -> Result<()> {
    let path = std::env::args().nth(1).expect("usage: hooktest <mib2link.wasm>");
    let mut cfg = Config::new();
    cfg.async_support(false);
    cfg.wasm_component_model(true);
    cfg.epoch_interruption(true);
    let engine = Engine::new(&cfg)?;
    let component = Component::from_file(&engine, &path)?;
    let mut linker = Linker::<St>::new(&engine);
    wasmtime_wasi::p2::add_to_linker_sync(&mut linker)?;
    host::add_to_linker::<St, HasSelf<St>>(&mut linker, |s| s)?;
    // aa-proxy-rs defaults (config.rs): 5 MiB memory, 16 instances, 4 memories, 8 tables, 512 table elements;
    // packet calls get 100 epochs of 10 ms, here the epoch never advances.
    let limits = StoreLimitsBuilder::new().memory_size(5 * 1024 * 1024).instances(16).memories(4).tables(8).table_elements(512).build();
    let mut store = Store::new(&engine, St { sent: vec![], replaced: vec![], logs: vec![], limits, wasi: WasiCtxBuilder::new().build(), table: ResourceTable::new() });
    store.limiter(|s| &mut s.limits);
    store.set_epoch_deadline(100);
    let hook = PacketHook::instantiate(&mut store, &component, &linker)?;
    let ctx = ModifyContext { sensor_channel: Some(2), nav_channel: None, audio_channels: vec![4, 5] };
    let view = ConfigView { audio_max_unacked: 0, remove_tap_restriction: false, video_in_motion: false, developer_mode: false, ev: false, waze_lht_workaround: false };
    let mut n = 0;
    macro_rules! check {
        ($c:expr, $($m:tt)*) => {{ n += 1; if !$c { bail!("FAIL {}: {}", n, format!($($m)*)); } }};
    }
    let modify = |store: &mut Store<St>, p: Packet| -> Result<(Decision, Vec<Packet>)> {
        store.data_mut().sent.clear();
        let d = hook.call_modify_packet(&mut *store, &ctx, &p, view)?;
        Ok((d, std::mem::take(&mut store.data_mut().sent)))
    };

    hook.call_on_create(&mut store)?;
    check!(store.data().logs.iter().any(|l| l.contains("mib2link")), "on-create logs its name");
    check!(hook.call_custom_configs(&mut store)?.is_empty(), "no config sections");
    check!(hook.call_ws_script_handler(&mut store, "battery2", "x=1")? == "", "foreign topic is not handled");
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "?")?;
    check!(r.starts_with("ok aa=0 q=0 rx=0 tx=0"), "status query: {r}");
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "limit=80 osm")?;
    check!(r.starts_with("ok ") && r.contains(" q=1 rx=1 tx=0"), "queued: {r}");

    let (d, s) = modify(&mut store, pkt(ProxyType::HeadUnit, 3, 0x0b))?;
    check!(d == Decision::Forward && s.is_empty(), "head unit side packet never triggers a send");
    let (d, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 0, 0x03))?;
    check!(d == Decision::Forward && s.is_empty(), "plain control packet (handshake) does not trigger");
    let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 0, 0x0b))?;
    check!(s.is_empty(), "control channel packet does not trigger");
    let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 3, 0x09))?;
    check!(s.is_empty(), "first fragment does not trigger");
    let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 3, 0x08))?;
    check!(s.is_empty(), "middle fragment does not trigger");
    let (d, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 3, 0x0a))?;
    check!(d == Decision::Forward && s.len() == 1, "last fragment of a service channel triggers one frame, got {}", s.len());
    let p = &s[0];
    check!(p.channel == 0 && p.packet_flags == 0x0b && p.final_length.is_none(), "frame: channel 0, encrypted, first|last");
    check!(p.message_id == 0x4d32 && p.payload == b"\x4d\x32limit=80 osm", "frame payload = type + text: {:x?}", p.payload);
    let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 3, 0x0b))?;
    check!(s.is_empty(), "sent only once");
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "?")?;
    check!(r.starts_with("ok aa=1 q=0 rx=1 tx=1 old=0"), "status after send: {r}");

    hook.call_ws_script_handler(&mut store, "mib2link", "limit=50 osm")?;
    hook.call_ws_script_handler(&mut store, "mib2link", " limit=frei osm \n")?;
    hook.call_ws_script_handler(&mut store, "mib2link", "ping=1")?;
    let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 1, 0x0b))?;
    check!(s.len() == 2, "newest value per key: {} frames", s.len());
    check!(s[0].payload == b"\x4d\x32limit=frei osm" && s[1].payload == b"\x4d\x32ping=1", "order and trimming");

    for bad in ["", "limit", "=5", "Limit=5", "limit=5\u{e4}", "a=\x01", "abcdefghijklmnopq=1"] {
        let r = hook.call_ws_script_handler(&mut store, "mib2link", bad)?;
        check!(r.starts_with("err bad-message"), "rejected {bad:?}: {r}");
    }
    let long = format!("k={}", "x".repeat(199));
    check!(hook.call_ws_script_handler(&mut store, "mib2link", &long)?.starts_with("err bad-message"), "201 bytes rejected");
    let ok = format!("k={}", "x".repeat(198));
    check!(hook.call_ws_script_handler(&mut store, "mib2link", &ok)?.starts_with("ok "), "200 bytes accepted");
    for i in 0..7 {
        check!(hook.call_ws_script_handler(&mut store, "mib2link", &format!("k{i}=1"))?.starts_with("ok "), "queue slot {i}");
    }
    check!(hook.call_ws_script_handler(&mut store, "mib2link", "k9=1")?.starts_with("err queue-full"), "ninth key rejected");
    check!(hook.call_ws_script_handler(&mut store, "mib2link", "k3=2")?.starts_with("ok "), "known key still replaced when full");
    let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 1, 0x0b))?;
    check!(s.len() == 8 && s.iter().any(|p| p.payload == b"\x4d\x32k3=2"), "queue of 8 flushed");

    // ---- 0.2: binary requests and answers ----
    check!(store.data().replaced.is_empty(), "no packet replaced so far");
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "b:AQAH")?;   // 01 00 07 = INFO seq 7
    check!(r.starts_with("ok ") && r.contains(" bq=1 "), "binary request queued: {r}");
    let big = format!("b:{}", "A".repeat(10_800));                              // 8100 zero bytes
    check!(hook.call_ws_script_handler(&mut store, "mib2link", &big)?.starts_with("ok "), "8 KB request accepted");
    check!(hook.call_ws_script_handler(&mut store, "mib2link", &format!("b:{}", "A".repeat(11_000)))?.starts_with("err bad-length"), "too long rejected");
    check!(hook.call_ws_script_handler(&mut store, "mib2link", "b:AQ")?.starts_with("err bad-length"), "too short rejected");
    check!(hook.call_ws_script_handler(&mut store, "mib2link", "b:AQ*H")?.starts_with("err bad-base64"), "bad base64 rejected");
    let (_, s) = modify(&mut store, pkt(ProxyType::HeadUnit, 3, 0x0b))?;
    check!(s.is_empty(), "head unit packet does not send binary requests");
    let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 3, 0x0b))?;
    check!(s.len() == 2 && s[0].payload == b"\x4d\x34\x01\x00\x07" && s[0].message_id == 0x4d34 && s[0].channel == 0 && s[0].packet_flags == 0x0b,
           "binary frame: {:x?}", s.first().map(|p| &p.payload));
    check!(s[1].payload.len() == 8102, "8 KB frame intact");
    for i in 0..60 {
        let _ = hook.call_ws_script_handler(&mut store, "mib2link", &format!("b:AQA{}", (b'A' + (i % 26) as u8) as char))?;
    }
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "?")?;
    check!(r.contains(" bq=48 "), "binary queue capped at 48: {r}");
    let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 3, 0x0b))?;
    check!(s.len() == 8, "8 binary frames per phone packet: {}", s.len());
    // answer of the radio: copied to the outbox, frame replaced by a ping
    let mut ans = pkt(ProxyType::HeadUnit, 0, 0x0b);
    ans.message_id = 0x4d33;
    ans.payload = b"\x4d\x33\x01\x00\x07\x00RC43".to_vec();
    let (d, s) = modify(&mut store, ans.clone())?;
    check!(d == Decision::Forward && s.is_empty(), "answer forwarded (replaced), nothing sent");
    let rp = store.data().replaced.last().cloned();
    check!(rp.as_ref().map(|p| p.payload == b"\x00\x0b\x08\x00" && p.message_id == 0x000b && p.channel == 0 && p.packet_flags == 0x0b && p.proxy_type == ProxyType::HeadUnit).unwrap_or(false),
           "replaced by PingRequest: {:x?}", rp.map(|p| p.payload));
    let mut frag = ans.clone();
    frag.packet_flags = 0x09;
    let nrep = store.data().replaced.len();
    modify(&mut store, frag)?;
    check!(store.data().replaced.len() == nrep, "fragment of an answer is left alone");
    let mut other = pkt(ProxyType::HeadUnit, 0, 0x0b);
    other.payload = b"\x00\x0c\x08\x01".to_vec();
    modify(&mut store, other)?;
    check!(store.data().replaced.len() == nrep, "other control messages of the radio untouched");
    let mut md = ans.clone();
    md.proxy_type = ProxyType::MobileDevice;
    modify(&mut store, md)?;
    check!(store.data().replaced.len() == nrep, "0x4d33 from the phone side untouched");
    ans.payload = b"\x4d\x33\x02\x00\x08\x01xyz".to_vec();
    modify(&mut store, ans.clone())?;
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "get")?;
    check!(r == "r 2 more=0\nAQAHAFJDNDM=\nAgAIAXh5eg==", "get returns both answers in base64: {r:?}");
    check!(hook.call_ws_script_handler(&mut store, "mib2link", "get")? == "r 0 more=0", "outbox empty after get");
    ans.payload = [b"\x4d\x33\x02\x00\x09\x00".to_vec(), vec![0x55; 4000]].concat();
    for _ in 0..40 {
        modify(&mut store, ans.clone())?;
    }
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "get")?;
    check!(r.starts_with("r ") && r.len() < 100 * 1024 && !r.contains("more=0"), "get is limited in size: {}", r.len());
    let mut total: usize = r.split_whitespace().nth(1).unwrap().parse().unwrap();
    let mut gets = 1;
    loop {
        let x = hook.call_ws_script_handler(&mut store, "mib2link", "get")?;
        let k: usize = x.split_whitespace().nth(1).unwrap().parse().unwrap();
        if k == 0 { break; }
        total += k;
        gets += 1;
    }
    check!(total == 40 && gets == 3, "all 40 answers delivered over {gets} gets: {total}");
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "?")?;
    check!(r.contains(" brx=42 ") && r.contains(" blost=0"), "answer counters: {r}");

    for _ in 0..5 {
        modify(&mut store, pkt(ProxyType::MobileDevice, 3, 0x0b))?;
    }
    let r = hook.call_ws_script_handler(&mut store, "mib2link", "?")?;
    check!(r.contains(" bq=0 btx=50 "), "binary queue drained in order: {r}");

    if std::env::args().nth(2).as_deref() == Some("--age") {
        hook.call_ws_script_handler(&mut store, "mib2link", "limit=30 osm")?;
        std::thread::sleep(std::time::Duration::from_millis(10_300));
        let (_, s) = modify(&mut store, pkt(ProxyType::MobileDevice, 1, 0x0b))?;
        check!(s.is_empty(), "value older than 10 s is not sent");
        let r = hook.call_ws_script_handler(&mut store, "mib2link", "?")?;
        check!(r.contains(" old=1 "), "old counter: {r}");
    }
    hook.call_on_destroy(&mut store)?;
    println!("hooktest OK ({n} checks)");
    Ok(())
}
