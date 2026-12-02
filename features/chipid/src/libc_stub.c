/* Linker-Stub mit soname libc.so.3: nur Symbolnamen, zur Laufzeit gilt die echte libc des Radios. */
#define F(n) void n(void) {}
F(write) F(mmap_device_memory) F(munmap_device_memory) F(_init_libc) F(exit)
