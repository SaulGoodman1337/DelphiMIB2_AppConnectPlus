/*
 * chipid - liest die Chip-Kennung des DRA74x (Jacinto 6) NUR LESEND und gibt eine Zeile aus.
 *   CTRL_WKUP_STD_FUSE_DIE_ID_0..3  0x4AE0C200 / C208 / C20C / C210  (eindeutige Die-ID, eFuse)
 *   CTRL_WKUP_ID_CODE               0x4AE0C204                        (Bauteil + Silizium-Revision)
 *   CTRL_CORE_STATUS                0x4A002134, Bits 8:6 DEVICE_TYPE  (0 TEST, 1 EMU, 2 HS, 3 GP)
 * Abbildung mit mmap_device_memory(PROT_READ|PROT_NOCACHE), es wird nichts geschrieben.
 * Ausgabe: die_id0=0x.. id_code=0x.. die_id1=0x.. die_id2=0x.. die_id3=0x.. core_status=0x.. device_type=GP
 * Exit 0 ok, 1 Abbildung fehlgeschlagen.
 */
#include <stdint.h>
extern int write(int, const void *, unsigned);
extern void *mmap_device_memory(void *, unsigned, int, int, uint64_t);
extern int munmap_device_memory(void *, unsigned);
#define PROT_READ    0x0100
#define PROT_NOCACHE 0x0800
#define MAP_FAILED   ((void *)-1)

static char buf[256];
static int n;
static void put(const char *s) { while (*s && n < (int)sizeof buf - 2) buf[n++] = *s++; }
static void hex(uint32_t v) {
    int i; put("0x");
    for (i = 28; i >= 0; i -= 4) { char c = "0123456789abcdef"[(v >> i) & 15]; buf[n++] = c; }
}
static int map_read(uint64_t page, const unsigned *off, uint32_t *out, int cnt) {
    volatile uint32_t *p = mmap_device_memory(0, 0x1000, PROT_READ | PROT_NOCACHE, 0, page);
    int i;
    if (p == MAP_FAILED || p == 0) return -1;
    for (i = 0; i < cnt; i++) out[i] = p[off[i] / 4];
    munmap_device_memory((void *)p, 0x1000);
    return 0;
}
int main(void) {
    static const unsigned woff[5] = { 0x200, 0x204, 0x208, 0x20C, 0x210 };
    static const unsigned coff[1] = { 0x134 };
    static const char *wname[5] = { "die_id0=", " id_code=", " die_id1=", " die_id2=", " die_id3=" };
    static const char *dt[8] = { "TEST", "EMU", "HS", "GP", "?4", "?5", "?6", "?7" };
    uint32_t w[5], c[1]; int i, rc = 0;
    if (map_read(0x4AE0C000ULL, woff, w, 5) == 0) {
        for (i = 0; i < 5; i++) { put(wname[i]); hex(w[i]); }
    } else { put("die_id=FEHLER(mmap 0x4AE0C000)"); rc = 1; }
    if (map_read(0x4A002000ULL, coff, c, 1) == 0) {
        put(" core_status="); hex(c[0]); put(" device_type="); put(dt[(c[0] >> 6) & 7]);
    } else { put(" core_status=FEHLER(mmap 0x4A002000)"); rc = 1; }
    buf[n++] = '\n';
    write(1, buf, n);
    return rc;
}
