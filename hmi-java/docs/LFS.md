# Private firmware and artifacts (Git LFS)

Git LFS tracking is configured in .gitattributes for firmware/, oem/ and artifacts/. No LFS object has been uploaded through the assistant connector: it supports Git blobs, not the LFS upload protocol. Do not commit dummy LFS pointers.

On a computer with the original files, install Git LFS, clone or pull the repository, and run from its root:

```sh
git lfs install
git pull --ff-only
mkdir -p firmware artifacts oem
```

Copy EXTBIN_APPS.bin and STDF.bin into firmware/ and the tested ProjectionKeys_v0.9_Active_Runtime.zip into artifacts/. The ZIP contains the six compiled JARs. Additional original firmware libraries may be placed under oem/ for authorized local development. Keep the repository private; verify that storing the OEM files is permitted.

```sh
git add firmware/ artifacts/
git lfs ls-files
git commit -m "Archive private firmware and tested ProjectionKeys package"
git push
```

SHA-256 of the current supplied files:
- EXTBIN_APPS.bin: 4241058e0d69dfdfaf1b0d7569b5cd42cf8db9c57037d3d6da6e3fbf91d6346c
- STDF.bin: ca4f7ac7264d6fd604f8339ecbedc5793f901fe39ab61986bd89d59367512caf
- ProjectionKeys_v0.9_Active_Runtime.zip: 4ff8d8a91436c31882fed64e712977ada1fc9203c786e8558fc4fbe481630df5

Original firmware files and modified OEM binaries must not be published publicly.

## Archive status
All three LFS pointers are present on main and match the supplied SHA-256 values. The actual LFS payloads have not been independently downloaded by the assistant connector.
