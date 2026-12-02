/*
 * dcan2read - passiver, NUR-LESENDER DCAN2-Status-Leser fuer den AP (QNX, root)
 * ============================================================================
 * MIB2 Delphi (MST2_EU_VW_P0879D), Jacinto6 / DRA74x.
 *
 * Zweck: Erst-Diagnose. Zeigt, was auf dem gemeinsamen DCAN2-Controller
 * (Basis 0x481D0000) gerade los ist, OHNE den VIP zu stoeren:
 *   - welche Message-Objects (MO) der VIP belegt (MSGVAL)  -> gibt es freie?
 *   - Aktivitaet: TXRQ / NEWDAT / INTPND ueber mehrere Samples
 *   - Zustand: CTL (Init-Bit!), ERRC (Fehlerzaehler TEC/REC), BTR (Bitrate)
 *
 * SICHERHEIT - harte Regeln, die dieses Programm einhaelt:
 *   * Mapping ausschliesslich PROT_READ (lesend). KEIN einziger Write.
 *   * Es werden NUR nebenwirkungsfreie Register gelesen.
 *   * Das ES-Register (0x04) wird standardmaessig NICHT gelesen: es hat
 *     read-to-clear-Anteile (Status-Interrupt-Quittung) und koennte dem VIP
 *     eine Status-Meldung wegnehmen. Nur mit Argument "es" aktivierbar.
 *   * Kein Zugriff auf die IF-Command-Register (IF1/IF2/IF3, ab 0x100):
 *     ein MO-Inhalt (ID/Maske/Daten) laesst sich NUR per IF-Command lesen,
 *     und IF-Command ist ein WRITE -> Kontention mit dem VIP. Es gibt keinen
 *     rein passiven Weg, die CAN-IDs zu sehen. Darum hier bewusst weggelassen.
 *   * Das Init-Bit (CTL.Init) wird nur ANGEZEIGT, niemals gesetzt. Setzen
 *     wuerde den CAN lahmlegen (Bus-off, Fahrzeugfehler).
 *
 * Bauen (QNX 6.5 SDK, ntoarmv7-gcc 4.4.2), ARM, NICHT Thumb:
 *   ntoarmv7-gcc -marm -O2 -o dcan2read dcan2read.c
 *
 * Aufruf (als root):  dcan2read [samples] [ms] [es|-] [1|2]
 *   samples  Anzahl Messdurchgaenge der dynamischen Register (Default 8)
 *   ms       Pause zwischen den Samples in Millisekunden     (Default 250)
 *   es       das Wort "es" => ES-Register zusaetzlich lesen (read-to-clear;
 *            Platzhalter "-" laesst ES aus). Standard: ES wird uebersprungen.
 *   1|2      nur DCAN1 bzw. nur DCAN2 lesen. Ohne Angabe: beide.
 *            boot.sh ruft je Controller einzeln auf (… - 2, dann … - 1), damit
 *            ein Busfehler auf einem Controller den anderen Lauf nicht verliert
 *            (stdout ist in die Logdatei voll gepuffert).
 *   Ausgabe nach stdout; boot.sh haengt sie an mods/log/dcan.log an.
 *
 * REGISTER-OFFSETS: TI DCAN (D_CAN) IP, DRA7xx TRM (SPRUIE9D) / AM335x-TRM,
 * identischer Core. VOR dem ersten Scharf-Lauf gegen die TRM verifizieren;
 * zur Absicherung gibt das Programm zusaetzlich das rohe Registerfenster
 * 0x00..0xB0 (ES uebersprungen) mit Offsets aus, so dass MSGVAL auch dann
 * identifizierbar ist, wenn ein Offset-Konstante um einen Slot abweicht.
 */

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <errno.h>
#include <unistd.h>
#include <time.h>
#include <sys/mman.h>

/*
 * KORREKTUR 30.11.2026: Basisadressen gegen die VIP-Firmware verifiziert.
 * Frueherer Wert 0x481D0000 war FALSCH (AM335x-Adresse; im VIP-Image nur als
 * UNausgerichtete Byte-Ueberlappung zweier fremder Woerter vorhanden, kein
 * echter Pointer). Die echte, wortausgerichtete DCAN-Basistabelle im VIP liegt
 * bei Adresse 0x801E6370 und enthaelt BEIDE DRA74x-DCAN-Basen nebeneinander:
 *   DCAN2 = 0x48480000  (L4_PER)
 *   DCAN1 = 0x4AE3C000  (L4_WKUP)
 * Beide werden vom VIP referenziert. WELCHER der Fahrzeug-CAN ist, ist statisch
 * NICHT geklaert -> dieses Programm liest BEIDE und zeigt, welcher aktiv/belegt
 * ist. (DRA7xx-TRM; Linux dra7.dtsi.)
 */
#define DCAN2_BASE   0x48480000u   /* DRA74x DCAN2 (L4_PER) */
#define DCAN1_BASE   0x4AE3C000u   /* DRA74x DCAN1 (L4_WKUP) */
#define DCAN_LEN     0x1000u       /* eine Page deckt alle Core-/Status-Register ab */

/* --- DCAN Core-/Status-Register (Offsets, TI D_CAN) --- */
#define R_CTL        0x00u  /* CAN Control (Bit0 Init, Bit7 Test, Bit6 CCE) */
#define R_ES         0x04u  /* Error & Status - READ-TO-CLEAR-Anteile, Default uebersprungen */
#define R_ERRC       0x08u  /* Error Counter: TEC[7:0], REC[14:8], RP[15] */
#define R_BTR        0x0Cu  /* Bit Timing */
#define R_INT        0x10u  /* Interrupt (Quelle) - reines Status */
#define R_TEST       0x14u  /* Test (nur lesen, nicht schalten) */
#define R_PERR       0x1Cu  /* Parity Error Code */
#define R_ABOTR      0x50u  /* Auto-Bus-On Time */
#define R_TXRQ_X     0x54u
#define R_TXRQ12     0x58u
#define R_TXRQ34     0x5Cu
#define R_TXRQ56     0x60u
#define R_TXRQ78     0x64u
#define R_NWDAT_X    0x68u
#define R_NWDAT12    0x6Cu
#define R_NWDAT34    0x70u
#define R_NWDAT56    0x74u
#define R_NWDAT78    0x78u
#define R_INTPND_X   0x7Cu
#define R_INTPND12   0x80u
#define R_INTPND34   0x84u
#define R_INTPND56   0x88u
#define R_INTPND78   0x8Cu
#define R_MSGVAL_X   0x90u
#define R_MSGVAL12   0x94u  /* MO 1..32 */
#define R_MSGVAL34   0x98u  /* MO 33..64 */
#define R_MSGVAL56   0x9Cu  /* MO 65..96 */
#define R_MSGVAL78   0xA0u  /* MO 97..128 */

static volatile uint8_t *g_base = 0;

static uint32_t rd(uint32_t off)
{
    return *(volatile uint32_t *)(g_base + off);
}

static int popcount32(uint32_t v)
{
    int c = 0;
    while (v) { v &= (v - 1); c++; }
    return c;
}

static void msleep(long ms)
{
    struct timespec ts;
    ts.tv_sec  = ms / 1000;
    ts.tv_nsec = (ms % 1000) * 1000000L;
    nanosleep(&ts, 0);
}

/* Zaehlt gueltige MOs aus den vier MSGVAL-Gruppen und listet freie auf. */
static void report_msgval(void)
{
    uint32_t g[4];
    int grp, bit, total, first_free, listed;

    g[0] = rd(R_MSGVAL12);
    g[1] = rd(R_MSGVAL34);
    g[2] = rd(R_MSGVAL56);
    g[3] = rd(R_MSGVAL78);

    total = popcount32(g[0]) + popcount32(g[1]) + popcount32(g[2]) + popcount32(g[3]);
    printf("MSGVAL_X=0x%02x  MSGVAL12=0x%08x 34=0x%08x 56=0x%08x 78=0x%08x\n",
           rd(R_MSGVAL_X) & 0xff, g[0], g[1], g[2], g[3]);
    printf("Belegte Message-Objects (gueltig): %d von 128  -> freie: %d\n",
           total, 128 - total);

    printf("Belegte MO-Nummern:");
    for (grp = 0; grp < 4; grp++)
        for (bit = 0; bit < 32; bit++)
            if (g[grp] & (1u << bit))
                printf(" %d", grp * 32 + bit + 1);
    printf("\n");

    first_free = -1;
    printf("Freie MO-Nummern (erste 16):");
    listed = 0;
    for (grp = 0; grp < 4 && listed < 16; grp++)
        for (bit = 0; bit < 32 && listed < 16; bit++)
            if (!(g[grp] & (1u << bit))) {
                int mo = grp * 32 + bit + 1;
                if (first_free < 0) first_free = mo;
                printf(" %d", mo);
                listed++;
            }
    printf("\n");
    if (first_free > 0)
        printf("Erstes freies MO: %d\n", first_free);
    else
        printf("KEIN freies MO gefunden (alle 128 belegt).\n");
}

static void dump_window(int read_es)
{
    uint32_t off;
    printf("Rohes Registerfenster (nur-lesend, ES %s):\n",
           read_es ? "einbezogen" : "uebersprungen");
    for (off = 0x00u; off <= 0xA0u; off += 4u) {
        if (off == R_ES && !read_es) {
            printf("  +0x%02x  ES        = (uebersprungen, read-to-clear)\n", off);
            continue;
        }
        printf("  +0x%02x  = 0x%08x\n", off, rd(off));
    }
}

/* Liest EINEN DCAN-Controller komplett passiv aus. Gibt 0 bei Erfolg zurueck. */
static int run_for_base(uint32_t phys, const char *name, int samples, int ms, int read_es)
{
    int i;
    void *p;

    printf("\n========================================================\n");
    printf("=== %s @0x%08x, NUR LESEND, VIP unberuehrt ===\n", name, phys);

    /* Physisch einblenden - ausschliesslich LESEND. */
    p = mmap_device_memory(0, DCAN_LEN, PROT_READ | PROT_NOCACHE, 0, phys);
    if (p == MAP_FAILED) {
        fprintf(stderr, "dcan2read: mmap_device_memory(0x%08x) fehlgeschlagen: %s\n",
                phys, strerror(errno));
        return 2;
    }
    g_base = (volatile uint8_t *)p;

    /* Zustand (statisch) */
    {
        uint32_t ctl  = rd(R_CTL);
        uint32_t errc = rd(R_ERRC);
        uint32_t btr  = rd(R_BTR);
        printf("CTL =0x%08x  Init=%d Test=%d CCE=%d\n",
               ctl, (int)(ctl & 1u), (int)((ctl >> 7) & 1u), (int)((ctl >> 6) & 1u));
        printf("ERRC=0x%08x  TEC=%d REC=%d RxPassive=%d\n",
               errc, (int)(errc & 0xff), (int)((errc >> 8) & 0x7f), (int)((errc >> 15) & 1u));
        printf("BTR =0x%08x\n", btr);
        if (read_es)
            printf("ES  =0x%08x  (BEWUSST gelesen - read-to-clear)\n", rd(R_ES));
        else
            printf("ES  = uebersprungen (read-to-clear; mit Argument 'es' aktivierbar)\n");
    }

    printf("\n--- Message-Objects ---\n");
    report_msgval();

    printf("\n--- Aktivitaet ueber %d Samples, %d ms Abstand ---\n", samples, ms);
    printf("%-4s %-12s %-12s %-12s %-12s\n", "#", "TXRQ12", "NWDAT12", "INTPND12", "MSGVAL12");
    for (i = 0; i < samples; i++) {
        printf("%-4d 0x%08x 0x%08x 0x%08x 0x%08x\n",
               i, rd(R_TXRQ12), rd(R_NWDAT12), rd(R_INTPND12), rd(R_MSGVAL12));
        if (i + 1 < samples) msleep(ms);
    }

    printf("\n");
    dump_window(read_es);

    /* Mapping wieder freigeben; nichts wurde veraendert. */
    munmap(p, DCAN_LEN);
    g_base = 0;
    return 0;
}

int main(int argc, char **argv)
{
    int samples = 8;
    int ms = 250;
    int read_es = 0;
    int only = 0;        /* 0 = beide, 1 = nur DCAN1, 2 = nur DCAN2 */

    if (argc > 1) samples = atoi(argv[1]);
    if (argc > 2) ms = atoi(argv[2]);
    if (argc > 3 && strcmp(argv[3], "es") == 0) read_es = 1;
    /* optionales Argument "1"/"2": nur diesen Controller lesen. boot.sh startet
     * jeden Controller als eigenen Prozess (stdout ist in die Logdatei voll
     * gepuffert -> ein Busfehler auf einem Controller verliert sonst die
     * gesamte Ausgabe und den zweiten Lauf). */
    if (argc > 4) {
        if (strcmp(argv[4], "1") == 0) only = 1;
        else if (strcmp(argv[4], "2") == 0) only = 2;
    }
    if (samples < 1) samples = 1;
    if (samples > 200) samples = 200;

    /* Beide vom VIP referenzierten DCAN-Controller passiv auslesen (sofern
     * nicht per Argument eingeschraenkt), damit sichtbar wird, welcher der
     * Fahrzeug-CAN ist (statisch nicht geklaert). */
    if (only == 0 || only == 2) run_for_base(DCAN2_BASE, "DCAN2", samples, ms, read_es);
    if (only == 0 || only == 1) run_for_base(DCAN1_BASE, "DCAN1", samples, ms, read_es);

    printf("\n=== fertig (kein Register beschrieben) ===\n");
    return 0;
}
