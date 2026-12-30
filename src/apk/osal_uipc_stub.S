/*
 * osal_uipc_stub.S — Link-time stub for Sony a5100 /android/system/lib/libosal_uipc.so
 */
    .syntax unified
    .arch   armv7-a
    .arm
    .text
    .align  2
    .global osal_valloc_msg_wait
    .type   osal_valloc_msg_wait, %function
osal_valloc_msg_wait:
    bx      lr
    .global osal_snd_msg
    .type   osal_snd_msg, %function
osal_snd_msg:
    bx      lr
    .global osal_free_msg
    .type   osal_free_msg, %function
osal_free_msg:
    bx      lr
    .section .note.GNU-stack,"",%progbits
