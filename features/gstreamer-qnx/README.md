# GStreamer für QNX 6.5 (Delphi MIB2)

Baut GLib 2.56.4, GStreamer 1.16.3, gst-plugins-base 1.16.3 und h264parse (gst-plugins-bad 1.16.3)
statisch mit der Radio-Toolchain (`build-deps/qnx-toolchain.tgz`, ntoarmv7-gcc 4.4.2, immer `-marm`)
und daraus die Probe `gstprobe`. Gebaut wird nur in GitHub Actions: Workflow `gst-qnx`
(Push auf `gstreamer-qnx` oder per Hand), Ergebnis als Artefakt `gstreamer-qnx`, kein Release.

- `build.sh <arbeitsdir> <ausgabedir>`: kompletter Bau, Quellen mit fester SHA256.
- `stub/`: libintl-Ersatz, `qnx_null.h` (NULL als Zeiger, QNX definiert `_NULL` als 0).
- `patches/<paket>/`: QNX-Patches, werden von build.sh angewendet.
- `probe/gstprobe.c`: `info`, `lat [n] [bytes]`, `launch "<pipeline>"`.

Befunde, Bewertung und Latenzanalyse: `reverse-engineering/docs/android-auto/gstreamer-qnx-portierung-latenz.md`.
