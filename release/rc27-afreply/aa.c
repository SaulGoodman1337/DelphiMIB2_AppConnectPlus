/* RC14 single translation unit: config (cfg.c, + copy key), RC7 pipeline with
 * profiler v2 and copy hook (pipeline.c), nav trace (nav.c) and phone trace
 * (phone.c, phone_trace.c), all from RC13 (4f75d2d). See aa.ld. */
#include "cfg.c"
#include "pipeline.c"
#include "nav.c"
#include "phone.c"
#include "media.c"   /* RC20 */
#include "crash.c"   /* RC22: fault handler + event ring */
#include "focus.c"   /* RC26: audio focus */
