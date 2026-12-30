/*
 * liba5100_ipc.S — Minimal Android 2.3.7 (armeabi) JNI shared library for
 * Sony ILCE-5100 (a5100) v3.10 root command execution via bootin.elf UIPC.
 *
 * Exports:
 *   jint Java_com_a5100_nofacesmooth_NativeShell_exec(JNIEnv *env, jclass cls, jstring cmd)
 */
    .syntax unified
    .arch   armv7-a
    .arm

    .equ BOOTIN_QID,            0x0094020a
    .equ BOOTIN_CMD_SHELL,      0x00940005
    .equ MAX_CMD_LEN,           255
    .equ JNI_GET_UTF_CHARS,     (169 * 4)
    .equ JNI_REL_UTF_CHARS,     (170 * 4)

    .extern osal_valloc_msg_wait
    .extern osal_snd_msg
    .extern osal_free_msg

    .text
    .align  2
    .global Java_com_a5100_nofacesmooth_NativeShell_exec
    .type   Java_com_a5100_nofacesmooth_NativeShell_exec, %function
Java_com_a5100_nofacesmooth_NativeShell_exec:
    push    {r4, r5, r6, r7, r8, lr}
    sub     sp, sp, #8

    cmp     r0, #0
    cmpne   r2, #0
    mvneq   r0, #0
    beq     .L_ret

    mov     r4, r0
    mov     r8, r2

    mov     r1, r8
    mov     r2, #0
    ldr     r3, [r4, #0]
    ldr     r3, [r3, #JNI_GET_UTF_CHARS]
    blx     r3
    movs    r5, r0
    mvneq   r0, #1
    beq     .L_ret

    mov     r6, #0
.L_strlen:
    ldrb    r3, [r5, r6]
    cmp     r3, #0
    addne   r6, r6, #1
    bne     .L_strlen

    cmp     r6, #0
    beq     .L_bad_len
    cmp     r6, #MAX_CMD_LEN
    bls     .L_len_ok
.L_bad_len:
    mvn     r7, #2
    b       .L_release_utf

.L_len_ok:
    mov     r3, #0
    str     r3, [sp, #0]
    ldr     r0, .L_bootin_qid
    mov     r1, sp
    add     r2, r6, #5
    mov     r3, #1
    bl      osal_valloc_msg_wait(PLT)
    movs    r7, r0
    bne     .L_release_utf

    ldr     r3, [sp, #0]
    cmp     r3, #0
    mvneq   r7, #3
    beq     .L_release_utf

    ldr     r0, .L_bootin_cmd
    str     r0, [r3, #0]
    add     r1, r3, #4
    mov     r2, #0
.L_copy:
    ldrb    r0, [r5, r2]
    strb    r0, [r1, r2]
    add     r2, r2, #1
    cmp     r2, r6
    bls     .L_copy

    ldr     r0, .L_bootin_qid
    mov     r1, r3
    mov     r6, r3
    bl      osal_snd_msg(PLT)
    movs    r7, r0
    beq     .L_release_utf

    ldr     r0, .L_bootin_qid
    mov     r1, r6
    bl      osal_free_msg(PLT)

.L_release_utf:
    mov     r0, r4
    mov     r1, r8
    mov     r2, r5
    ldr     r3, [r4, #0]
    ldr     r3, [r3, #JNI_REL_UTF_CHARS]
    blx     r3
    mov     r0, r7

.L_ret:
    add     sp, sp, #8
    pop     {r4, r5, r6, r7, r8, pc}

    .align  2
.L_bootin_qid:
    .word   BOOTIN_QID
.L_bootin_cmd:
    .word   BOOTIN_CMD_SHELL
    .size   Java_com_a5100_nofacesmooth_NativeShell_exec, .-Java_com_a5100_nofacesmooth_NativeShell_exec

    .section .note.GNU-stack,"",%progbits
