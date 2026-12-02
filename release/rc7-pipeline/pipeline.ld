/* Fixed OEM addresses (AndroidAuto SHA-256 797264de...1e0) */
oem_memcpy         = 0x104944;
oem_sem_init       = 0x10480c;
oem_sem_wait       = 0x105214;
oem_sem_post       = 0x105058;
oem_pthread_create = 0x104cf8;
oem_vp_decode      = 0x13ed00;
oem_render         = 0x11d36c;
oem_flush          = 0x126864;
oem_uninit         = 0x13e47c;
pipe               = 0x176740;
ENTRY(pipeline_decode)
SECTIONS
{
  . = 0x126b88;
  .text : { *(.text.entry) *(.text*) *(.rodata*) }
  /DISCARD/ : { *(.ARM.exidx*) *(.ARM.extab*) *(.comment) *(.note*) *(.data*) *(.bss*) }
}
