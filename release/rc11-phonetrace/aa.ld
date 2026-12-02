/* RC11 layout (AndroidAuto OEM SHA-256 797264de...1e0, built on RC9-Profiler):
 *   0x200000..          R+X PT_LOAD (former PT_NOTE), appended to the file:
 *                       all RC10 code and constant data
 *   0x176740..          zero-filled RW tail (RW p_memsz grown): pipe, prof,
 *                       cfg_state (0x10 bytes larger than RC9: navtrace + phonetrace keys), nav, phone
 * The OEM decode function bytes 0x126b88..0x126edb stay unreachable (UDF). */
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
    cfg_state = .; . += 0x74c;
    nav = .;       . += 4;
    phone = .;     . += 4;
  }
  /DISCARD/ : { *(.ARM.exidx*) *(.ARM.extab*) *(.comment) *(.note*) *(.data*) }
}
ASSERT(SIZEOF(.text) <= 0x3000, "RC11 code larger than planned")
ASSERT(ADDR(.bss) + SIZEOF(.bss) <= 0x177000, "RW tail beyond page")
