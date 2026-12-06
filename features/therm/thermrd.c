/*
 * thermrd - liest die MPU-Chiptemperatur des DRA74x (MIB2 Delphi) NUR LESEND.
 *
 * Register CTRL_CORE_TEMP_SENSOR_MPU 0x4A00232C, Bits 9:0 = letzter ADC-Wert (DTEMP).
 * Dieselbe Adresse und Tabelle nutzt dvfsmgr-j6 (init_therm_info 0x105948, Lesefunktion
 * 0x105550: wartet auf EOCZ Bit 10, maskiert Bits 9:0, Tabelle adc_to_temp_table ab Code 540).
 * dvfsmgr startet die Wandlungen selbst; thermrd schreibt NIE in das Register, es liest nur
 * den zuletzt gewandelten Wert. Kein DVFS-Client, kein Eingriff in ThermalManager.
 *
 *   thermrd once                      -> "code=<n> temp=<x.y>"
 *   thermrd loop <datei> <takt_s> <block_s> <stopdatei>
 *        misst alle takt_s Sekunden, schreibt je Block EINE Zeile (gebuendelt, SD-schonend):
 *        "<datum zeit> min=<x.y> avg=<x.y> max=<x.y> n=<k>"
 *        endet, sobald <stopdatei> fehlt.
 *
 * Bau: ntoarmv7-gcc -marm -O2 -o thermrd thermrd.c   (immer -marm, siehe qnx-build-rules)
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <unistd.h>
#include <time.h>
#include <sys/mman.h>
#include "adc_table.h"

#define TEMP_REG 0x4A00232CUL

static int code_to_dc(unsigned code)
{
    if (code < ADC_MIN || code > ADC_MAX) return -9999;
    return adc_dc[code - ADC_MIN];
}

static void fmt_dc(char *b, int dc)
{
    if (dc == -9999) { strcpy(b, "?"); return; }
    sprintf(b, "%s%d.%d", dc < 0 ? "-" : "", abs(dc) / 10, abs(dc) % 10);
}

int main(int argc, char **argv)
{
    volatile uint32_t *reg;
    if (argc < 2) {
        fprintf(stderr, "usage: thermrd once | loop <datei> <takt_s> <block_s> <stopdatei>\n");
        return 2;
    }
    reg = mmap_device_memory(NULL, 4, PROT_READ | PROT_NOCACHE, 0, TEMP_REG);
    if (reg == MAP_FAILED) { perror("mmap_device_memory 0x4A00232C"); return 1; }

    if (strcmp(argv[1], "once") == 0) {
        unsigned code = reg[0] & 0x3FF;
        char t[16];
        fmt_dc(t, code_to_dc(code));
        printf("code=%u temp=%s\n", code, t);
        munmap_device_memory((void *)reg, 4);
        return 0;
    }
    if (strcmp(argv[1], "loop") == 0 && argc >= 6) {
        const char *out = argv[2], *stop = argv[5];
        int step = atoi(argv[3]), block = atoi(argv[4]);
        if (step < 1) step = 1;
        if (block < step) block = step;
        for (;;) {
            int n = 0, mn = 99999, mx = -99999, el;
            long sum = 0;
            for (el = 0; el < block; el += step) {
                int dc = code_to_dc(reg[0] & 0x3FF);
                if (dc != -9999) {
                    if (dc < mn) mn = dc;
                    if (dc > mx) mx = dc;
                    sum += dc; n++;
                }
                if (access(stop, F_OK) != 0) break;
                sleep(step);
            }
            {
                FILE *f = fopen(out, "a");
                if (f) {
                    char ts[32], a[16], b[16], c[16];
                    time_t now = time(NULL);
                    strftime(ts, sizeof ts, "%Y-%m-%d %H:%M:%S", localtime(&now));
                    if (n) { fmt_dc(a, mn); fmt_dc(b, (int)(sum / n)); fmt_dc(c, mx); }
                    else { strcpy(a, "?"); strcpy(b, "?"); strcpy(c, "?"); }
                    fprintf(f, "%s min=%s avg=%s max=%s n=%d\n", ts, a, b, c, n);
                    fclose(f);
                }
            }
            if (access(stop, F_OK) != 0) break;
        }
        munmap_device_memory((void *)reg, 4);
        return 0;
    }
    fprintf(stderr, "unbekannter Aufruf\n");
    return 2;
}
