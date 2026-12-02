/* Standalone link for emulation; the RC9 integration relinks phone_trace.c
 * into the shared trace segment. */
SECTIONS
{
  . = 0x20000000;
  .text : { *(.text*) *(.rodata*) *(.data*) }
  . = 0x20010000;
  .bss : { *(.bss*) *(COMMON) }
  /DISCARD/ : { *(.ARM.exidx*) *(.ARM.extab*) *(.comment) *(.note*) }
}
