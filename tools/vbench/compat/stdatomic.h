/* Minimal stdatomic for GCC 4.4.2 on ARMv7 (QNX 6.5): ldrex/strex, ARM mode. */
#ifndef MIB2_STDATOMIC_H
#define MIB2_STDATOMIC_H
typedef int atomic_int;
typedef unsigned int atomic_uint;
#define memory_order_relaxed 0
#define memory_order_acquire 2
static inline void mib2_barrier(void) { __asm__ __volatile__("dmb" ::: "memory"); }
static inline int mib2_fetch_add(volatile int *p, int v)
{
    int old, tmp, fail;
    __asm__ __volatile__(
        "1: ldrex %0, [%3]\n"
        "   add   %1, %0, %4\n"
        "   strex %2, %1, [%3]\n"
        "   cmp   %2, #0\n"
        "   bne   1b\n"
        "   dmb\n"
        : "=&r"(old), "=&r"(tmp), "=&r"(fail)
        : "r"(p), "r"(v)
        : "cc", "memory");
    return old;
}
#define atomic_init(p, v) do { *(p) = (v); } while (0)
#define atomic_store(p, v) do { mib2_barrier(); *(p) = (v); mib2_barrier(); } while (0)
static inline int mib2_load(const volatile int *p) { int v; mib2_barrier(); v = *p; mib2_barrier(); return v; }
#define atomic_load(p) ((__typeof__(*(p)))mib2_load((const volatile int *)(p)))
#define atomic_load_explicit(p, mo) atomic_load(p)
#define atomic_fetch_add(p, v) ((__typeof__(*(p)))mib2_fetch_add((volatile int *)(p), (int)(v)))
#define atomic_fetch_sub(p, v) ((__typeof__(*(p)))mib2_fetch_add((volatile int *)(p), -(int)(v)))
#endif
