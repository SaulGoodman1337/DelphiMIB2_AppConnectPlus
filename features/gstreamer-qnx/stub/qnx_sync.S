/*
 * __sync_*_4 fuer QNX 6.5 armv7 (Delphi MIB2).
 *
 * gcc 4.4.2 uebersetzt __sync_*-Builtins auf ARM als Bibliotheksaufruf __sync_<op>_4. Unter Linux
 * liefert libgcc diese ueber den Kernel-Helper; die QNX-libgcc hat sie nicht (Link-Fehler, Befund
 * 30.11.2026). GLib faellt dann auf eine globale Mutex fuer jedes g_atomic_* zurueck. Hier die
 * Implementierung mit ldrex/strex. Semantik wie bei gcc: volle Barriere vor und nach der Operation.
 * dmb sy als .word, damit binutils 2.19 es unabhaengig von -march annimmt. Alles ARM-Code (-marm-Regel).
 */
	.syntax unified
	.arm
	.text

#define DMB .word 0xf57ff05f

/* r0 = ptr, r1 = val; liefert alten Wert (fetch_and_op) */
#define FETCH_OP(name, insn)            \
	.globl name;                        \
	.type name, %function;              \
	.align 2;                           \
name:                                   \
	DMB;                                \
1:	ldrex r2, [r0];                     \
	insn r3, r2, r1;                    \
	strex ip, r3, [r0];                 \
	teq ip, #0;                         \
	bne 1b;                             \
	DMB;                                \
	mov r0, r2;                         \
	bx lr;                              \
	.size name, . - name

/* liefert neuen Wert (op_and_fetch) */
#define OP_FETCH(name, insn)            \
	.globl name;                        \
	.type name, %function;              \
	.align 2;                           \
name:                                   \
	DMB;                                \
1:	ldrex r2, [r0];                     \
	insn r3, r2, r1;                    \
	strex ip, r3, [r0];                 \
	teq ip, #0;                         \
	bne 1b;                             \
	DMB;                                \
	mov r0, r3;                         \
	bx lr;                              \
	.size name, . - name

FETCH_OP(__sync_fetch_and_add_4, add)
FETCH_OP(__sync_fetch_and_sub_4, sub)
FETCH_OP(__sync_fetch_and_and_4, and)
FETCH_OP(__sync_fetch_and_or_4, orr)
FETCH_OP(__sync_fetch_and_xor_4, eor)
OP_FETCH(__sync_add_and_fetch_4, add)
OP_FETCH(__sync_sub_and_fetch_4, sub)
OP_FETCH(__sync_and_and_fetch_4, and)
OP_FETCH(__sync_or_and_fetch_4, orr)
OP_FETCH(__sync_xor_and_fetch_4, eor)

/* r0 = ptr, r1 = old, r2 = new; liefert den vorgefundenen Wert */
	.globl __sync_val_compare_and_swap_4
	.type __sync_val_compare_and_swap_4, %function
	.align 2
__sync_val_compare_and_swap_4:
	DMB
1:	ldrex r3, [r0]
	cmp r3, r1
	bne 2f
	strex ip, r2, [r0]
	teq ip, #0
	bne 1b
2:	DMB
	mov r0, r3
	bx lr
	.size __sync_val_compare_and_swap_4, . - __sync_val_compare_and_swap_4

/* liefert 1, wenn getauscht wurde, sonst 0 */
	.globl __sync_bool_compare_and_swap_4
	.type __sync_bool_compare_and_swap_4, %function
	.align 2
__sync_bool_compare_and_swap_4:
	DMB
1:	ldrex r3, [r0]
	cmp r3, r1
	bne 2f
	strex ip, r2, [r0]
	teq ip, #0
	bne 1b
2:	DMB
	moveq r0, #1
	movne r0, #0
	bx lr
	.size __sync_bool_compare_and_swap_4, . - __sync_bool_compare_and_swap_4

/* r0 = ptr, r1 = val; tauscht, liefert alten Wert (Acquire, hier volle Barriere) */
	.globl __sync_lock_test_and_set_4
	.type __sync_lock_test_and_set_4, %function
	.align 2
__sync_lock_test_and_set_4:
	DMB
1:	ldrex r2, [r0]
	strex ip, r1, [r0]
	teq ip, #0
	bne 1b
	DMB
	mov r0, r2
	bx lr
	.size __sync_lock_test_and_set_4, . - __sync_lock_test_and_set_4

	.globl __sync_lock_release_4
	.type __sync_lock_release_4, %function
	.align 2
__sync_lock_release_4:
	DMB
	mov r1, #0
	str r1, [r0]
	bx lr
	.size __sync_lock_release_4, . - __sync_lock_release_4

	.globl __sync_synchronize
	.type __sync_synchronize, %function
	.align 2
__sync_synchronize:
	DMB
	bx lr
	.size __sync_synchronize, . - __sync_synchronize
