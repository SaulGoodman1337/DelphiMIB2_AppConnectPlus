/* RC18 layout = RC16/RC17 plus stream state at 0x176fa4.
 * RC16 layout (all ARM code) (same as RC11..RC13, AndroidAuto OEM SHA-256 797264de...1e0):
 *   0x200000..          R+X PT_LOAD (former PT_NOTE), appended: all code and rodata
 *   0x176740..          zero-filled RW tail: pipe, prof, cfg_state, nav, phone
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
    prof = .;      . += 0x114;   /* RC17: +0x40 (lat counters, job time, window result, longer line) */
    . = ALIGN(8);
    cfg_state = .; . += 0x70c;   /* RC17: -0x40, nav/phone keep their addresses */
    nav = .;       . += 4;
    phone = .;     . += 4;
    stream = .;    . += 0x34;    /* RC18: stream trace; p_memsz grown to the page end */
    zc = .;        . += 0x20;    /* RC19: zero copy state */
    media = .;     . += 4;       /* RC20: media state pointer (zc slack) */
    crash = .;     . += 4;       /* RC22: crash logger state pointer */
  }
  /DISCARD/ : { *(.ARM.exidx*) *(.ARM.extab*) *(.comment) *(.note*) *(.data*) }
}
ASSERT(SIZEOF(.text) <= 0x18000, "RC61 code larger than planned (0x14000 up to RC60)")
ASSERT(ADDR(.bss) + SIZEOF(.bss) <= 0x177000, "RW tail beyond page")
