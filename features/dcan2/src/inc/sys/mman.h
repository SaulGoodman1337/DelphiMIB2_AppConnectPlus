/* QNX 6.5 <sys/mman.h> Werte */
#include <stdint.h>
#define PROT_READ    0x0100
#define PROT_NOCACHE 0x0800
#define MAP_FAILED   ((void *)-1)
extern void *mmap_device_memory(void *, unsigned, int, int, uint64_t);
extern int munmap(void *, unsigned);
