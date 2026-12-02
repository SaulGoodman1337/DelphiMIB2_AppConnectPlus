# AAWireless companion 8.9.2844 — static APK investigation

Owner supplied APKPure XAPK, package app.aawireless, version 8.9.2844 (8092844), min SDK 28, target SDK 36. Installed owner version is 8.10.2847; firmware CS317 7.1.2. These are not the same app versions. No authenticity/signature verification, no installation or execution.
XAPK SHA256 a0c2c505935940fc0ec08dee844cb76953ec4b705e563a5146a1934f0bdbc9de
Base APK SHA256 434592db155eba916c93b72207c47280b640b0dde65373559d40ca015aa4a592

## Verified assets
assets/composeResources/app.aawireless.resources/files/cars.json: 2670 records, 141 brands; every record has exactly brand and model keys. Volkswagen/Golf exists; no year, FPS or configuration in any row. English Compose resource car_year_desc says the user selects the build year. Passthrough description specifies direct forwarding without processing; this is UI text, not firmware verification. VAG crash fix description refers to Technisat reboot/crash when skipping or pausing music, not a Delphi FPS cap.

## DEX analysis
Parsed DEX string tables and standard instruction boundaries, const-string/const-string-jumbo references in both DEX files; no method-end alignment errors. classes.dex: 46879 strings, 9926 class definitions, 64660 method IDs. classes2.dex: 30185 strings, 6123 class definitions, 36784 method IDs. Addresses below are DEX file offsets, not native or firmware addresses; obfuscated class names only apply to this APK version. This is a targeted static reference scan, not complete Java/Kotlin decompilation.

| Finding | DEX class/method | Example string offset |
|---|---|---|
| Embedded car list loaded | Lc5; invokeSuspend | 0x19d3fa |
| Car metadata fields | Lpw0; toString | car_model= 0x2565a6; car_year= 0x2565b8; service_discovery= 0x25668e |
| Device configuration fields | Lfg1; toString | pass_through= 0x297cea; vag_crash_fix= 0x297cfc; force24= 0x297d80; wifi_channel= 0x297e08; audio_max_unacked= 0x297fbe |
| Default settings | Lk2; a | default_device_settings 0x18bb82, 0x18bc0e; Applying default settings 0x18bc6c |
| Backend sync persistence | Lgs; invoke | backend_sync.pb 0x1f6436 |
| Backend sync work scheduling | Lc90; d | BACKEND_SYNC_WORK 0x220fb2 |
| Device synchronization | Lapp/aawireless/worker/DeviceSyncWorker; i | Syncing with device 0x5effc4 |
| Firmware download worker | Lapp/aawireless/worker/OTADownloadWorker; m | Downloading firmware file from 0x5f169c |
| Firmware integrity handling | Lv76; k | Firmware checksum invalid 0x43e450 |
| API base | Lx2; invoke | https://api.aawireless.app 0x190d22 |
| Backend sync endpoint | Lt80; g | /v2/sync 0x21fe88 |
| Firmware list endpoint | Lt80; a | /available-firmware 0x220020 |
| Firmware endpoint | Lt80; b | /firmware 0x21faa0 |

CarInfo contains reported head-unit information, software fields and service discovery data; separate Car value contains brand and model. The Config string representation contains no explicit video FPS setting; audio_max_unacked refers to audio, not video. Generic frame-rate strings also exist in classes2.dex and setRequestedFrameRate in classes.dex; not established as AA wireless projection settings. BackendSyncRequest/Response/Database and default_device_settings exist. Evidence supports app/backend synchronization and a separate default-settings path, but not proof that Golf 2017 is restored from backend or that backend applies 30 FPS. No calls made to API, no device data collected, no authentication or integrity bypass. Stock firmware not obtained. No device changes. Next inspect exact installed APK version and sanitized official diagnostics; seek vendor-provided matching firmware archive. Preserve local and phone-side safety functions.


## OTA download sources — follow-up

Reopened the supplied XAPK and independently recomputed SHA256 a0c2c505935940fc0ec08dee844cb76953ec4b705e563a5146a1934f0bdbc9de. Targeted standard DEX instruction scan (both DEX files, no alignment errors) identifies the following in classes.dex:

- OTADownloadWorker.<clinit> at file offsets 0x5f1f94 and 0x5f1f98 references https://aawireless-swu.ams3.cdn.digitaloceanspaces.com and https://storage.googleapis.com/aawireless-update-production.
- OTADownloadWorker.m logs “Downloading firmware file from ” at 0x5f169c and a download-failure diagnostic at 0x5f187a.
- Lr60;.toString contains AvailableFirmwareDTO fields version, gitHash, fileName, branch, changeLog, checksum (0x21ba90–0x21bac6). This establishes available firmware metadata, not a particular 7.1.2 filename or authorized public URL.
- Lv76;.c references “Firmware already downloaded: ” at 0x43d5f8.

Public searches and the official downloads page https://www.aawireless.io/en/support/downloads did not reveal a verified stock CS317 7.1.2 file. Official support https://www.aawireless.io/de/support/topics-faq-aawireless/troubleshooting directs users to support for manual updates. Local curl to the API failed with DNS resolution error; web access to the API and both CDN roots also failed. No firmware downloaded, no authentication bypass, no guessed object paths, no adapter changes. Obtain vendor-authorized exact package and checksum, or recover an existing download URL from owner-authorized logs if already present. Do not trigger an OTA installation solely for analysis.


## Authentication follow-up — owner HTTP 401

Owner's read-only curl request to /device/<device-id>/available-firmware returned HTTP 401 with {"error":"Unauthorized, no token"}. Device ID omitted. Fresh local read of supplied XAPK confirms SHA-256 a0c2c505935940fc0ec08dee844cb76953ec4b705e563a5146a1934f0bdbc9de. Parsed both DEX string tables and standard instruction boundaries; no method-end alignment errors. Targeted method invocation and const-string scans in classes.dex:

- Lc90;.b invokes FirebaseAuth.getInstance at 0x220abe, references "Could not get Firebase Auth user id" at 0x220b06.
- Ld04;.b references "Error getting Firebase authentication token." at 0x36df24.
- Lk80;.invokeSuspend invokes Lq36;.f0 at 0x21f72e, constructs a string with Bearer prefix at 0x21f74c and sets Authorization at 0x21f764.
- Lt80;.a references /device/ at 0x22001c and /available-firmware at 0x220020.
- signInAnonymously string also present in Firebase-related code, but this alone does not establish that the AAWireless API accepts anonymous accounts, that this is the application's specific authentication flow, or that generic Firebase tokens confer device access.

Firebase integration and dynamic bearer-header construction are established. Exact token issuer/audience, device authorization and documented external-client authentication procedure not established by this targeted scan. No tokens, credentials or application secrets extracted; no auth bypass or API calls in this turn. Use manufacturer-authorized API access or existing sanitized OTA diagnostics; stock CS317 firmware 7.1.2 still missing. No firmware or device changes.

## Authentication call-site follow-up
Reopened the exact uploaded XAPK, recomputed SHA-256 a0c2c505935940fc0ec08dee844cb76953ec4b705e563a5146a1934f0bdbc9de. Scanned standard DEX instructions across both files (9926/6123 classes, 64660/36784 method IDs, zero method alignment errors). Lj80;.invokeSuspend invokes FirebaseAuth.getInstance at 0x21f5f8 and 0x21f628, and obfuscated FirebaseAuth.b at 0x21f606. Lc90;.b invokes FirebaseAuth.getInstance at 0x220abe and FirebaseMessaging.getInstance at 0x220b22, with user-ID failure logging between those references. Ld04;.b awaits tasks and handles authentication errors; this does not independently establish the external API login contract. No direct calls to a method named signInAnonymously or getIdToken identified in this scan; obfuscation/inlining prevents inferring absence of those operations. No credentials extracted. Official download/support pages were checked again; no public external API login contract or CS317 7.1.2 package found. Manufacturer offers manual-update assistance. Device authorization remains unverified, firmware file not acquired. No network request to authenticated endpoint, no device changes.
