/* PhoneStatus trace (#10): callback for the OEM class PhoneStatusEndpoint
 * (libautoreceiver.so.1 e14aa58d...c92d), instantiated inside AndroidAuto.
 *
 * The OEM endpoint parses 0x8001 and calls virtual slot +8 of the object at
 * endpoint+0x18 with &{records*, count, signal} (handlePhoneStatus 0x816ec,
 * docs/analysis/aa-phone-status-instantiation.md). This callback
 *   - logs one line with structure only: count, per call state, duration and
 *     the LENGTHS of number / name / number type / thumbnail. No phone number,
 *     contact name or image byte is ever written anywhere;
 *   - frees what the OEM code allocated and never frees itself: heap buffers of
 *     the four Dinkum strings per record (operator new) and the record array
 *     (operator new[], ARM EABI cookie {0x78, count} 8 bytes before records).
 * The signal word is uninitialised when the phone omits the field, so it is
 * logged raw and marked unvalidated.
 *
 * Never sends anything to the phone (0x8002 / reportAction is not used). */
typedef unsigned int u32;
typedef int s32;

typedef struct {               /* Dinkum std::string, 0x1c bytes (OEM layout) */
    u32 alloc;                 /* +0x00 */
    union { char buf[16]; char *ptr; } u;   /* +0x04, heap pointer if cap >= 16 */
    u32 size;                  /* +0x14 */
    u32 cap;                   /* +0x18 */
} oem_str;

typedef struct {               /* handlePhoneStatus record, 0x78 bytes */
    s32 state;                 /* +0x00 PhoneStatus::State 1..6 */
    oem_str number;            /* +0x04 caller_number */
    oem_str id;                /* +0x20 caller_id */
    oem_str type;              /* +0x3c caller_number_type */
    u32 duration;              /* +0x58 call_duration_seconds */
    oem_str thumb;             /* +0x5c caller_thumbnail bytes */
} oem_rec;

typedef struct { oem_rec *recs; s32 count; u32 signal; } oem_agg;

typedef char check_str[sizeof(oem_str) == 0x1c ? 1 : -1];
typedef char check_rec[sizeof(oem_rec) == 0x78 ? 1 : -1];

/* AndroidAuto PLT entries (OEM SHA-256 797264de...81e0), ARM code: called
 * through pointers so that blx switches from Thumb to ARM. */
#define oem_delete       ((void (*)(void *))0x104a40)   /* _ZdlPv */
#define oem_delete_array ((void (*)(void *))0x104908)   /* _ZdaPv */
/* Provided by the shared trace segment (ring buffer + SD logger thread). */
void trace_put(const char *line, u32 n);
u32 trace_now_ms(void);

#define PHONE_LOG_CALLS 3      /* calls described per line; count is always exact */
#define PHONE_LEN_MAX 99999    /* printed lengths are clamped: line stays < 256 bytes */
#define PHONE_COUNT_MAX 64     /* larger counts are treated as corrupt: not walked */

/* armv7-a has no divide instruction and the segment has no libgcc:
 * exact v / 10 for all 32-bit v via umull. */
static u32 phone_div10(u32 v) { return (u32)(((unsigned long long)v * 0xcccccccdu) >> 35); }

static char *phone_put_u(char *o, u32 v)
{
    char t[10];
    int n = 0;
    do { u32 q = phone_div10(v); t[n++] = (char)('0' + (v - q * 10)); v = q; } while (v);
    while (n) *o++ = t[--n];
    return o;
}

static char *phone_put_s(char *o, const char *s)
{
    while (*s) *o++ = *s++;
    return o;
}

static char *phone_put_x(char *o, u32 v)
{
    int i;
    o = phone_put_s(o, "0x");
    for (i = 28; i >= 0; i -= 4) *o++ = "0123456789abcdef"[(v >> i) & 15];
    return o;
}

static u32 phone_clamp(u32 v) { return v > PHONE_LEN_MAX ? PHONE_LEN_MAX : v; }

static void phone_free_str(oem_str *s)
{
    if (s->cap >= 16) {
        oem_delete(s->u.ptr);
        s->cap = 15; s->size = 0; s->u.buf[0] = 0;
    }
}

/* Longest line: 11 + 5 + 2 + 19 + 3 * 61 + 1 = 221 < 256 (shared ring slot). */
#define PHONE_LINE 256

/* Formats one line; separated from the callback for host tests. */
u32 phone_format(char *line, const oem_agg *a, u32 ms)
{
    char *o = line;
    s32 i, n = a->count;
    {
        u32 s = phone_div10(phone_div10(phone_div10(ms))), f = ms - s * 1000;
        u32 h = phone_div10(phone_div10(f)), t = phone_div10(f) - h * 10;
        o = phone_put_u(o, s); *o++ = '.';
        *o++ = (char)('0' + h); *o++ = (char)('0' + t); *o++ = (char)('0' + (f - phone_div10(f) * 10));
    }
    o = phone_put_s(o, " P n=");
    if (n < 0 || n > PHONE_COUNT_MAX || (n && !a->recs)) {
        o = phone_put_s(o, "bad");
        *o++ = '\n';
        return (u32)(o - line);
    }
    o = phone_put_u(o, (u32)n);
    o = phone_put_s(o, " sig_raw="); o = phone_put_x(o, a->signal);
    for (i = 0; i < n && i < PHONE_LOG_CALLS; ++i) {
        const oem_rec *r = &a->recs[i];
        o = phone_put_s(o, " [st="); o = phone_put_u(o, r->state >= 1 && r->state <= 6 ? (u32)r->state : 0);
        o = phone_put_s(o, " dur="); o = phone_put_u(o, r->duration);
        o = phone_put_s(o, " num="); o = phone_put_u(o, phone_clamp(r->number.size));
        o = phone_put_s(o, " id="); o = phone_put_u(o, phone_clamp(r->id.size));
        o = phone_put_s(o, " typ="); o = phone_put_u(o, phone_clamp(r->type.size));
        o = phone_put_s(o, " img="); o = phone_put_u(o, phone_clamp(r->thumb.size));
        *o++ = ']';
    }
    *o++ = '\n';
    return (u32)(o - line);
}

/* Releases everything handlePhoneStatus allocated for this callback. */
void phone_release(oem_agg *a)
{
    s32 i, n = a->count;
    if (!a->recs || n < 0 || n > PHONE_COUNT_MAX) return;   /* corrupt: leak, never guess */
    for (i = 0; i < n; ++i) {
        oem_rec *r = &a->recs[i];
        phone_free_str(&r->number); phone_free_str(&r->id); phone_free_str(&r->type); phone_free_str(&r->thumb);
    }
    if (((u32 *)a->recs)[-2] == 0x78 && ((u32 *)a->recs)[-1] == (u32)n)
        oem_delete_array((char *)a->recs - 8);
    a->recs = 0; a->count = 0;
}

/* --- callback object and endpoint fields ------------------------------- */
static void phone_cb_dtor(void *self) { (void)self; }   /* static object: never deleted */
static void phone_cb_status(void *self, oem_agg *a)
{
    char line[PHONE_LINE];
    (void)self;
    trace_put(line, phone_format(line, a, trace_now_ms()));
    phone_release(a);
}

typedef struct { const void *const *vtbl; } phone_cb;
static const void *const phone_cb_vtbl[3] = { (const void *)phone_cb_dtor, (const void *)phone_cb_dtor, (const void *)phone_cb_status };
static const phone_cb phone_cb_obj = { phone_cb_vtbl };   /* rodata: segment has no .data */

/* PhoneStatusEndpoint object (0x1c bytes): ProtocolEndpointBase +0..+0x10
 * (filled by the shared registration code), shared_ptr<callbacks> at
 * +0x14 (reference block) / +0x18 (object). The reference block is the shared
 * static block whose count never reaches zero, so the OEM destructor never
 * deletes our static callback. */
#define PHONE_EP_SIZE 0x1c
#define PHONE_VTBL_LIB 0x1171d8u   /* vtable for PhoneStatusEndpoint, address point +8 */
void phone_ep_init(u32 *ep, u32 lib_base, void *static_refblock)
{
    ep[0] = lib_base + PHONE_VTBL_LIB + 8;
    ep[5] = (u32)static_refblock;
    ep[6] = (u32)(void *)&phone_cb_obj;   /* OEM code only reads the vtable pointer */
}
