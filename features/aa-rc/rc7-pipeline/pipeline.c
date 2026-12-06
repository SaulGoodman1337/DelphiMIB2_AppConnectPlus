/* RC7 candidate: two-slot decode/render pipeline for OEM AndroidAuto
 * (SHA-256 797264de...1e0, Delphi 08xx). Issue #27.
 *
 * Original code, linked at fixed addresses into the bytes of the OEM -O0
 * video decode function 0x126b88..0x126edb. Freestanding: only existing PLT
 * imports and existing internal functions are called; no new imports, no
 * file size change. Decode stays synchronous (OEM sync VP_Decode path);
 * outputs 1 and 2 alternate and a render thread copies/posts one slot while
 * the next frame decodes into the other. If output 2 is missing or thread
 * setup fails, it falls back to the OEM single-buffer behaviour.
 *
 * Invariant: the decoder never writes the slot the render thread reads.
 * decode -> wait previous render done -> hand slot to render thread -> flip.
 * Flush (0x126864) and proxy uninit (0x13e47c) call sites are redirected to
 * hooks that first wait until the render thread is idle.
 * Diagnostics logging of the OEM function is not reproduced.
 */
typedef unsigned int u32;
typedef struct { u32 w[4]; } sem_slot;   /* QNX sem_t is 8 bytes; 16 reserved */

/* AndroidAuto video object, offsets from static analysis (aa-output-buffer-selection.md) */
typedef struct {
    unsigned char ready;      /* +0x00 */
    unsigned char pad[3];
    u32 width;                /* +0x04 */
    u32 height;               /* +0x08 */
    u32 proxy;                /* +0x0c */
    unsigned char *in;        /* +0x10 */
    void *out1;               /* +0x14 */
    void *out2;               /* +0x18 */
    u32 in_cap;               /* +0x1c */
    u32 cap1;                 /* +0x20 */
    u32 cap2;                 /* +0x24 */
    u32 counter;              /* +0x28 */
    u32 unk2c;                /* +0x2c */
    u32 in_len;               /* +0x30 */
} video_obj;

typedef struct { u32 counter; void *in; u32 len; void *out; u32 cap; } vp_request;

/* Absolute addresses supplied by the linker script (OEM ELF VAs). */
extern void *oem_memcpy(void *d, const void *s, u32 n);
extern int oem_sem_init(sem_slot *s, int pshared, u32 value);
extern int oem_sem_wait(sem_slot *s);
extern int oem_sem_post(sem_slot *s);
extern int oem_pthread_create(u32 *tid, const void *attr, void *(*fn)(void *), void *arg);
extern int oem_vp_decode(u32 proxy, vp_request *req, u32 *resp, u32 timeout);
extern void oem_render(void *pixels, u32 width, u32 height);
extern int oem_flush(void *obj);
extern int oem_uninit(u32 proxy);

/* State in the zero-initialised RW extension (p_memsz grown, see builder). */
typedef struct {
    sem_slot job, done;
    int inited;          /* 0 = not yet, 1 = thread running, -1 = setup failed */
    u32 next;
    void *job_ptr;
    u32 job_w, job_h;
    u32 tid;
} pipe_state;
extern pipe_state pipe;

static void wait_sem(sem_slot *s)
{
    while (oem_sem_wait(s) != 0) { }
}

static void *render_main(void *arg)
{
    (void)arg;
    for (;;) {
        wait_sem(&pipe.job);
        oem_render(pipe.job_ptr, pipe.job_w, pipe.job_h);
        oem_sem_post(&pipe.done);
    }
    return 0;
}

static void drain(void)
{
    if (pipe.inited == 1) { wait_sem(&pipe.done); oem_sem_post(&pipe.done); }
}

static int pipeline_ready(void)
{
    if (pipe.inited == 0) {
        pipe.inited = -1;
        if (oem_sem_init(&pipe.job, 0, 0) == 0 && oem_sem_init(&pipe.done, 0, 1) == 0 &&
            oem_pthread_create(&pipe.tid, 0, render_main, 0) == 0)
            pipe.inited = 1;
    }
    return pipe.inited == 1;
}

/* Replaces 0x126b88: int decode(obj, unused, uint64 ts, data, len). */
__attribute__((section(".text.entry"), used))
int pipeline_decode(video_obj *o, u32 unused, unsigned long long ts,
                    const void *data, u32 len)
{
    vp_request req;
    u32 resp[7];
    u32 i, slot;
    int two, result = -1;
    void *dest;
    (void)unused; (void)ts;
    if (!o->proxy || !o->ready) return -1;
    oem_memcpy(o->in + o->in_len, data, len);
    o->in_len += len;
    two = o->out2 && o->cap2 && pipeline_ready();
    slot = two ? pipe.next : 0;
    dest = slot ? o->out2 : o->out1;
    req.counter = o->counter;
    req.in = o->in;
    req.len = o->in_len;
    req.out = dest;
    req.cap = slot ? o->cap2 : o->cap1;
    for (i = 0; i < 7; ++i) resp[i] = 0;
    if (oem_vp_decode(o->proxy, &req, resp, 300) == 0 && resp[2] != 0) {
        ++o->counter;
        if (two) {
            wait_sem(&pipe.done);        /* render of the other slot finished */
            pipe.job_ptr = dest;
            pipe.job_w = o->width;
            pipe.job_h = o->height;
            oem_sem_post(&pipe.job);
            pipe.next = slot ^ 1u;
        } else {
            drain();
            oem_render(dest, o->width, o->height);
        }
        result = 0;
    }
    o->in_len = 0;
    return result;
}

/* Redirect targets for bl 0x126864 (0x12567c, 0x126f20). */
__attribute__((used)) int pipeline_flush(void *obj)
{
    drain();
    return oem_flush(obj);
}

/* Redirect targets for bl 0x13e47c (0x1267b0, 0x126f30). */
__attribute__((used)) int pipeline_uninit(u32 proxy)
{
    drain();
    return oem_uninit(proxy);
}
