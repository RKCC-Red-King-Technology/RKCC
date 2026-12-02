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
    __name_v_base: db "base", 0
    __name_v_scale: db "scale", 0
    __name_v_weight: db "weight", 0
    __name_v_bias: db "bias", 0
    __name_v_weighted: db "weighted", 0
    __name_v_discrete: db "discrete", 0
    __name_v_packed: db "packed", 0
    __name_v_roundTrip: db "roundTrip", 0

section .rodata
    align 4
    __f32_0: dd 0x3f400000
    align 8
    __f64_0: dq 0x4029400000000000
    align 8
    __f64_1: dq 0x4008000000000000
    align 8
    __f64_2: dq 0x4014000000000000

section .bss
    __numbuf: resb 32
    alignb 4
    v_base: resd 1
    alignb 8
    v_scale: resq 1
    alignb 4
    v_weight: resd 1
    alignb 8
    v_bias: resq 1
    alignb 8
    v_weighted: resq 1
    alignb 4
    v_discrete: resd 1
    v_packed: resb 1
    alignb 8
    v_roundTrip: resq 1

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
    ; int base
    mov ebx, 7
    mov dword [v_base], ebx
    ; long scale
    mov rbx, 0x186a0
    mov qword [v_scale], rbx
    ; float weight
    movss xmm4, dword [__f32_0]
    movss dword [v_weight], xmm4
    ; double bias
    movsd xmm4, qword [__f64_0]
    movsd qword [v_bias], xmm4
    ; double weighted
    mov ebx, dword [v_base]
    movss xmm4, dword [v_weight]
    cvtsi2ss xmm5, ebx
    mulss xmm5, xmm4
    mov rbx, qword [v_scale]
    mov esi, 97
    movsxd rsi, esi
    test rsi, rsi
    jz __div_zero
    mov rax, 0x8000000000000000
    cmp rbx, rax
    jne .L_div_ok_0
    cmp rsi, -1
    jne .L_div_ok_0
    xor ebx, ebx
    jmp .L_div_done_1
.L_div_ok_0:
    mov rax, rbx
    cqo
    idiv rsi
    mov rbx, rdx
.L_div_done_1:
    cvtsi2ss xmm4, rbx
    addss xmm5, xmm4
    movsd xmm4, qword [v_bias]
    cvtss2sd xmm5, xmm5
    mulsd xmm5, xmm4
    movsd qword [v_weighted], xmm5
    ; int discrete
    movsd xmm5, qword [v_weighted]
    movsd xmm4, qword [__f64_1]
    divsd xmm5, xmm4
    movsd xmm4, qword [v_bias]
    movsd xmm6, qword [__f64_2]
    mov rax, rsp
    and rsp, -16
    sub rsp, 16
    mov qword [rsp], rax
    movsd qword [rsp + 8], xmm5
    movsd xmm0, xmm4
    movsd xmm1, xmm6
    call fmod
    movsd xmm5, qword [rsp + 8]
    mov rsp, qword [rsp]
    movsd xmm4, xmm0
    cvtsd2ss xmm4, xmm4
    cvtss2sd xmm4, xmm4
    addsd xmm5, xmm4
    cvttsd2si ebx, xmm5
    cmp ebx, -2147483648
    jne .L_fp_to_int_done_3
    xorpd xmm0, xmm0
    ucomisd xmm5, xmm0
    jp .L_fp_to_int_nan_2
    jbe .L_fp_to_int_done_3
    mov ebx, 2147483647
    jmp .L_fp_to_int_done_3
.L_fp_to_int_nan_2:
    xor ebx, ebx
.L_fp_to_int_done_3:
    mov dword [v_discrete], ebx
    ; byte packed
    mov ebx, dword [v_discrete]
    movss xmm5, dword [v_weight]
    cvttss2si esi, xmm5
    cmp esi, -2147483648
    jne .L_fp_to_int_done_5
    xorps xmm0, xmm0
    ucomiss xmm5, xmm0
    jp .L_fp_to_int_nan_4
    jbe .L_fp_to_int_done_5
    mov esi, 2147483647
    jmp .L_fp_to_int_done_5
.L_fp_to_int_nan_4:
    xor esi, esi
.L_fp_to_int_done_5:
    add ebx, esi
    movsx ebx, bl
    mov byte [v_packed], bl
    ; double roundTrip
    mov ebx, dword [v_discrete]
    cvtsi2sd xmm5, ebx
    movsx ebx, byte [v_packed]
    cvtsi2sd xmm4, ebx
    subsd xmm5, xmm4
    movss xmm4, dword [v_weight]
    cvtss2sd xmm4, xmm4
    divsd xmm5, xmm4
    movsd qword [v_roundTrip], xmm5
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_base]
    movsxd rdx, dword [v_base]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_scale]
    mov rdx, qword [v_scale]
    xor eax, eax
    call printf
    lea rsi, [__name_v_weight]
    mov eax, dword [v_weight]
    call __print_f32
    lea rsi, [__name_v_bias]
    mov rax, qword [v_bias]
    call __print_f64
    lea rsi, [__name_v_weighted]
    mov rax, qword [v_weighted]
    call __print_f64
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_discrete]
    movsxd rdx, dword [v_discrete]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_packed]
    movsx rdx, byte [v_packed]
    xor eax, eax
    call printf
    lea rsi, [__name_v_roundTrip]
    mov rax, qword [v_roundTrip]
    call __print_f64
    xor edi, edi
    call fflush
    xor eax, eax
    pop rbp
    ret
