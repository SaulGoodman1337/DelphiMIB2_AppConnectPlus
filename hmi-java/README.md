> **Current direction (2026-11-28): backup first, then SD-based volatile runtime research. Do not install the persistent V1.0 beta. See [Codex handoff](docs/CODEX-HANDOFF.md) and [agent instructions](AGENTS.md).**

> **Backup:** simple cat-based full backup script in [backup/](backup/ANLEITUNG-DE.md).

# mib2patch — ProjectionKeys

Experimental key routing for VW Golf 7 GTD, MIB2 Standard Delphi 08xx, HMI H29.319.115.

## Goal
Short press opens the matching Android Auto or CarPlay category; long press and disconnected operation preserve OEM behavior. PHONE, NAV, MEDIA, VOICE and steering wheel phone/voice are in scope. Calls, OEM key locks, camera and parking displays must retain priority.

## Status (v0.9, 2026-11-27)
- Actual device: J9 bootclasspath overlay and two OEM key classes loaded successfully in an isolated JVM.
- Actual device: 207 dry-run routing assertions and 92 isolated active assertions passed; all nine experimental replacement classes loaded.
- No known debug listener detected.
- v0.9 experimental active path is limited to display PHONE/NAV/MEDIA when projection is already visible. VOICE and wheel keys remain OEM.
- No live HMI integration, temporary launcher, or production installation verified. Do not treat isolated tests as an on-road validation.

See [TODO.md](TODO.md) for remaining work. Test on a stationary vehicle or bench only.

## Repository scope
This repository is now private. Source and scripts use normal Git; owner-supplied firmware and authorized build artifacts may be archived using Git LFS in dedicated directories. See [docs/LFS.md](docs/LFS.md). LFS pointers for both original firmware images and the v0.9 runtime package are present and match the supplied SHA-256 values. Local builds require the matching firmware supplied by the device owner.

ProjectionVoice (wakeword recognition) is deferred until ProjectionKeys is working.
