/* Linker-Stub mit soname libc.so.3: nur Symbolnamen, zur Laufzeit gilt die echte libc des Radios. */
#define F(n) void n(void) {}
F(open) F(open64) F(close) F(read) F(write) F(lseek64) F(fsync) F(malloc) F(__get_errno_ptr)
F(strerror) F(strlen) F(strcmp) F(strncmp) F(memcpy) F(memset) F(atoi) F(time) F(statvfs64)
F(access) F(unlink) F(rename) F(_init_libc) F(exit) F(__aeabi_uidiv) F(__aeabi_idiv)
F(__aeabi_uidivmod) F(__aeabi_idivmod)
