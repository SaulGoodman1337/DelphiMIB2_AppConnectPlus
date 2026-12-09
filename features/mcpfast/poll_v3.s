.syntax unified
.cpu cortex-m4
.thumb
.global poll
.thumb_func
poll:
  push {r4, r5, r6, lr}
  mov r5, r0
  bl edma_iecr          @ IECR(ev): Abschluss-Interrupt des Kanals aus -> OEM-ISR 0x85e2c7a0 loescht das IPR-Bit nicht mehr
  movs r6, #8
1:
  mov.w r4, #0x2000
2:
  mov r0, r5
  bl edma_ipr
  cbnz r0, 3f
  subs r4, #1
  bne 2b
  movs r0, #1
  bl task_sleep
  subs r6, #1
  bne 1b
  pop {r4, r5, r6, pc}
3:
  mov r0, r5
  bl edma_icr
  pop {r4, r5, r6, pc}
