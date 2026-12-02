# PhoneStatus registration follow-up

Source: uploaded native exports ZIP, locally verified SHA256 b51ff715eb3f41b93751e836e576bb5b81ed6f79b000c12d80bb89f140e5c82a. Shard 0 / 0e68680f805bab2e / decompiled.c. Existing pseudocode re-inspected.

- 0x12b454 registration (line 25400): builds set of key IDs (25335–25386), optional configuration via 0x12bfec and 0x12c06c, same endpoint getter 0x12c354 used by InputSource::reportTouch (25450–25451) and InputSource::reportKey (25553–25554). Strong InputSource identification.
- 0x1309f4 registration (28144): allocates 4-byte callback object, assigns via 0x1311b4 to endpoint+0x14. Related VendorExtension::sendData (28197), discovery helper 0x13094c calls 0x130f24 which allocates VendorExtensionService and sets Service+0x2c, presence 0x800 (28291–28312); IVendorExtensionCallbacks destructors (28377ff). Strong VendorExtension identification; exact vtable linkage still needs ELF.
- Session setup 17865–17929 allocates endpoint wrappers and increments channel byte; InputSource wrapper stored at session+0x10, VendorExtension candidate at +0x28. Setup calls 0x12b454 and 0x1309f4 respectively. No positive PhoneStatus registration in eight direct sites audited so far. Indirect calls and other binaries not excluded.

Conclusion: do not assume hidden enable flag or implement a replacement yet. Next inspect original ELF relocations/vtables and DSI bytecode. No new decompilation, target patch or tests. This is static analysis of existing export.
