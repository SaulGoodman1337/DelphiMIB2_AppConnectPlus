#!/usr/bin/env python3
"""RC64-AA7I: RC63-AA7H plus plat= (plat.c: transport round trip radio <-> phone by the protocol ping. PingRequest {timestamp = now_us | kind << 32} through MessageRouter::queueOutgoing behind every touch DOWN (kind 1, six_touch, at most every 200 ms, only with a picture in the last second and a live ChannelManager pointer) and behind every PingRequest of the phone (kind 2, six_route); the matching PingResponse is taken out in six_route and written to plat.log as rtt; cfg BUF_SIZE 1440 -> 1432 for the key and the state pointer directly after buf). No new call site, no new lib address. Measurement RC for the latency review of the whole chain (Daniel 09.12.2026). RC63-AA7H was: RC62-AA7G plus dr= (car.c car_dr: SensorSource::reportDeadReckoningData lib 0x87c74, sensor type 14 added to the SDR with car=1; steering angle from /ramdisk/sdmods/rvc steer_deg10 (aacar rvc=1), wheel_speed_e3 x4 = vehicle speed of the OEM speed report; sent from the GPS rate thread inside the gps_tick live/busy gate at gps_rate per second; carsens.log D lines; dr=2 mirrors the steering sign) and sysaudio= (sysaudio.c: third lib AudioSink, AudioStreamType SYSTEM_AUDIO 16000/16/1, built with the OEM ctor 0x1217e8, registered per GalReceiver after the radio service, every frame acked at once; its PCM is mixed in place into the AA media data (rx_media_data, 16k -> 48k stereo) or, without media, into the guidance data (rx_guid_data); wish list item 5, F5 c). cfg BUF_SIZE 1452 -> 1440 for dr, sysaudio and the sysaudio state pointer. No new call site. Test RC for wish list item 12 (Daniel 09.12.2026 F4 b). RC62-AA7G was: RC61-AA7F plus radio send gate (radio.c radio_cm: no send after MessageRouter::shutdown, crash 09.12.2026 08:01). RC61-AA7F: RC60-AA7E plus vkeep= (six.c vk_*: the radio menu hides the AA window via OEM 0x11d590 instead of sending video focus NATIVE to the phone; the phone keeps streaming, the decoder keeps running, back to AA = window visible again; after vkeep seconds hidden the real NATIVE goes out from the video receive thread (OEM behaviour from then on); every GalReceiver start makes the window visible again (0x1765c8); aa6.log K vkeep lines) and the playback log (vtable 0x175d10 slots +0x18/+0x1c -> vk_pstart/vk_pstop: aa6.log P S/R/X/D lines). Code segment limit 0x14000 -> 0x18000 (nothing is mapped behind 0x200000). cfg BUF_SIZE 1456 -> 1452 for the key. No new call site. RC60-AA7E was: RC59-AA7D plus tlat= (tlat.c: touch round trip log. six_touch writes a T line when InputSource::reportTouch is called (DOWN/UP/POINTER, first MOVE after DOWN), pipeline_decode writes a V line for the first video picture after it: rt = radio -> phone -> radio up to the decoder input, gap = time since the picture before; S summary every 10 s; <card>/mods/log/tlat.log through the log ring). No new call site; tlat=1 alone also installs the reportTouch GOT hook. cfg pointer tlat directly after buf (BUF_SIZE 1464 -> 1456). RC59-AA7D was: RC58-AA7C plus clear text link answers for the aa-proxy-rs patch plain_link (link.c: "plain=1" from the dongle -> hello answer op 0 and every 0x4d33 answer through MessageRouter::queueOutgoingUnencrypted lib 0x7f758 until the next session start; app <-> radio link through the dongle WITHOUT MITM). No new call site, no new aa.cfg key. RC58-AA7C was: RC57-AA7B plus guidduck only on UNSOLICITED VW losses (solicited LOSS at call start reached the phone as CAN_DUCK -> no call audio, drive 05.12. evening). RC57-AA7B was: RC56-AA7A plus the control channel wrapper per session (six_ctl: the Controller at gal+0xd20 is rebuilt with every GalReceiver, RC31..RC56 wrapped it only in the first session, so link/battery/U lines were dead from session 2 on; aa6.log R lines, aalink.log S line per session). No new call site. RC56-AA7A was: RC55-AA6Z plus guidduck= (focus.c: while guidance data arrived in the last 2.5 s, VW LOSS/LOSS_TRANSIENT goes to the phone as LOSS_TRANSIENT_CAN_DUCK so Spotify keeps playing ducked; media.log "G on" line per nav prompt; rx_guid_data stamps the prompt). No new call site. RC55-AA6Z was: RC54-AA6Y plus par= (pixelAspectRatioE4 override in cfg_video, OEM 10000; for dpi=130 par=11800: Gboard phone layout with roughly the width of dpi 110). No new call site, only cfg.c. RC55-AA6Z was: RC53-AA6X plus vim= (video in motion in the radio, vim.c: GOT reportDrivingStatusData 0x1761cc, reportGearData 0x176410, reportGyroscopeData 0x176480; speed/location via gps.c, parking brake via car.c; no sensor stripped). No new call site. RC53-AA6X was: RC52-AA6W plus VW tuner state to the phone (aa_radio.state, radio_main thread), play/pause requests, radio=4 frequency step arrows. RC52 was: RC51-AA6V plus AM band group, favorites = VW presets (aa_radio.fav), frequency search. RC51 was: RC50-AA6U plus radio API v2 (radio=3: RadioService.bands in the SDR, program list 0x801A, favorites 0x8020, station 0x801B, v2 requests). Previous header:
shown by a thread of our own at phone timestamp + fixed delay; default off).
RC49-AA6T was: RC48-AA6S with aa_vis driven by the video focus (six_vfocus)
instead of the OEM visibility handler, which the HMI never calls (device log
2026-12-03); call site 0x112ed8 is OEM again.
RC48-AA6S was: RC47-AA6R plus /ramdisk/sdmods/aa_vis (vis.c: HMI visibility
of the AA window and video running, for overlay services; two new call sites
0x112eb0, 0x112ed8).
RC47-AA6R was: RC46-AA6Q plus jitter= (jitter.log: phone media timestamp and
arrival time per video packet, to locate stutter before the decoder).
RC46-AA6Q was: RC45-AA6P plus the new card layout (aa.cfg fallback and
radio.txt in mods/config, old mods/aa paths as second fallback).
RC45-AA6P was: RC44-AA6N plus logbuf= (logs through a RAM ring and a writer
thread, logio.log measures the card) and cpu= (AA threads bound to one core).
RC44-AA6N was: RC43-AA6M plus the sensor teardown fix (car values are sent from
the OEM sensor thread, the GPS rate thread pauses while the video is down).
RC43-AA6M was: RC42-AA6L plus maintenance and debug through the app link
(link.c): binary requests 0x4d34 (INFO/READ/OPENW/WRITE/CLOSE/REMOVE/LIST/MKDIR
on the card and /ramdisk/sdmods, answers 0x4d33 through MessageRouter::
queueOutgoing), text keys nav= (line for nav.log -> aanav) and ram= (file on
the ramdisk), SIGABRT in crash.c. Code segment limit 0x14000. PLT stubs
remove/fopen/fseek/fread/fclose. No new call site.
RC42-AA6L: RC41-AA6C plus the phone app link (link.c, link=1): control channel
message type 0x4d32 from the aa-proxy-rs hook -> /ramdisk/sdmods/aaapp/limit.txt,
log aalink.log. Runtime only (six_route), no new call site; mkdir PLT 0x104a28.
RC41-AA6C: RC39-AA6F plus vehicle sensors from the HMI extension (car.c).
RC39: RC38-AA6G plus compass, CallAvailabilityStatus, ServiceDiscoveryUpdate, UpdateUiConfigRequest.
RC38: RC37-AA6S plus phone_gps (car position sensors hidden from the phone).
RC37: RC36-AA6T plus four service list additions (vr_media, car_name, ping_to, fuel).

RC36 was: RC35-AA6U plus the protocol trace (trace=1, aatrace.log, trace.c).

RC35 was: RC34-AA6R2 plus the video channel wrapper for the phone message 0x8011
(UpdateHuUiConfigRequest, huui=1 log, huui=2 log + empty 0x8012 reply).

RC34 was: RC33-AA6M plus radio stage 2 and two fixes from the first device log.

RC34: (1) all modules register again when a new GalReceiver is built at the
old address (sessions 3+ lost nav/phone/media/radio). (2) carmedia accepts the
AA PLT stubs in the base vtable (was "unexpected library" on the device).
(3) radio=2: RadioStateNotification on channel open and answers to all radio
API v1 requests, station list from mods/aa/radio.txt. No new call site.

RC33-AA6M: RC32-AA6R plus fixes and the car local media logger.

RC33: (1) lib GOT ChannelManager::queueOutgoing (lib+0x11b64c) -> six_cmq: the
ChannelOpenResponse never passed MessageRouter::queueOutgoing, so RC31/RC32
never cleared the SDR safety mark (fallback from the third session of a radio
start on) and never sent ByeBye. (2) The fallback SDR drops our radio service.
(3) carmedia.c: cmedia=1 registers a plain endpoint and six.c appends
Service {id, 16 car_local_media_service {}}; raw log cmedia.log. Runtime
hooks only, no new call site.

RC32-AA6R: RC31-AA6 plus radio.c (lib RadioEndpoint registered, stage 1 logger, protocol thread).

RC31-AA6: RC30-Nav plus six.c (AA 6.x features as modules: touch cancel,
UI insets/theme/hidden elements, Material You flag, 48 kHz guidance, phone
battery + ByeBye POWER_DOWN on EV_SYSTEM_SHUTDOWN). Two new call sites:
0x11e8c4 (guidance sink ctor 0x12196c -> six_guid) and 0x1124e4
(DTS_Client_Get_Frontend in the EV_SYSTEM_SHUTDOWN case -> six_shutdown).
Runtime hooks: AA GOT reportTouch/setVideoFocus, lib GOT queueOutgoing,
Controller object vptr (copy). Code segment may grow to 0x10000.

RC30-Nav: RC29-BT plus raw "L" logging of legacy nav msgs 0x8003-5 (6.x parse debug):
runtime hooks only (AA GOT BluetoothEndpoint calls, ProtocolEndpointBase
onChannelOpened/Closed, RW vtable slots 0x175e18 pairing request and
0x175f08 service discovery). No new call site.

RC28-GPS: RC27-AFReply plus the GPS logger (gps.c, gps=1): nav_gal_start
redirects the GOT slots of SensorSource::reportLocationData (0x1763e8) and
reportGpsSatelliteData (0x17641c) to gps_loc/gps_sat (log to gps.log, then
the library function with unchanged arguments). No new call site.

RC27-AFReply: RC26-AFocus plus bl Server::setAudioFocusToPhone at
0x1135bc -> af_vw (log + remember the VW focus state, count states the OEM
drops before the sink is ready); af_req answers a phone focus request at
once with the remembered VW gain when afocus has bit 2.

RC26-AFocus: RC25-RxPrio plus audio focus logging and afocus= (aa.cfg):
bl Controller::setAudioFocus at 0x120dfc -> af_set (LOSS sent as
LOSS_TRANSIENT with afocus=1), audioFocusRequestCallback vtable slot
0x175f28 -> af_req (log, then OEM 0x134700). Against the music stopping by
itself after connecting.

RC25-RxPrio: RC24-FocusFix plus rxprio= (aa.cfg): the two audio sink
callback vtable slots (+0xc, data available; media 0x175d7c, guidance
0x175de4) point to rx_media_data/rx_guid_data, which raise the calling
library thread (USB receive/route path) once to a fixed SCHED_RR priority
and then jump to the OEM callbacks 0x1276fc/0x128b84. Off without the key.

RC24-FocusFix: RC23-CfgHeap plus a wrapper on the OEM blank call in the
video deinit (bl 0x11d124 at 0x127040 -> video_blank): after a zero copy
teardown the blank memset on the freed decoder buffer is skipped and only
the window cleanup 0x11cfb8 runs. Fixes the SIGSEGV in memset (lr 0x11d240)
when AA loses the screen with copy=4. Built like RC23, one more call site.

RC23-CfgHeap: RC22-CrashLog plus aa.cfg read into a 16 KiB heap buffer
(no more ~1.7 KB read limit) and the media thread's channel 11 route
wrapper (media_route, media-route.patch 081d2ce). Built like RC22.

RC22-CrashLog: RC21-NavRoute plus a fault handler and an event ring
(crash.c). On SIGSEGV/SIGBUS/SIGILL/SIGFPE it writes registers, siginfo,
stack, backtrace candidates, video/zero-copy state and the last 512 video
path events to <card>/mods/log/crash.log, then lets the default action run.
The RW state pointer uses the last free word 0x176ffc. Built like RC21.

RC21-NavRoute: RC20-Media plus a routeMessage wrapper on the nav trace
endpoint (nav.c, nav_route). Unknown nav message types (protocol 1.6/1.7
phones) are logged raw to nav.log ("U type=.. len=.. hex=..") and
acknowledged, so MessageRouter::sendUnexpectedMessage is never reached
(device crash loop 2026-11-30 on channel 9). Built exactly like RC20-Media
(reference text below), only the code blob differs.

RC20-Media: RC19-ZeroCopy plus the media metadata endpoint (media.c,
issues #4/#9). Input is the exact RC19 binary. Its appended code segment
(VA 0x200000) is replaced by the RC20 blob, every call site that RC19
redirected is re-pointed from the RC19 symbol addresses (rc19.sym) to the new
ones (aa.sym), and the code program header gets the new size. The RC20 code
is larger than 0x4000, which only matters for the segment size: nothing is
mapped behind 0x200000. RW state is unchanged except that the media state
pointer uses the former zc slack at 0x176ff8 (inside the RC18/RC19 p_memsz).
No new imports, no other byte changes. Bench candidate, not device-tested.
"""
import argparse
import hashlib
import json
import shutil
import struct
from pathlib import Path

HERE = Path(__file__).resolve().parent

RC19_SHA = '379acb024747b7ceba9893b36bf9bc682e02ac4e17354e9a33fa2541ed907a89'
RC19_SIZE = 498509
RC19_BLOB_SHA = '650cbbc34dc26545c4480c58362193f74d18a7ec7b119ed1182d7d6ee83b6ddf'
BLOB_SHA = 'acaf447e9f05f93a50ef2c23948ed224ad46184d9c7810c401c62ae4916c8e15'

VA_BASE, PAGE = 0x100000, 0x1000
CODE_VA, CODE_OFF, CODE_MAX = 0x200000, 0x76000, 0x18000   # RC61: was 0x14000
PHDR_OFF, PHDR_SIZE, CODE_INDEX = 0x34, 0x20, 5

# every redirected ARM bl in RC19 (VA, symbol)
CALLS = [
    (0x1252dc, 'pipeline_decode'),
    (0x12567c, 'pipeline_flush'), (0x126f20, 'pipeline_flush'),
    (0x1267b0, 'pipeline_uninit'), (0x126f30, 'pipeline_uninit'),
    (0x124d98, 'cfg_credits'), (0x125010, 'cfg_video'),
    (0x120cc4, 'cfg_car'), (0x120d08, 'cfg_hu'),
    (0x11eb94, 'nav_gal_start'),
    (0x11d498, 'copy_hook'),
    (0x11ce6c, 'win_buffers'),
]
# RC24: new call site, OEM target in RC19 (not redirected there)
NEW_CALLS = [(0x127040, 0x11d124, 'video_blank'), (0x120dfc, 0x104b0c, 'af_set'),
             (0x1135bc, 0x11976c, 'af_vw'),
             (0x11e8c4, 0x12196c, 'six_guid'), (0x1124e4, 0x104b78, 'six_shutdown'),   # RC31
             (0x112eb0, 0x11d678, 'vis_z')]   # RC48; RC49: 0x112ed8 no longer redirected
# RC25: vtable slots in the RW segment (VA, OEM value, symbol)
VTABLE = [(0x175d7c, 0x1276fc, 'rx_media_data'), (0x175de4, 0x128b84, 'rx_guid_data'),
          (0x175f28, 0x134700, 'af_req'),
          (0x175d28, 0x1254e4, 'vk_pstart'), (0x175d2c, 0x1255d0, 'vk_pstop')]   # RC61 video sink playbackStart/Stop
RW_VA, RW_OFF = 0x175bfc, 0x74bfc
STATE = {'pipe': 0x176740, 'prof': 0x176778, 'cfg_state': 0x176890, 'nav': 0x176f9c,
         'phone': 0x176fa0, 'stream': 0x176fa4, 'zc': 0x176fd8, 'media': 0x176ff8,
         'crash': 0x176ffc}


def sha(b):
    return hashlib.sha256(b).hexdigest()


def bl(at, target):
    if target & 1:
        raise ValueError('Thumb target')
    return struct.pack('<I', 0xeb000000 | (((target - at - 8) >> 2) & 0xffffff))


def syms(path):
    out = {}
    for line in Path(path).read_text().split('\n'):
        if line.strip():
            name, addr = line.split()
            out[name] = int(addr, 16)
    return out


def build(rc19):
    if len(rc19) != RC19_SIZE or sha(rc19) != RC19_SHA:
        raise ValueError('Not the documented RC19-ZeroCopy binary')
    if sha(rc19[CODE_OFF:]) != RC19_BLOB_SHA:
        raise ValueError('Unexpected RC19 code segment')
    old, new = syms(HERE / 'rc19.sym'), syms(HERE / 'aa.sym')
    blob = (HERE / 'aa.bin').read_bytes()
    if BLOB_SHA and sha(blob) != BLOB_SHA:
        raise ValueError('aa.bin does not match the documented build')
    if len(blob) > CODE_MAX or new['pipeline_decode'] != CODE_VA:
        raise ValueError('unexpected code layout')
    for k, v in STATE.items():
        if new.get(k) != v:
            raise ValueError(f'unexpected state layout: {k}')
    out = bytearray(rc19[:CODE_OFF])
    for at, name in CALLS:
        o = at - VA_BASE
        if bytes(out[o:o + 4]) != bl(at, old[name]):
            raise ValueError(f'Unexpected instruction at {at:#x}')
        out[o:o + 4] = bl(at, new[name])
    for at, oem, name in NEW_CALLS:
        o = at - VA_BASE
        if bytes(out[o:o + 4]) != bl(at, oem):
            raise ValueError(f'Unexpected instruction at {at:#x}')
        out[o:o + 4] = bl(at, new[name])
    for va, oem, name in VTABLE:
        o = va - RW_VA + RW_OFF
        if struct.unpack_from('<I', out, o)[0] != oem:
            raise ValueError(f'Unexpected vtable entry at {va:#x}')
        struct.pack_into('<I', out, o, new[name])
    ph = PHDR_OFF + CODE_INDEX * PHDR_SIZE
    n19 = RC19_SIZE - CODE_OFF
    if struct.unpack_from('<8I', out, ph) != (1, CODE_OFF, CODE_VA, CODE_VA, n19, n19, 5, PAGE):
        raise ValueError('Unexpected code program header')
    struct.pack_into('<8I', out, ph, 1, CODE_OFF, CODE_VA, CODE_VA, len(blob), len(blob), 5, PAGE)
    out += blob
    return bytes(out)


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('rc19', type=Path, help='AndroidAuto.RC19-ZeroCopy')
    ap.add_argument('output', type=Path, help='new directory for the SD card')
    args = ap.parse_args()
    rc27 = build(args.rc19.read_bytes())
    out = args.output
    (out / 'mods' / 'bin' / 'aa').mkdir(parents=True, exist_ok=False)
    (out / 'mods' / 'config').mkdir(parents=True)
    (out / 'mods' / 'bin' / 'aa' / 'AndroidAuto.RC64-AA7I').write_bytes(rc27)
    shutil.copy(HERE / 'aa.cfg', out / 'mods' / 'config' / 'aa.cfg')
    shutil.copy(HERE / 'radio.txt', out / 'mods' / 'config' / 'radio.txt')
    shutil.copy(HERE / 'README-DE.md', out / 'README-DE.md')
    shutil.copy(HERE / 'menu_rc56.py', out / 'menu_rc56.py')
    manifest = {
        'status': 'BENCH CANDIDATE; STATIC CHECK; NOT DEVICE-TESTED',
        'AndroidAuto.RC64-AA7I': {'bytes': len(rc27), 'sha256': sha(rc27)},
        'base': {'AndroidAuto.RC19-ZeroCopy': RC19_SHA},
        'aa_bin_sha256': sha((HERE / 'aa.bin').read_bytes()),
        'config': 'mods/config/aa.cfg: RC64 plat= (0 off, 1 ping round trip radio <-> phone with every touch DOWN and after every phone ping; plat.log P/S lines); RC63 sysaudio= (0 off, 1 own SYSTEM_AUDIO sink mixed into AA media/guidance; sysaudio.log) dr= (0 off, 1 dead reckoning to the phone, 2 same with mirrored steering sign; needs car=1, gps=1, gps_rate>=2; carsens.log D lines); RC62 no new keys (radio: nothing sent after the session ended, radio.log D line); RC61 vkeep= (0 = OEM, 1..3600 s the phone keeps streaming while the radio menu is shown; aa6.log K vkeep / P lines); RC60 tlat= (1 = tlat.log: touch -> first video picture); RC59 no new keys (link=1 also answers in clear text after plain=1 from aa-proxy-rs plain_link); RC58 no new keys (guidduck only on unsolicited losses); RC57 no new keys (aa6.log R ctl rewrap, aalink.log S session with link=1); RC56 guidduck= (1 = nav prompt ducks instead of pausing the phone media; media.log G lines); RC55 par= (pixel aspect ratio x10000, 5000..20000, missing = OEM 10000); RC54 vim= (0 off, 1 driving status/gear/parking brake, 2 + speed and gyro 0 (default), 3 + GPS speed/bearing 0; vim.log); RC53 radio=4 (arrows step the frequency, default); RC52 no new keys (radio=3 now FM+AM, favorites from /ramdisk/sdmods/aa_radio.fav); RC51 radio=3 (radio API v2); (RC46: new card layout, mods/aa/aa.cfg and mods/aa/radio.txt still read as fallback): RC50 pace= (jitter.log P lines); RC47 jitter= (jitter.log); RC45 logbuf= (logio.log) cpu= (crash.log '# cpu' lines); RC44 no new keys (car/gps teardown fix); RC43 link= also binary requests and nav=/ram= keys; RC42 link= (aalink.log); RC41 car= (carsens.log); RC39 compass= call_avail= sdu= ui_upd=; RC38 nav_back= gps_rate= gps_lead= phone_gps=; RC37 vr_media= car_name= ping_to= fuel=; RC36 trace= (aatrace.log); RC35 huui= (aa6.log H lines); RC34 radio=2 answers the phone (mods/config/radio.txt); RC33 adds cmedia= (cmedia.log); RC32 radio= (radio.log); RC31 keys touch touch_to ui ui_l ui_t ui_r ui_b ui_theme ui_hide myou guid48 bye (aa6.log)',
    }
    (out / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    print('AndroidAuto.RC64-AA7I', sha(rc27), len(rc27))


if __name__ == '__main__':
    main()
