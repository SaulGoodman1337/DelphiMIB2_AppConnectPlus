/* RC9 layout (AndroidAuto OEM SHA-256 797264de...1e0 + RC3-4Credits bytes):
 *   0x200000..          new R+X PT_LOAD (former PT_NOTE), appended to the file:
 *                       all RC9 code and constant data
 *   0x176740..          zero-filled RW tail (RW p_memsz grown): pipe, prof, cfg_state
 * The OEM decode function bytes 0x126b88..0x126edb become unreachable (UDF). */
ENTRY(pipeline_decode)
SECTIONS
{
  . = 0x200000;
  .text : { *(.text.entry) *(.text*) *(.rodata*) }
  . = 0x176740;
  .bss (NOLOAD) : {
    pipe = .;      . += 0x38;
    . = ALIGN(8);
    prof = .;      . += 0xd4;
    . = ALIGN(8);
    cfg_state = .; . += 0x73c;
  }
  /DISCARD/ : { *(.ARM.exidx*) *(.ARM.extab*) *(.comment) *(.note*) *(.data*) }
}
ASSERT(SIZEOF(.text) <= 0x2000, "RC9 code larger than planned")
ASSERT(ADDR(.bss) + SIZEOF(.bss) <= 0x177000, "RW tail beyond page")
