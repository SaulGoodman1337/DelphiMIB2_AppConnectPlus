 # MCP dispatch follow-up

Existing trace: table VA 0x85e0ea28, record 2 load 0x85c72b00, file offset 0x278, calculated table file offset 0x19c1a0; stride 16. Codec 1 first pointer 0x85e0f263 (Thumb). Other IDs unknown. The candidate window is not a proven table boundary; inspect handler bounds and cross-references before labeling entries.

Run from repository root with owner-held original archive:

```sh
python3 tools/inspect_mcp_codec_table.py /path/to/EXTBIN_APPS.bin --candidate-count 2
```

The tool checks archive and MCP SHA256, existing container checks and known H264 anchor. No extraction to disk or device execution. Larger candidate windows are exploratory only. The firmware repository exposes LFS pointers via the text connector; actual archive unavailable in current runtime. No real binary test or new decompilation performed. Next: obtain original archive, run inspector, establish bounds, disassemble mapped targets and correlate codec names and receiver negotiation. C1 remains deferred.
