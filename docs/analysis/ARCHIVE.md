# Analysearchive – 29.11.2026

Vollständiges lokal zusammengestelltes Paket: `Delphi08xx_AppConnect_Analysis_2026-11-29.zip` (13.313.629 Bytes), SHA-256 `d7ec37ec1779028000131ceba330f3a15b33ebcd215c1bdce12bb1fc2156c734`. ZIP-CRC lokal geprüft. Das exakte ZIP ist derzeit nicht als Git-Blob im Projekt vorhanden; der GitHub-Connector unterstützt keinen direkten Upload lokaler Binärdateien. Es enthält zusätzlich zum nativen Export Inventar, ELF-/Strings-Berichte und Java-Bytecode.

Native Originalexporte: [sechs erfolgreiche CI-Jobs](https://github.com/SaulGoodman1337/mib2patch/actions/runs/46309262496), 38 verschiedene ELF-Dateien, 48.269 erkannte Funktionen exportiert. Die sechs nativen Exporte sind dauerhaft ohne OEM-Binaries im privaten Firmware-Analysebranch `appconnect-readonly-inventory` archiviert: [Delphi08xx_AppConnect_Native_Exports.zip](https://github.com/SaulGoodman1337/mib2patch/blob/1573272af840f1a671fcb2d0393bf2ce933e4c68/research/appconnect-analysis/Delphi08xx_AppConnect_Native_Exports.zip) (9.269.144 Bytes; Git-Blob c7c3a7a14d88843de1180840bd5d481c3cfb97c2). Git-Baum geprüft. [SHA256SUMS](https://github.com/SaulGoodman1337/mib2patch/blob/1573272af840f1a671fcb2d0393bf2ce933e4c68/research/appconnect-analysis/SHA256SUMS.txt). Dieses native Archiv ist nicht identisch mit dem vollständigen lokalen ZIP. Keine Änderung des Firmware-Hauptbranches.

Weitere Dokumentation: [Native Coverage](native-coverage.md), [Roadmap](../ROADMAP.md), [Funktionskatalog](../CAPABILITIES.md).

## Java HMI

[Delphi08xx_HMI_Bytecode.zip](https://github.com/SaulGoodman1337/mib2patch/blob/06f6bcc653d05ddf84eb182815441d8b2ebca281/research/appconnect-analysis/Delphi08xx_HMI_Bytecode.zip) – 470 Klassen, 16 erfolgreiche javap-Batches, Konvertierungslogs und Inventare von 24.735 ROM-Klassen. 1.625.845 Bytes, Git-Blob b3b1edea9ac10bd00ac57433b3dd13efc09efc0f, tatsächlicher Git-Baum geprüft. [SHA256](https://github.com/SaulGoodman1337/mib2patch/blob/06f6bcc653d05ddf84eb182815441d8b2ebca281/research/appconnect-analysis/HMI-SHA256SUMS.txt). Neu gepacktes Archiv, nicht byteidentisch mit dem CI-Download. [Semantische Autostart-Analyse](hmi-autostart.md).

## OEM media model

[Delphi08xx_Media_Bytecode.zip](https://github.com/SaulGoodman1337/mib2patch/blob/44fe18589f8b1251af03b12ec615f0b91716cfc2/research/appconnect-analysis/Delphi08xx_Media_Bytecode.zip) – 281 additional classes, 10 successful javap batches, inventory and logs. 1.352.994 bytes, Git blob 77a092ad6748d7a7e3478f99cdf2f32a0779a420; actual Git tree verified. [SHA256](https://github.com/SaulGoodman1337/mib2patch/blob/44fe18589f8b1251af03b12ec615f0b91716cfc2/research/appconnect-analysis/Media-SHA256SUMS.txt). Repacked archive, not bit-identical to CI artifact. [OEM media analysis](aa-media-hmi.md).

## OEM cluster navigation

[Delphi08xx_Navigation_Bytecode.zip](https://github.com/SaulGoodman1337/mib2patch/blob/27f41bcc0dd27624d24fec75d631e9489178b01b/research/appconnect-analysis/Delphi08xx_Navigation_Bytecode.zip) – 770 selected MIBHMI classes, 26 successful javap batches, inventory and logs. 1.702.862 bytes, Git blob 5460f65841cfcb5f539c0d5a8ad6f37dc213dc7e; actual Git tree verified. [SHA256](https://github.com/SaulGoodman1337/mib2patch/blob/27f41bcc0dd27624d24fec75d631e9489178b01b/research/appconnect-analysis/Navigation-SHA256SUMS.txt). Repacked archive, not bit-identical to CI artifact. [Cluster navigation analysis](aa-cluster-navigation.md).

## OEM guidance arbitration

[Delphi08xx_Guidance_Bytecode.zip](https://github.com/SaulGoodman1337/mib2patch/blob/9a2752b298a2ca8b6d7fed12b8ac643d435c6008/research/appconnect-analysis/Delphi08xx_Guidance_Bytecode.zip) – 119 selected classes, 67 new vs previous AppConnect/Media/Navigation selections, 4 successful batches. 1.234.900 bytes, Git blob e63dbe3d4ea8a47a9adf10ccd87f6fda142ef3c5. Git tree verified. [SHA256](https://github.com/SaulGoodman1337/mib2patch/blob/9a2752b298a2ca8b6d7fed12b8ac643d435c6008/research/appconnect-analysis/Guidance-SHA256SUMS.txt). Repacked archive, not bit-identical to CI artifact. [Analysis](aa-cluster-navigation.md).
