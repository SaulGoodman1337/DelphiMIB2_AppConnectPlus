# DSI CallState layout (#10)

Reopened uploaded native export shard-1/0d97394d41c30254/decompiled.c and verified original AndroidAutoServices SHA256 9e190449336276486538471fd3abf0dbaab3a5776fc26e9ed71a9024d482e3f8. Addresses below are export addresses.

CallState vector stride 0x84: allocation line 20048, copy 0x1282d4 lines 22636–22690, iterator 0x129b1c lines 23493–23505, size 0x1293bc lines 23175–23186 (inverse of 33 modulo 2^32 after division by 4). Vector copy element 0x129a5c lines 23476–23486 copies byte +0, string-like objects +4,+0x20,+0x44 through 0x128274, words +0x3c,+0x40, nested object +0x60 via 0x125bf0. Nested copy lines 21290–21296 copies byte +0, word +4, string-like object +8. Semantic names not established. Receiver stride 0x78 differs: no memcpy or reinterpret_cast adapter. OEM C++ string ABI must not be assumed compatible with host STL.

TelephonyState constructor 0x114624 initializes byte +0 via 0x11404c and word +4 to zero. Equality 0x114658 (11108–11112) compares ONLY word +4, not byte +0. Inverted comparator 0x114690 used by update 0x124ac0 (20863ff); update copies both words when forced, changed or previous state 2. Thus byte +0 alone does not trigger ordinary update; prior description of two 32-bit values refined to byte plus word with possible padding. Semantic meaning of byte and word remains unknown.

No producer linkage established. No new Ghidra run, firmware patch or runtime test. Next: recover Java DSI type definitions from HMI archive and trace producer before implementing OEM adapter. No other issues modified.
