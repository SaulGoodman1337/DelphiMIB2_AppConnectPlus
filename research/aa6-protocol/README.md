# AA-6.x-Protokoll: Feldnummern und Radio-Dienst

Stand 01.12.2026. Grundlage für RC31-AA6 bis RC35-AA6U (`six.c`, `radio.c`, `carmedia.c`).

* `FIELDS.md` – Feldnummern für UI-Config/Insets, Material You, 48-kHz-Ansagen,
  BatteryStatus, ByeBye, Radio- und Car-Local-Media-Dienst, mit Quellenangabe je Feld.
* `aa6-radio-README.md`, `aa6-radio-integrate.patch` – Radio-Dienst Stufe 1 (Protokoll-Thread),
  Einbau in RC32. Der Quelltext `radio.c` liegt in `release/rc32-aa6radio/` ff.
  (Branch `claude/project-thread-xrcoa7`).
* Die Referenz-Protodatei von aa-proxy-rs (`src/protos/protos.proto`, GPL-2) wird bewusst
  **nicht** ins Repo kopiert; sie liegt nur als Arbeitskopie unter
  `/mnt/project-files/aa6-protos/`.
