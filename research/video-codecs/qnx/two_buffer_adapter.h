/* Two-buffer decode/display adapter prototype (issue #27).
 *
 * Original research code. Not OEM source, not a firmware patch, not wired
 * into AndroidAuto. It wraps the host ownership model (../host/buffer_model.c)
 * with a mutex, AP-chosen frame tags and deadlines, and talks to the decoder
 * only through tba_ops, so it builds and tests without OEM headers.
 *
 * OEM contract it relies on (static evidence, see ../mcp-completion-correlation.md
 * and ../mcp-output-fence-and-output2.md):
 *  - exactly one async decode may be outstanding; a second one is lost by MCP;
 *  - the picture is written to the destination of the outstanding request;
 *  - request word msg+8 (our tag) comes back as callback word 0;
 *  - callback word 2 is the byte count written, 0 = no picture;
 *  - the notification is not a proven DMA fence; read only after it.
 * Output 1 and output 2 of the decoder mapping are the two slots.
 */
#ifndef TWO_BUFFER_ADAPTER_H
#define TWO_BUFFER_ADAPTER_H

#include <pthread.h>
#include <stddef.h>
#include <stdint.h>

typedef struct {
    /* Start one async decode of [in, in+len) into dest. tag is echoed by the
     * decoder in the output-ready callback. Return 0 if the request was sent.
     * Called with the adapter lock held: must not call back into the adapter. */
    int (*submit)(void *ctx, void *dest, uint32_t capacity,
                  const void *in, uint32_t len, uint32_t tag);
    void *ctx;
} tba_ops;

typedef enum {
    TBA_OK = 0,
    TBA_BUSY,      /* backpressure: decode outstanding or no free slot */
    TBA_EMPTY,     /* no ready frame */
    TBA_STOPPED,   /* not running (stopped, faulted or exhausted) */
    TBA_REJECTED,  /* stale, duplicate or unknown event; state unchanged */
    TBA_FAULT,     /* event quarantined a slot; external recovery needed */
    TBA_ERROR      /* invalid argument or submit failure */
} tba_status;

typedef struct {
    void *pixels;      /* slot destination, valid until tba_release() */
    uint32_t bytes, width, height;
    uint32_t tag;      /* tag of the input that produced this picture */
    uint64_t serial;   /* adapter ticket, pass back unchanged */
    unsigned slot;
} tba_frame;

typedef struct {
    uint64_t submitted, completed, no_picture, reordered;
    uint64_t late, unknown_tag, decode_timeouts, read_timeouts;
} tba_stats;

typedef struct tba_adapter tba_adapter;

/* dest/cap: output 1 and output 2 virtual mappings and sizes. Timeouts in ms. */
tba_adapter *tba_create(const tba_ops *ops, void *dest[2], const uint32_t cap[2],
                        uint32_t decode_timeout_ms, uint32_t read_timeout_ms);
void tba_destroy(tba_adapter *a);   /* only after tba_drained() or fault */

tba_status tba_start(tba_adapter *a);
tba_status tba_decode(tba_adapter *a, const void *in, uint32_t len, uint64_t now_ms);
/* From the decoder notification thread. Arguments are callback words 0, 2, 5, 6. */
tba_status tba_output_ready(tba_adapter *a, uint32_t tag, uint32_t bytes,
                            uint32_t width, uint32_t height);
tba_status tba_acquire(tba_adapter *a, tba_frame *f, uint64_t now_ms);
tba_status tba_release(tba_adapter *a, const tba_frame *f);
/* Call periodically; quarantines a slot whose deadline passed. */
tba_status tba_poll(tba_adapter *a, uint64_t now_ms);
void tba_stop(tba_adapter *a);
int tba_drained(tba_adapter *a);   /* logical gate only, not a hardware fence */
int tba_faulted(tba_adapter *a);
tba_stats tba_get_stats(tba_adapter *a);
uint64_t tba_now_ms(void);         /* CLOCK_MONOTONIC */

#endif
