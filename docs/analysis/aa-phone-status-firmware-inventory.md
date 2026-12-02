# Firmware input inventory (#10)

Read-only local inspection, 30.11.2026.

| File | Bytes | SHA256 | Plausible ARM ELF headers |
|---|---:|---|---:|
| EMB.bin | 5898240 | 849e786e1106f37a421037035fea5ef51869c259e73dd42501b06ef4183e2b63 | 0 |
| STDB.bin | 11010048 | 98f5d8aa355866a5d5bdcf6f22de9a0432806a41a631ef50859c4638e376afad | 57 |
| STDF.bin | 10092544 | ca4f7ac7264d6fd604f8339ecbedc5793f901fe39ab61986bd89d59367512caf | 44 |

Method: scan ELF magic; require ELF32 little-endian version 1, ET_EXEC/ET_DYN, EM_ARM=40, ehsize=52, phentsize=32, 1..99 program headers, header table and segment file extents and section-header table within input. Not full ELF validation or filesystem extraction. Raw magic counts EMB 57, STDB 61, STDF 45. EMB may contain encoded data; no format established.

STDF raw offsets: 0x10786 MountIFS -f /extbin/apps/bin/vwjxe.ifs -T -m /ifs1; 0x107f3 MountIFS -f /extbin/apps/bin/delphibin.ifs -T -m /ifs2. Startup configuration 0x170be AndroidAutoServices and 0x17112 AndroidAuto, both -l20 -x10 -r -c15 -a"-t". Alternate 0x18a08 and 0x18a63 use -c0 -a"-y" -a"-t". Meaning of flags and selection conditions not established. Logging config androidautoservices at 0x1110b enabled true, wildcard info, DT_MAIN low.

STDB raw offset 0x673548 GPIOPhoneStatus, within plausible ELF at 0x5f0200 (computed extent 0x98bf4). This is the only case-sensitive PhoneStatus substring across all three files; not evidence of GAL PhoneStatusEndpoint. No literal libautoreceiver or GalReceiver identified in the candidate ELF extents. AndroidAuto case-sensitive hits in STDF are startup strings, not identified original executable. Lowercase androidauto occurs in multiple candidate ELFs; name alone does not establish identity.

Result: no original libautoreceiver.so or AndroidAuto ELF positively identified. Next input: EXTBIN_APPS.bin or extracted original ELF files and HMI bytecode. No new decompilation, target patch, or runtime tests. No OEM binary uploaded to repo. Other issues unchanged.
