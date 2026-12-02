#include "ap_trace.h"
#include <assert.h>
#include <stdlib.h>

int main(void) {
    ap_trace t;
    ap_frame storage[61], f;
    unsigned i;
    assert(ap_init(&t,storage,61,AP_AA,"synthetic") == 0);
    assert(ap_init(&t,storage,61,AP_AA,"invalid,session") == -1);
    for (i=0;i<64;++i) {
        uint64_t base = (uint64_t)i*1000000000ULL/60;
        assert(!ap_begin_at(&t,&f,10000,base));
        assert(!ap_mark_at(&f,AP_DECODE_START,base+1000000));
        assert(!ap_mark_at(&f,AP_DECODE_END,base+5000000));
        assert(!ap_mark_at(&f,AP_COPY_START,base+5000000));
        assert(!ap_mark_at(&f,AP_COPY_END,base+6000000));
        assert(!ap_mark_at(&f,AP_POST_START,base+6000000));
        assert(!ap_mark_at(&f,AP_POST_END,base+8000000));
        assert(!ap_mark_at(&f,AP_ACK,base+9000000));
        assert(ap_mark_at(&f,AP_ACK,base+9000001)==-1);
        assert(ap_mark_at(&f,AP_PRESENT,base+9000001)==-1);
        assert(!ap_finish(&t,&f,AP_OK));
    }
    assert(t.count==61 && t.overwritten==3 && t.rejected==0);
    assert(!ap_begin_at(&t,&f,100,2000000000ULL));
    assert(!ap_mark_at(&f,AP_DECODE_START,1));
    assert(ap_finish(&t,&f,AP_UNKNOWN)==-1 && t.rejected==1);
    assert(!ap_export_csv(&t,stdout));
    assert(!ap_export_meta(&t,stderr));
    assert(!fflush(stdout) && !fflush(stderr));
    assert(!ap_init(&t,storage,61,AP_CP,"cp"));
    assert(!ap_begin_at(&t,&f,100,100));
    assert(!ap_mark_at(&f,AP_ACK,101));
    assert(ap_finish(&t,&f,AP_UNKNOWN)==-1);
    assert(!ap_begin_at(&t,&f,100,100));
    assert(ap_finish(&t,&f,AP_OK)==-1);
    assert(!ap_begin_at(&t,&f,100,100));
    assert(!ap_finish(&t,&f,AP_NO_OUTPUT));
    assert(ap_finish(&t,&f,AP_NO_OUTPUT)==-1);
    assert(!ap_begin_at(&t,&f,100,AP_MISSING));
    assert(ap_finish(&t,&f,AP_UNKNOWN)==-1);
    assert(ap_now()!=AP_MISSING);
    return 0;
}
