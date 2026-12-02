/* Emulation-only stand-ins for the shared trace segment. */
typedef unsigned int u32;
char phone_emu_log[1024];
u32 phone_emu_len;
u32 phone_emu_ms;
void trace_put(const char *line, u32 n)
{
    u32 i;
    for (i = 0; i < n && phone_emu_len < sizeof phone_emu_log; ++i) phone_emu_log[phone_emu_len++] = line[i];
}
u32 trace_now_ms(void) { return phone_emu_ms; }
