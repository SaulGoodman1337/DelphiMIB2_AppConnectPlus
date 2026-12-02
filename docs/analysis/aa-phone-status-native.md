# PhoneStatus native reverse engineering (#10)

Source: uploaded Delphi08xx_AppConnect_Native_Exports.zip, SHA256 b51ff715eb3f41b93751e836e576bb5b81ed6f79b000c12d80bb89f140e5c82a. Export appconnect-decomp-shard-3/6cf863df8aecd52d/decompiled.c; coverage 6404/6404 recognized functions, zero reported failures. Ghidra pseudocode, not original source or verified ABI.

## Endpoint
- 0x91604 addDiscoveryInfo (lines 34689ff): adds Service, channel byte this+0xc to Service+0x34, presence mask OR 0x201, PhoneStatusService allocated at Service+0x24. Registration not established.
- 0x920b8 routeMessage (35222ff): accepts 0x8001, ParseFromArray, invokes handlePhoneStatus on success; returns 0 or 0xffffff03 on parse failure/other ID.
- 0x92190 reportAction (35261ff): two string arguments and uint; marshals PhoneStatusInput with 0x8002, queues only if this[4] nonzero, channel this[5]. No action semantics established; do not invoke.
- 0x916ec handlePhoneStatus (34730–35216): callback pointer this+0x18, virtual slot +8; builds array of 0x78-byte records, copies two scalar values and optional strings/bytes. Passes address of local aggregate to callback. Top-level optional field 2 copied if presence mask 2. Exact aggregate layout, lifetime and callback signature require assembly verification. Do not retain pointer or assume absent field initialized.

## Wire schema
Serializer 0xcbdbc (93199ff), 0xcbe20 (93225ff); parsers 0xf07d8 (125983ff), 0xf0bc8 (126161ff); IsInitialized 0xa65ec and 0xa66xx (57686ff).

| Message | Field | Type | Cardinality | Object offset |
|---|---|---|---|---|
| PhoneStatus | 1 | Call | repeated | +4 (array), +8 (count) |
| PhoneStatus | 2 | uint32 | optional | +0x24 |
| Call | 1 | enum | required | +4 |
| Call | 2 | uint32 | required | +8 |
| Call | 3 | string | optional | +0xc |
| Call | 4 | string | optional | +0x10 |
| Call | 5 | string | optional | +0x14 |
| Call | 6 | bytes | optional | +0x18 |

Call presence at +0x20, required mask 3. Top-level presence at +0x2c. Enum validator 0xa65ac bounds candidate values 1..6 then reads lookup table; exact valid values and meanings not established from pseudocode. Message ID validator 0xa1df4 bounds 0x8001..0x8002 then table lookup; endpoint behavior independently confirms both IDs. No field names inferred from modern AA schemas. No battery/signal/operator semantics proven. No new decompilation run: analysis of supplied original export only.

## Next gates
Recover ELF symbol constants and enum lookup bytes; prove registration and native-to-DSI linkage; inspect callback assembly and OEM telephony ownership. No outbound actions, no private call data logging, no firmware patch. No runtime or host tests performed in this pass.
