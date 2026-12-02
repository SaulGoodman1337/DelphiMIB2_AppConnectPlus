# RC4 – Installer and analysis repository status

2026-11-29. Private repository main. P0 and bench-only restrictions remain unchanged. No target execution or release authorization.

## RC4 installer candidate
Local Delphi08xx_RC4_AA_Installer_Kandidat.zip, 582903 bytes, SHA-256 72ecbd8d507c08492b69151af1b46dc4b2f6333195b4b0db3ca9627cfee75b5c. Both shell scripts, manifest, README and offline exact-hash candidate generator are committed under release/rc4. Installer uses cp/mv, optional cmp/sync, requires and retains existing verified OEM backup, has separate RC3 and OEM restore options. Local syntax and 10 mock invocations passed (normal PATH and cp/mv-only PATH, both variants, both restores, missing-backup refusal). Binary identity and ZIP integrity verified on host. No QNX test or device writes. Developer identity can affect phone-side decisions even though local driving-state code is unchanged; do not use in a vehicle. No P0 release.

## Earlier OEM binary atlas
Complete original atlas ZIP SHA-256 9a838bfe734b7a99f1d99ffe2073ec2cd218004fc7c939ce039bbd0966f304c2, 1324446 bytes. All eleven atlas member SHA-256 checks passed. Documentation and patch atlas committed in research/androidauto-oem. The raw disassembly and inventories are not yet in GitHub; direct transfer of local binary ZIPs to the GitHub connector is unavailable. The atlas is a disassembly and static inventory, not a full C/C++ decompilation. Ghidra and other decompilers are not installed.

## Complete local repository upload bundle
Delphi08xx_RC4_Repo_Upload.zip, 4236792 bytes, SHA-256 437de128a85549f2e2c809d8e8626a6bfaf97d7bea65e57c4d34cc4542191247, 23 files. Contains installer ZIP, original RC4 research ZIP, all OEM/RC3/RC4 installer payloads and scripts, original complete atlas ZIP and its extracted files under release/rc4 and research/androidauto-oem. All ZIP contents checked byte-for-byte. Extract into the root of an authorized local clone of this private project to add the missing files, review and commit. Bundle not yet pushed. No other repository changed. Original backup contains no new device capture beyond supplied reference.
