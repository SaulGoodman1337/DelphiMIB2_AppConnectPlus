/* Linker-Stub mit soname libc.so.3: nur Symbolnamen, zur Laufzeit gilt die echte libc des Radios. */
#define F(n) void n(void) {}
F(printf) F(atoi) F(strcmp) F(strerror) F(__get_errno_ptr) F(nanosleep) F(mmap_device_memory) F(munmap)
F(_init_libc) F(exit)
