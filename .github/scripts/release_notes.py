#!/usr/bin/env python3
"""Changelog-Text fuer GitHub-Releases (App und SD), den die App AppConnect+ anzeigt.

Die App liest den Release-Text als Changelog (Releases.kt, Release.changelog) und
blendet nur die Kopfzeilen Kanal/Paket/AA-Variante/ZIP-SHA-256/APK-SHA-256 aus.

  app <version> <app/android/CHANGELOG.md> [<vorige-veroeffentlichte-version>]
      Alle Abschnitte "## <version> ..." mit vorige < version <= <version>,
      neueste zuerst. Ohne vorige Version nur der Abschnitt <version>.
  sd <vorheriger-sd-tag|-> <sd-karte/CHANGELOG.txt>
      Eintraege, die seit dem vorherigen sd-Tag in CHANGELOG.txt dazugekommen sind
      (git diff <tag>..HEAD, nur hinzugefuegte Zeilen). Ohne Tag: der oberste Eintrag.
Ausgabe auf stdout. Bricht nie den Bau ab; ohne Treffer kommt ein Hinweistext.
"""
import re
import subprocess
import sys


def vkey(v):
    return [int(x) if x.isdigit() else 0 for x in re.split(r"[.\-]", v)]


def app(version, path, prev):
    text = open(path, encoding="utf-8").read()
    parts = re.split(r"(?m)^## +", text)
    out = []
    for p in parts[1:]:
        head = p.split("\n", 1)[0].strip()
        v = head.split()[0]
        if not re.match(r"^\d+(\.\d+)*$", v):
            continue
        if vkey(v) > vkey(version):
            continue
        if prev and vkey(v) <= vkey(prev):
            continue
        if not prev and v != version:
            continue
        out.append((vkey(v), "### " + p.rstrip()))
    out.sort(key=lambda t: t[0], reverse=True)
    if not out:
        return "(Kein Eintrag in app/android/CHANGELOG.md fuer %s.)" % version
    return "\n\n".join(t[1] for t in out)


ENTRY = re.compile(r"^\d{4}-\d{2}-\d{2} \d{2}:\d{2} ")


def sd_top(path):
    lines = open(path, encoding="utf-8").read().splitlines()
    out, on = [], False
    for ln in lines:
        if ENTRY.match(ln):
            if on:
                break
            on = True
        if on:
            out.append(ln)
    return "\n".join(out)


def sd(prev, path):
    if prev and prev != "-":
        try:
            d = subprocess.run(["git", "diff", "--unified=0", "--no-color", prev, "HEAD", "--", path],
                               check=True, capture_output=True, text=True).stdout
            added = [l[1:] for l in d.splitlines() if l.startswith("+") and not l.startswith("+++")]
            # nur echte Eintraege (ab der ersten Zeitstempel-Zeile), Kopf-Aenderungen weglassen
            while added and not ENTRY.match(added[0]):
                added.pop(0)
            if added:
                return "\n".join(added)
            return "(Seit %s keine neuen Eintraege in sd-karte/CHANGELOG.txt.)" % prev
        except Exception as e:  # Tag fehlt lokal o. ae.: oberster Eintrag
            sys.stderr.write("git diff gegen %s fehlgeschlagen: %s\n" % (prev, e))
    return sd_top(path) or "(sd-karte/CHANGELOG.txt ohne Eintrag.)"


def main(a):
    if len(a) >= 3 and a[0] == "app":
        print(app(a[1], a[2], a[3] if len(a) > 3 else ""))
    elif len(a) >= 3 and a[0] == "sd":
        print(sd(a[1], a[2]))
    else:
        sys.stderr.write(__doc__)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
