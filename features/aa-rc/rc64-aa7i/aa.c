/* RC14 single translation unit: config (cfg.c, + copy key), RC7 pipeline with
 * profiler v2 and copy hook (pipeline.c), nav trace (nav.c) and phone trace
 * (phone.c, phone_trace.c), all from RC13 (4f75d2d). See aa.ld. */
#include "cfg.c"
#include "pipeline.c"
#include "nav.c"
#include "phone.c"
#include "media.c"   /* RC20 */
#include "logbuf.c" /* RC45: log ring + writer thread */
#include "jitter.c" /* RC47: video arrival log */
#include "pace.c"   /* RC50: playout buffer */
#include "crash.c"   /* RC22: fault handler + event ring */
#include "tlat.c"    /* RC60: touch -> first video picture */
#include "focus.c"   /* RC26: audio focus */
#include "gps.c"     /* GPS logger */
#include "car.c"     /* RC41: vehicle sensors from the HMI extension */
#include "vim.c"     /* RC54: video in motion */
#include "bt.c"      /* RC29: Bluetooth/channel logger */
#include "six.c"     /* RC31: AA 6.x features */
#include "plat.c"    /* RC64: transport round trip by ping */
#include "link.c"    /* RC42: phone app link (control channel type 0x4d32) */
#include "radio.c"   /* radio service stage 1 */
#include "sysaudio.c" /* RC63: SYSTEM_AUDIO sink */
#include "carmedia.c" /* RC33: car local media service logger */
#include "vis.c"      /* RC48: aa_vis file for overlay services */
#include "trace.c"    /* RC36: protocol trace */
