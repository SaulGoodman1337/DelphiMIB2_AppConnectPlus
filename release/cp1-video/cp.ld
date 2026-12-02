/* CP1-Video layout inside libScreenStream.so (OEM sha 8ade6d6f..):
 *   0xd000..  R+X PT_LOAD (former PT_NOTE), appended at file offset 0xc000
 *   0xca40..0xd000  RW tail (RW PT_LOAD p_memsz grown to 0x9d0) */
SECTIONS
{
  . = 0xd000;
  .text : { *(.text*) *(.rodata*) }
  /DISCARD/ : { *(.ARM.exidx*) *(.ARM.extab*) *(.comment) *(.note*) *(.data*) *(.bss*) }
}
cp_state_ro = 0xca40;
oem_got_memset = 0xc864;
oem_memcpy = 0x1fe8;
oem_create_buffers = 0x23fc;
oem_set_window_iv = 0x2348;
oem_post_window = 0x2378;
oem_vp_decode = 0x230c;
oem_clock_gettime = 0x1f94;
oem_fopen = 0x2180;
oem_fclose = 0x2174;
oem_fscanf = 0x2444;
oem_fprintf = 0x22c4;
oem_fflush = 0x22ac;
oem_pthread_self = 0x2210;
oem_getschedparam = 0x2354;
ASSERT(SIZEOF(.text) <= 0x2000, "CP1 code larger than planned")
