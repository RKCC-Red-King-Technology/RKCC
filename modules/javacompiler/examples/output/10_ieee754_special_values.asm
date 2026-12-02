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
    __name_v_posInf: db "posInf", 0
    __name_v_negInf: db "negInf", 0
    __name_v_nanVal: db "nanVal", 0
    __name_v_negZero: db "negZero", 0
    __name_v_fPosInf: db "fPosInf", 0
    __name_v_fNegZero: db "fNegZero", 0
    __name_v_fNan: db "fNan", 0
    __name_v_nanToInt: db "nanToInt", 0
    __name_v_posInfToInt: db "posInfToInt", 0
    __name_v_negInfToInt: db "negInfToInt", 0
    __name_v_nanToLong: db "nanToLong", 0
    __name_v_posInfToLong: db "posInfToLong", 0
    __name_v_negInfToLong: db "negInfToLong", 0

section .rodata
    align 16
    __f32_sign_mask: dd 0x80000000, 0, 0, 0
    align 16
    __f64_sign_mask: dq 0x8000000000000000, 0
    align 4
    __f32_0: dd 0x3f800000
    align 4
    __f32_1: dd 0x0
    align 8
    __f64_0: dq 0x3ff0000000000000
    align 8
    __f64_1: dq 0x0

section .bss
    __numbuf: resb 32
    alignb 8
    v_posInf: resq 1
    alignb 8
    v_negInf: resq 1
    alignb 8
    v_nanVal: resq 1
    alignb 8
    v_negZero: resq 1
    alignb 4
    v_fPosInf: resd 1
    alignb 4
    v_fNegZero: resd 1
    alignb 4
    v_fNan: resd 1
    alignb 4
    v_nanToInt: resd 1
    alignb 4
    v_posInfToInt: resd 1
    alignb 4
    v_negInfToInt: resd 1
    alignb 8
    v_nanToLong: resq 1
    alignb 8
    v_posInfToLong: resq 1
    alignb 8
    v_negInfToLong: resq 1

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
    ; double posInf
    movsd xmm4, qword [__f64_0]
    movsd xmm5, qword [__f64_1]
    divsd xmm4, xmm5
    movsd qword [v_posInf], xmm4
    ; double negInf
    movsd xmm4, qword [__f64_0]
    movsd xmm0, qword [__f64_sign_mask]
    xorpd xmm4, xmm0
    movsd xmm5, qword [__f64_1]
    divsd xmm4, xmm5
    movsd qword [v_negInf], xmm4
    ; double nanVal
    movsd xmm4, qword [__f64_1]
    movsd xmm5, qword [__f64_1]
    divsd xmm4, xmm5
    movsd qword [v_nanVal], xmm4
    ; double negZero
    movsd xmm4, qword [__f64_1]
    movsd xmm0, qword [__f64_sign_mask]
    xorpd xmm4, xmm0
    movsd qword [v_negZero], xmm4
    ; float fPosInf
    movss xmm4, dword [__f32_0]
    movss xmm5, dword [__f32_1]
    divss xmm4, xmm5
    movss dword [v_fPosInf], xmm4
    ; float fNegZero
    movss xmm4, dword [__f32_1]
    movss xmm0, dword [__f32_sign_mask]
    xorps xmm4, xmm0
    movss dword [v_fNegZero], xmm4
    ; float fNan
    movss xmm4, dword [__f32_1]
    movss xmm5, dword [__f32_1]
    divss xmm4, xmm5
    movss dword [v_fNan], xmm4
    ; int nanToInt
    movsd xmm4, qword [v_nanVal]
    cvttsd2si ebx, xmm4
    cmp ebx, -2147483648
    jne .L_fp_to_int_done_1
    xorpd xmm0, xmm0
    ucomisd xmm4, xmm0
    jp .L_fp_to_int_nan_0
    jbe .L_fp_to_int_done_1
    mov ebx, 2147483647
    jmp .L_fp_to_int_done_1
.L_fp_to_int_nan_0:
    xor ebx, ebx
.L_fp_to_int_done_1:
    mov dword [v_nanToInt], ebx
    ; int posInfToInt
    movsd xmm4, qword [v_posInf]
    cvttsd2si ebx, xmm4
    cmp ebx, -2147483648
    jne .L_fp_to_int_done_3
    xorpd xmm0, xmm0
    ucomisd xmm4, xmm0
    jp .L_fp_to_int_nan_2
    jbe .L_fp_to_int_done_3
    mov ebx, 2147483647
    jmp .L_fp_to_int_done_3
.L_fp_to_int_nan_2:
    xor ebx, ebx
.L_fp_to_int_done_3:
    mov dword [v_posInfToInt], ebx
    ; int negInfToInt
    movsd xmm4, qword [v_negInf]
    cvttsd2si ebx, xmm4
    cmp ebx, -2147483648
    jne .L_fp_to_int_done_5
    xorpd xmm0, xmm0
    ucomisd xmm4, xmm0
    jp .L_fp_to_int_nan_4
    jbe .L_fp_to_int_done_5
    mov ebx, 2147483647
    jmp .L_fp_to_int_done_5
.L_fp_to_int_nan_4:
    xor ebx, ebx
.L_fp_to_int_done_5:
    mov dword [v_negInfToInt], ebx
    ; long nanToLong
    movsd xmm4, qword [v_nanVal]
    cvttsd2si rbx, xmm4
    mov rax, 0x8000000000000000
    cmp rbx, rax
    jne .L_fp_to_int_done_7
    xorpd xmm0, xmm0
    ucomisd xmm4, xmm0
    jp .L_fp_to_int_nan_6
    jbe .L_fp_to_int_done_7
    mov rbx, 0x7fffffffffffffff
    jmp .L_fp_to_int_done_7
.L_fp_to_int_nan_6:
    xor ebx, ebx
.L_fp_to_int_done_7:
    mov qword [v_nanToLong], rbx
    ; long posInfToLong
    movsd xmm4, qword [v_posInf]
    cvttsd2si rbx, xmm4
    mov rax, 0x8000000000000000
    cmp rbx, rax
    jne .L_fp_to_int_done_9
    xorpd xmm0, xmm0
    ucomisd xmm4, xmm0
    jp .L_fp_to_int_nan_8
    jbe .L_fp_to_int_done_9
    mov rbx, 0x7fffffffffffffff
    jmp .L_fp_to_int_done_9
.L_fp_to_int_nan_8:
    xor ebx, ebx
.L_fp_to_int_done_9:
    mov qword [v_posInfToLong], rbx
    ; long negInfToLong
    movsd xmm4, qword [v_negInf]
    cvttsd2si rbx, xmm4
    mov rax, 0x8000000000000000
    cmp rbx, rax
    jne .L_fp_to_int_done_11
    xorpd xmm0, xmm0
    ucomisd xmm4, xmm0
    jp .L_fp_to_int_nan_10
    jbe .L_fp_to_int_done_11
    mov rbx, 0x7fffffffffffffff
    jmp .L_fp_to_int_done_11
.L_fp_to_int_nan_10:
    xor ebx, ebx
.L_fp_to_int_done_11:
    mov qword [v_negInfToLong], rbx
    lea rsi, [__name_v_posInf]
    mov rax, qword [v_posInf]
    call __print_f64
    lea rsi, [__name_v_negInf]
    mov rax, qword [v_negInf]
    call __print_f64
    lea rsi, [__name_v_nanVal]
    mov rax, qword [v_nanVal]
    call __print_f64
    lea rsi, [__name_v_negZero]
    mov rax, qword [v_negZero]
    call __print_f64
    lea rsi, [__name_v_fPosInf]
    mov eax, dword [v_fPosInf]
    call __print_f32
    lea rsi, [__name_v_fNegZero]
    mov eax, dword [v_fNegZero]
    call __print_f32
    lea rsi, [__name_v_fNan]
    mov eax, dword [v_fNan]
    call __print_f32
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_nanToInt]
    movsxd rdx, dword [v_nanToInt]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_posInfToInt]
    movsxd rdx, dword [v_posInfToInt]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_negInfToInt]
    movsxd rdx, dword [v_negInfToInt]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_nanToLong]
    mov rdx, qword [v_nanToLong]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_posInfToLong]
    mov rdx, qword [v_posInfToLong]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_negInfToLong]
    mov rdx, qword [v_negInfToLong]
    xor eax, eax
    call printf
    xor edi, edi
    call fflush
    xor eax, eax
    pop rbp
    ret
