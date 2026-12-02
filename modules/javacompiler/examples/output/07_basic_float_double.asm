default rel
global main
extern printf
extern fflush
extern fmod
extern fmodf

section .data
    __div_zero_msg: db "ArithmeticException: / by zero", 10
    __div_zero_len: equ $ - __div_zero_msg
    __fmt_str_i64: db "%s=%lld", 10, 0
    __fmt_str_f32_val: db "%s=%.9g", 10, 0
    __fmt_str_f64_val: db "%s=%.17g", 10, 0
    __fmt_str_special: db "%s=%s", 10, 0
    __str_pos_zero: db "0.0", 0
    __str_neg_zero: db "-0.0", 0
    __str_pos_inf: db "Infinity", 0
    __str_neg_inf: db "-Infinity", 0
    __str_nan: db "NaN", 0
    __name_v_piApprox: db "piApprox", 0
    __name_v_eApprox: db "eApprox", 0
    __name_v_fSum: db "fSum", 0
    __name_v_fDiff: db "fDiff", 0
    __name_v_fProd: db "fProd", 0
    __name_v_fQuot: db "fQuot", 0
    __name_v_dMix: db "dMix", 0

section .rodata
    align 4
    __f32_0: dd 0x40490fdb
    align 4
    __f32_1: dd 0x3fc00000
    align 4
    __f32_2: dd 0x3f000000
    align 4
    __f32_3: dd 0x40000000
    align 8
    __f64_0: dq 0x4005bf0a8b145769
    align 8
    __f64_1: dq 0x4000000000000000
    align 8
    __f64_2: dq 0x3ff0000000000000

section .bss
    __numbuf: resb 32
    alignb 4
    v_piApprox: resd 1
    alignb 8
    v_eApprox: resq 1
    alignb 4
    v_fSum: resd 1
    alignb 4
    v_fDiff: resd 1
    alignb 4
    v_fProd: resd 1
    alignb 4
    v_fQuot: resd 1
    alignb 8
    v_dMix: resq 1

section .text
__div_zero:
    mov eax, 1
    mov edi, 2
    lea rsi, [__div_zero_msg]
    mov edx, __div_zero_len
    syscall
    mov rax, 60
    mov rdi, 1
    syscall

__print_f32:
    push rbp
    mov rbp, rsp
    test eax, eax
    jz .pos_zero
    cmp eax, 0x80000000
    je .neg_zero
    cmp eax, 0x7f800000
    je .pos_inf
    cmp eax, 0xff800000
    je .neg_inf
    mov ecx, eax
    and ecx, 0x7fffffff
    cmp ecx, 0x7f800000
    ja .nan
    movd xmm0, eax
    cvtss2sd xmm0, xmm0
    lea rdi, [__fmt_str_f32_val]
    mov eax, 1
    call printf
    jmp .done
.pos_zero:
    lea rdx, [__str_pos_zero]
    jmp .special
.neg_zero:
    lea rdx, [__str_neg_zero]
    jmp .special
.pos_inf:
    lea rdx, [__str_pos_inf]
    jmp .special
.neg_inf:
    lea rdx, [__str_neg_inf]
    jmp .special
.nan:
    lea rdx, [__str_nan]
.special:
    lea rdi, [__fmt_str_special]
    xor eax, eax
    call printf
.done:
    pop rbp
    ret

__print_f64:
    push rbp
    mov rbp, rsp
    test rax, rax
    jz .pos_zero
    mov rcx, 0x8000000000000000
    cmp rax, rcx
    je .neg_zero
    mov rcx, 0x7ff0000000000000
    cmp rax, rcx
    je .pos_inf
    mov rcx, 0xfff0000000000000
    cmp rax, rcx
    je .neg_inf
    mov rcx, 0x7fffffffffffffff
    and rcx, rax
    mov rdx, 0x7ff0000000000000
    cmp rcx, rdx
    ja .nan
    movq xmm0, rax
    lea rdi, [__fmt_str_f64_val]
    mov eax, 1
    call printf
    jmp .done
.pos_zero:
    lea rdx, [__str_pos_zero]
    jmp .special
.neg_zero:
    lea rdx, [__str_neg_zero]
    jmp .special
.pos_inf:
    lea rdx, [__str_pos_inf]
    jmp .special
.neg_inf:
    lea rdx, [__str_neg_inf]
    jmp .special
.nan:
    lea rdx, [__str_nan]
.special:
    lea rdi, [__fmt_str_special]
    xor eax, eax
    call printf
.done:
    pop rbp
    ret

main:
    push rbp
    mov rbp, rsp
    ; float piApprox
    movss xmm4, dword [__f32_0]
    movss dword [v_piApprox], xmm4
    ; double eApprox
    movsd xmm4, qword [__f64_0]
    movsd qword [v_eApprox], xmm4
    ; float fSum
    movss xmm4, dword [v_piApprox]
    movss xmm5, dword [__f32_1]
    addss xmm4, xmm5
    movss dword [v_fSum], xmm4
    ; float fDiff
    movss xmm4, dword [v_piApprox]
    movss xmm5, dword [__f32_2]
    subss xmm4, xmm5
    movss dword [v_fDiff], xmm4
    ; float fProd
    movss xmm4, dword [v_piApprox]
    movss xmm5, dword [__f32_3]
    mulss xmm4, xmm5
    movss dword [v_fProd], xmm4
    ; float fQuot
    movss xmm4, dword [v_piApprox]
    movss xmm5, dword [__f32_3]
    divss xmm4, xmm5
    movss dword [v_fQuot], xmm4
    ; double dMix
    movsd xmm4, qword [v_eApprox]
    movsd xmm5, qword [__f64_1]
    mulsd xmm4, xmm5
    movsd xmm5, qword [__f64_2]
    subsd xmm4, xmm5
    movsd qword [v_dMix], xmm4
    lea rsi, [__name_v_piApprox]
    mov eax, dword [v_piApprox]
    call __print_f32
    lea rsi, [__name_v_eApprox]
    mov rax, qword [v_eApprox]
    call __print_f64
    lea rsi, [__name_v_fSum]
    mov eax, dword [v_fSum]
    call __print_f32
    lea rsi, [__name_v_fDiff]
    mov eax, dword [v_fDiff]
    call __print_f32
    lea rsi, [__name_v_fProd]
    mov eax, dword [v_fProd]
    call __print_f32
    lea rsi, [__name_v_fQuot]
    mov eax, dword [v_fQuot]
    call __print_f32
    lea rsi, [__name_v_dMix]
    mov rax, qword [v_dMix]
    call __print_f64
    xor edi, edi
    call fflush
    xor eax, eax
    pop rbp
    ret
