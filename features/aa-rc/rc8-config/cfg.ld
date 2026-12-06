/* RC8 config code: new RX bytes at VA 0x174bfc..0x175000 (file inserted
 * before the RW segment), state in the zero-filled RW tail after the RC7
 * pipeline state (0x176740..0x176778). */
ENTRY(cfg_video)
SECTIONS
{
  . = 0x126e44;
  .lists : { *(.rodata.lists) }
  . = 0x174bfc;
  .text : { *(.text*) *(.rodata*) }
  . = 0x176780;
  .bss (NOLOAD) : { cfg_state = .; *(.bss*) *(COMMON) }
  /DISCARD/ : { *(.ARM.exidx*) *(.ARM.extab*) *(.comment) *(.note*) *(.data*) }
}
ASSERT(ADDR(.text) + SIZEOF(.text) <= 0x175000, "config code too big")
ASSERT(ADDR(.lists) + SIZEOF(.lists) <= 0x126edc, "lists too big")
