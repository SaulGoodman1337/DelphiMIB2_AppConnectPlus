# aa-link: eigene Android-App -> Radio durch den Android-Auto-Datenstrom

Beschreibung, Wegevergleich, Einrichtung und Pruefplan: `docs/analysis/aa-link-app-radio.md`.

- `dongle-hook/`: WASM-Hook `mib2link` fuer aa-proxy-rs (Welt `packet-hook`). Bauen:
  `rustup target add wasm32-wasip2 && cargo build --release --target wasm32-wasip2`
  Ergebnis `target/wasm32-wasip2/release/mib2link.wasm`, abgelegt unter `release/aa-link/`.
  `wit/world.wit` ist eine Kopie aus aa-proxy-rs (main, 2026-12-02). Aendert aa-proxy-rs die Schnittstelle, muss die Datei nachgezogen und neu gebaut werden.
- `hosttest/run.sh`: baut den Hook und laesst ihn in einem wasmtime-Host laufen, der ihn wie aa-proxy-rs laedt (38 Pruefungen, eine davon wartet 10 s auf das Verfallen eines Werts).
- Radio-Seite: `release/rc42-aa6l/link.c` (AndroidAuto RC42-AA6L, `link=1`).
- App-Seite: `features/aa-carapp/android` (`WsLink.java`, `DongleLink.java`), ab AA-Fahrzeug 0.7.

Hochladen auf den Dongle (aa-proxy-rs mit `mitm = true`):

    curl -X PUT --data-binary @release/aa-link/mib2link.wasm http://<dongle>/wasm-hooks/mib2link.wasm
    curl http://<dongle>/wasm-hooks        # "loaded": true

Von Hand testen (Rechner im WLAN des Dongles, z. B. mit websocat):

    echo '{"type":"script_event","topic":"mib2link","payload":"limit=80 osm"}' | websocat ws://<dongle>/ws

Antwort `{"type":"event","topic":"mib2link","payload":"ok aa=1 q=1 rx=1 tx=0 ..."}`; auf dem Radio danach `mods/log/aalink.log`.
