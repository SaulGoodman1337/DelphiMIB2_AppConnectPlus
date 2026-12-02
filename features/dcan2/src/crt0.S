/*
 * Minimaler Programmstart fuer QNX 6.5 armle-v7, nachgebaut aus crt1.o des
 * SDP 6.5.0 (disassembliert aus release/sd-overlay/wlanign, das mit
 * ntoarmv7-gcc gebaut ist). ldqnx.so.2 springt hier mit r0 = Exit-Funktion
 * des Laders und sp -> argc, argv[], 0, envp[], 0, auxv[] ein.
 *   _init_libc(argc, argv, envp, auxv, exitfunc); main(argc, argv, envp); exit()
 * Konstruktoren (_preinit_array/_init_array) entfallen: mibdump hat keine.
 */
    .arm
    .syntax unified
    .text
    .globl  _start
    .type   _start, %function
_start:
    mov     r4, r0              @ Exit-Funktion von ldqnx
    ldr     r0, [sp]            @ argc
    add     r1, sp, #4          @ argv
    add     r2, r1, r0, lsl #2
    add     r2, r2, #4          @ envp
    mov     r3, r2
1:  ldr     r12, [r3], #4       @ auxv = hinter der envp-Endmarke
    teq     r12, #0
    bne     1b
    str     r4, [sp, #-4]!      @ 5. Argument auf dem Stack
    mov     r4, r0
    mov     r5, r1
    mov     r6, r2
    bl      _init_libc
    add     sp, sp, #4
    mov     r0, r4
    mov     r1, r5
    mov     r2, r6
    bl      main
    bl      exit
2:  b       2b
    .size   _start, .-_start
