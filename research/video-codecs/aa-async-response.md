# Android Auto async response ABI
Original archive member extbin/apps.tmp/bin/AndroidAuto extracted with tar -xOzf; SHA256 797264def1eb4bc96d3b8adcb63d54c3344d50889f760a23e69b2bc574cb81e0 matches prior inventory. readelf -Ws and llvm-objdump -d targeted ARM VA ranges. No execution.

Symbol _Z20Callback_OutputReady19vp_decodeResponse_tPv at 0x125fd8 (192 bytes) identifies Callback_OutputReady(vp_decodeResponse_t, void*). At 0x125ff0 spills r0-r3, logs those four words at 0x126074; returns 0x126084, no render. Aggregate passed by value, seven words plus context inferred from dispatch 0x13fbc0–0x13fe00.

| aggregate offset | async message offset | sync response offset |
|---|---|---|
|0|8|8|
|4|c|c|
|8|10|10|
|c|14|14|
|10|18|1c|
|14|1c|20|
|18|20|24|

Async mapping at 0x13fc80–0x13fcd0; context proxy+0x1c at 0x13fce0–0x13fce4; stack arguments 0x13fcec–0x13fcf4; r0-r3 loaded 0x13fcfc; call 0x13fd00. Sync mapping 0x13eff0–0x13f05c. Sync response +0x18 is return status (0x13f098), not aggregate field. Message free helper called 0x13fdc8. Type 2 sets stop flag proxy+0x6c, type 1 error callback. Pixel ownership not established.

VP_Decode 0x13ed00 builds command 3, 48 bytes, sequence proxy+0x74. Request +0xc translates input address via proxy+0x30/+0x38; request +0x14 translates output address using range proxy+0x40/+0x44 and base +0x48, otherwise +0x50/+0x58 (0x13ee70–0x13ef08). These are address translations, not evidence of zero-copy compatibility. Response checker 0x13efa8 called before mode branch 0x13efe0. Async skips aggregate copy but returns command status and frees response. Caller 0x126cc8 uses timeout argument 300; units not independently verified. On success and nonzero aggregate word +8 (0x126d6c), renderer 0x126db4 receives object+0x14, +4, +8, not callback frame word. Thus existing synchronous caller cannot simply be switched to async.

Prior CarPlay eight-word observation consistent with aggregate ABI; exact CP type not independently proven here. Remaining aggregate words and MCP producer not yet resolved. Next trace MCP notification producer and output allocation/reuse, then compare CP. No full decompilation, target test, SDK build or firmware change. C1 remains deferred.
