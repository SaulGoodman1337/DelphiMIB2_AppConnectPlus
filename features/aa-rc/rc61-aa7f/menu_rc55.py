"""Apply the RC55 key (par, pixel aspect ratio for the AA keyboard fix) to an AA-Mods menu.sh that already has the RC54 entry (menu_rc54.py).
Page "AA Bild und Leistung": choices par next to dpi (dpi list gets 125/135), plus the preset
"Tastatur breit" (dpi 130 + par 11800); menu.sh kbd off restores dpi 110 without par (no GEM entry, page limit 10)."""
import sys
p = sys.argv[1]
s = open(p, newline='').read()
if '|par)' in s or 'choices par ' in s or ' par) echo 55' in s:
    sys.exit('already patched')
def rep(a, b):
    global s
    assert s.count(a) == 1, (a, s.count(a))
    s = s.replace(a, b)
nl = '\r\n' if '\r\n' in s else '\n'
rep('vim) echo 54 ;;', 'vim) echo 54 ;; par) echo 55 ;;')
rep('|vim=[0123]|', '|vim=[0123]|par=[5-9][0-9][0-9][0-9]|par=1[0-9][0-9][0-9][0-9]|par=20000|')
rep('jitter|pace|vim|profile', 'jitter|pace|vim|par|profile')
rep('pace=0|vim=0) echo " aus" ;;', 'pace=0|vim=0) echo " aus" ;; par=10000) echo " quadratisch (wie Radio)" ;; par=11800) echo " Tastatur breit, mit dpi 130 (empfohlen)" ;; par=10900) echo " halber Weg" ;; par=8500) echo " Gegenrichtung (nur Test)" ;;')
rep('        choices dpi DPI "160" 100 110 120 130 140 160' + nl,
    '        choices dpi DPI "160" 100 110 120 125 130 135 140 160' + nl +
    '        choices par "Pixel-Seitenverhaeltnis par (RC55, Tastatur)" "aus" 8500 10000 10900 11800' + nl +
    '        item "Tastatur breit setzen (RC55: dpi 130, par 11800)" "kbd on"' + nl)   # page stays at 10 entries; back: dpi 110, par Standard
rep('do_defaults() {', 'do_kbd() {  # RC55 keyboard preset' + nl +
    '    case "$1" in' + nl +
    '    on)  do_set dpi 130 && do_set par 11800 || return 1; say "Tastatur breit: dpi 130, par 11800 (wirkt ab RC55 nach Neustart)." ;;' + nl +
    '    off) do_set dpi 110 || return 1; do_unset par 2>/dev/null; say "Tastatur wie bisher: dpi 110, par aus." ;;' + nl +
    '    *) say "FEHLER: kbd on|off"; return 1 ;;' + nl +
    '    esac' + nl + '}' + nl + nl + 'do_defaults() {')
rep('defaults) do_defaults; rc=$? ;;', 'defaults) do_defaults; rc=$? ;;' + nl + 'kbd)      do_kbd "$1"; rc=$? ;;')
rep('case "$cmd" in variant|set|unset|ident|proto|defaults) [ $rc = 0 ] && pending ;; esac', 'case "$cmd" in variant|set|unset|ident|proto|defaults|kbd) [ $rc = 0 ] && pending ;; esac')
rep('case "$cmd" in set|unset|ident|proto|defaults)', 'case "$cmd" in set|unset|ident|proto|defaults|kbd)')
open(p, 'w', newline='').write(s)
print('ok')
