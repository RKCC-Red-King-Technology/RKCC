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
    __name_v_exact: db "exact", 0
    __name_v_fFromD: db "fFromD", 0
    __name_v_iFromD: db "iFromD", 0
    __name_v_lFromD: db "lFromD", 0
    __name_v_sFromD: db "sFromD", 0
    __name_v_bFromD: db "bFromD", 0
    __name_v_cFromF: db "cFromF", 0
    __name_v_dFromI: db "dFromI", 0
    __name_v_fFromL: db "fFromL", 0

section .rodata
    align 4
    __f32_0: dd 0x4283cccd
    align 8
    __f64_0: dq 0x4072ce0000000000

section .bss
    __numbuf: resb 32
    alignb 8
    v_exact: resq 1
    alignb 4
    v_fFromD: resd 1
    alignb 4
    v_iFromD: resd 1
    alignb 8
    v_lFromD: resq 1
    alignb 2
    v_sFromD: resw 1
    v_bFromD: resb 1
    alignb 2
    v_cFromF: resw 1
    alignb 8
    v_dFromI: resq 1
    alignb 4
    v_fFromL: resd 1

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
    ; double exact
    movsd xmm4, qword [__f64_0]
    movsd qword [v_exact], xmm4
    ; float fFromD
    movsd xmm4, qword [v_exact]
    cvtsd2ss xmm4, xmm4
    movss dword [v_fFromD], xmm4
    ; int iFromD
    movsd xmm4, qword [v_exact]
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
    mov dword [v_iFromD], ebx
    ; long lFromD
    movsd xmm4, qword [v_exact]
    cvttsd2si rbx, xmm4
    mov rax, 0x8000000000000000
    cmp rbx, rax
    jne .L_fp_to_int_done_3
    xorpd xmm0, xmm0
    ucomisd xmm4, xmm0
    jp .L_fp_to_int_nan_2
    jbe .L_fp_to_int_done_3
    mov rbx, 0x7fffffffffffffff
    jmp .L_fp_to_int_done_3
.L_fp_to_int_nan_2:
    xor ebx, ebx
.L_fp_to_int_done_3:
    mov qword [v_lFromD], rbx
    ; short sFromD
    movsd xmm4, qword [v_exact]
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
    movsx ebx, bx
    mov word [v_sFromD], bx
    ; byte bFromD
    movsd xmm4, qword [v_exact]
    cvttsd2si ebx, xmm4
    cmp ebx, -2147483648
    jne .L_fp_to_int_done_7
    xorpd xmm0, xmm0
    ucomisd xmm4, xmm0
    jp .L_fp_to_int_nan_6
    jbe .L_fp_to_int_done_7
    mov ebx, 2147483647
    jmp .L_fp_to_int_done_7
.L_fp_to_int_nan_6:
    xor ebx, ebx
.L_fp_to_int_done_7:
    movsx ebx, bl
    mov byte [v_bFromD], bl
    ; char cFromF
    movss xmm4, dword [__f32_0]
    cvttss2si ebx, xmm4
    cmp ebx, -2147483648
    jne .L_fp_to_int_done_9
    xorps xmm0, xmm0
    ucomiss xmm4, xmm0
    jp .L_fp_to_int_nan_8
    jbe .L_fp_to_int_done_9
    mov ebx, 2147483647
    jmp .L_fp_to_int_done_9
.L_fp_to_int_nan_8:
    xor ebx, ebx
.L_fp_to_int_done_9:
    movzx ebx, bx
    mov word [v_cFromF], bx
    ; double dFromI
    mov ebx, dword [v_iFromD]
    cvtsi2sd xmm4, ebx
    movsd qword [v_dFromI], xmm4
    ; float fFromL
    mov rbx, 0x20000000000001
    cvtsi2ss xmm4, rbx
    movss dword [v_fFromL], xmm4
    lea rsi, [__name_v_exact]
    mov rax, qword [v_exact]
    call __print_f64
    lea rsi, [__name_v_fFromD]
    mov eax, dword [v_fFromD]
    call __print_f32
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_iFromD]
    movsxd rdx, dword [v_iFromD]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_lFromD]
    mov rdx, qword [v_lFromD]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_sFromD]
    movsx rdx, word [v_sFromD]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_bFromD]
    movsx rdx, byte [v_bFromD]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_cFromF]
    movzx edx, word [v_cFromF]
    xor eax, eax
    call printf
    lea rsi, [__name_v_dFromI]
    mov rax, qword [v_dFromI]
    call __print_f64
    lea rsi, [__name_v_fFromL]
    mov eax, dword [v_fFromL]
    call __print_f32
    xor edi, edi
    call fflush
    xor eax, eax
    pop rbp
    ret
