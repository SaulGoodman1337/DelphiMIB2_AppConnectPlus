/* Minimal-Header fuer den SDK-losen Build gegen die QNX-6.5-libc des Radios */
extern int printf(const char *, ...);
#define stderr 0
#define fprintf(f, ...) printf(__VA_ARGS__)
