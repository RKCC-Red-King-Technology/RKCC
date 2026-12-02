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
    __name_v_fDividend: db "fDividend", 0
    __name_v_fDivisor: db "fDivisor", 0
    __name_v_fRem: db "fRem", 0
    __name_v_dDividend: db "dDividend", 0
    __name_v_dDivisor: db "dDivisor", 0
    __name_v_dRem: db "dRem", 0
    __name_v_negZeroRem: db "negZeroRem", 0
    __name_v_infRem: db "infRem", 0
    __name_v_zeroDivRem: db "zeroDivRem", 0
    __name_v_nested: db "nested", 0

section .rodata
    align 16
    __f32_sign_mask: dd 0x80000000, 0, 0, 0
    align 16
    __f64_sign_mask: dq 0x8000000000000000, 0
    align 4
    __f32_0: dd 0x40b00000
    align 4
    __f32_1: dd 0x40000000
    align 8
    __f64_0: dq 0x4031c00000000000
    align 8
    __f64_1: dq 0x400c000000000000
    align 8
    __f64_2: dq 0x0
    align 8
    __f64_3: dq 0x3ff0000000000000
    align 8
    __f64_4: dq 0x4015000000000000
    align 8
    __f64_5: dq 0x4002000000000000
    align 8
    __f64_6: dq 0x3fe0000000000000

section .bss
    __numbuf: resb 32
    alignb 4
    v_fDividend: resd 1
    alignb 4
    v_fDivisor: resd 1
    alignb 4
    v_fRem: resd 1
    alignb 8
    v_dDividend: resq 1
    alignb 8
    v_dDivisor: resq 1
    alignb 8
    v_dRem: resq 1
    alignb 8
    v_negZeroRem: resq 1
    alignb 8
    v_infRem: resq 1
    alignb 8
    v_zeroDivRem: resq 1
    alignb 8
    v_nested: resq 1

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
    ; float fDividend
    movss xmm4, dword [__f32_0]
    movss xmm0, dword [__f32_sign_mask]
    xorps xmm4, xmm0
    movss dword [v_fDividend], xmm4
    ; float fDivisor
    movss xmm4, dword [__f32_1]
    movss dword [v_fDivisor], xmm4
    ; float fRem
    movss xmm4, dword [v_fDividend]
    movss xmm5, dword [v_fDivisor]
    mov rax, rsp
    and rsp, -16
    sub rsp, 16
    mov qword [rsp], rax
    movss xmm0, xmm4
    movss xmm1, xmm5
    call fmodf
    mov rsp, qword [rsp]
    movss xmm4, xmm0
    movss dword [v_fRem], xmm4
    ; double dDividend
    movsd xmm4, qword [__f64_0]
    movsd qword [v_dDividend], xmm4
    ; double dDivisor
    movsd xmm4, qword [__f64_1]
    movsd qword [v_dDivisor], xmm4
    ; double dRem
    movsd xmm4, qword [v_dDividend]
    movsd xmm5, qword [v_dDivisor]
    mov rax, rsp
    and rsp, -16
    sub rsp, 16
    mov qword [rsp], rax
    movsd xmm0, xmm4
    movsd xmm1, xmm5
    call fmod
    mov rsp, qword [rsp]
    movsd xmm4, xmm0
    movsd qword [v_dRem], xmm4
    ; double negZeroRem
    movsd xmm4, qword [__f64_2]
    movsd xmm0, qword [__f64_sign_mask]
    xorpd xmm4, xmm0
    movsd xmm5, qword [__f64_3]
    mov rax, rsp
    and rsp, -16
    sub rsp, 16
    mov qword [rsp], rax
    movsd xmm0, xmm4
    movsd xmm1, xmm5
    call fmod
    mov rsp, qword [rsp]
    movsd xmm4, xmm0
    movsd qword [v_negZeroRem], xmm4
    ; double infRem
    movsd xmm4, qword [__f64_4]
    movsd xmm5, qword [__f64_3]
    movsd xmm6, qword [__f64_2]
    divsd xmm5, xmm6
    mov rax, rsp
    and rsp, -16
    sub rsp, 16
    mov qword [rsp], rax
    movsd xmm0, xmm4
    movsd xmm1, xmm5
    call fmod
    mov rsp, qword [rsp]
    movsd xmm4, xmm0
    movsd qword [v_infRem], xmm4
    ; double zeroDivRem
    movsd xmm4, qword [__f64_4]
    movsd xmm5, qword [__f64_2]
    mov rax, rsp
    and rsp, -16
    sub rsp, 16
    mov qword [rsp], rax
    movsd xmm0, xmm4
    movsd xmm1, xmm5
    call fmod
    mov rsp, qword [rsp]
    movsd xmm4, xmm0
    movsd qword [v_zeroDivRem], xmm4
    ; double nested
    movsd xmm4, qword [v_dDividend]
    movsd xmm5, qword [__f64_5]
    addsd xmm4, xmm5
    movsd xmm5, qword [v_dRem]
    movsd xmm6, qword [__f64_3]
    subsd xmm5, xmm6
    mulsd xmm4, xmm5
    movsd xmm5, qword [__f64_6]
    divsd xmm4, xmm5
    movsd qword [v_nested], xmm4
    lea rsi, [__name_v_fDividend]
    mov eax, dword [v_fDividend]
    call __print_f32
    lea rsi, [__name_v_fDivisor]
    mov eax, dword [v_fDivisor]
    call __print_f32
    lea rsi, [__name_v_fRem]
    mov eax, dword [v_fRem]
    call __print_f32
    lea rsi, [__name_v_dDividend]
    mov rax, qword [v_dDividend]
    call __print_f64
    lea rsi, [__name_v_dDivisor]
    mov rax, qword [v_dDivisor]
    call __print_f64
    lea rsi, [__name_v_dRem]
    mov rax, qword [v_dRem]
    call __print_f64
    lea rsi, [__name_v_negZeroRem]
    mov rax, qword [v_negZeroRem]
    call __print_f64
    lea rsi, [__name_v_infRem]
    mov rax, qword [v_infRem]
    call __print_f64
    lea rsi, [__name_v_zeroDivRem]
    mov rax, qword [v_zeroDivRem]
    call __print_f64
    lea rsi, [__name_v_nested]
    mov rax, qword [v_nested]
    call __print_f64
    xor edi, edi
    call fflush
    xor eax, eax
    pop rbp
    ret
