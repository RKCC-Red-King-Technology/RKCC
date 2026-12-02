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
    __name_v_b: db "b", 0
    __name_v_s: db "s", 0
    __name_v_ch: db "ch", 0
    __name_v_i: db "i", 0
    __name_v_l: db "l", 0
    __name_v_f: db "f", 0
    __name_v_d: db "d", 0
    __name_v_iToF: db "iToF", 0
    __name_v_lToF: db "lToF", 0
    __name_v_fToD: db "fToD", 0
    __name_v_chain: db "chain", 0

section .rodata
    align 4
    __f32_0: dd 0x3fc00000
    align 8
    __f64_0: dq 0x3fd0000000000000

section .bss
    __numbuf: resb 32
    v_b: resb 1
    alignb 2
    v_s: resw 1
    alignb 2
    v_ch: resw 1
    alignb 4
    v_i: resd 1
    alignb 8
    v_l: resq 1
    alignb 4
    v_f: resd 1
    alignb 8
    v_d: resq 1
    alignb 4
    v_iToF: resd 1
    alignb 4
    v_lToF: resd 1
    alignb 8
    v_fToD: resq 1
    alignb 8
    v_chain: resq 1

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
    ; byte b
    mov ebx, 4
    movsx ebx, bl
    mov byte [v_b], bl
    ; short s
    mov ebx, 12
    movsx ebx, bx
    mov word [v_s], bx
    ; char ch
    mov ebx, 65
    mov word [v_ch], bx
    ; int i
    mov ebx, 100
    mov dword [v_i], ebx
    ; long l
    mov rbx, 0x12a05f200
    mov qword [v_l], rbx
    ; float f
    movss xmm4, dword [__f32_0]
    movss dword [v_f], xmm4
    ; double d
    movsd xmm4, qword [__f64_0]
    movsd qword [v_d], xmm4
    ; float iToF
    mov ebx, dword [v_i]
    movss xmm4, dword [v_f]
    cvtsi2ss xmm5, ebx
    addss xmm5, xmm4
    movss dword [v_iToF], xmm5
    ; float lToF
    mov rbx, qword [v_l]
    movss xmm5, dword [v_f]
    cvtsi2ss xmm4, rbx
    addss xmm4, xmm5
    movss dword [v_lToF], xmm4
    ; double fToD
    movss xmm4, dword [v_f]
    movsd xmm5, qword [v_d]
    cvtss2sd xmm4, xmm4
    addsd xmm4, xmm5
    movsd qword [v_fToD], xmm4
    ; double chain
    movsx ebx, byte [v_b]
    movsx esi, word [v_s]
    add ebx, esi
    movzx esi, word [v_ch]
    add ebx, esi
    movss xmm4, dword [v_f]
    cvtsi2ss xmm5, ebx
    mulss xmm5, xmm4
    movsd xmm4, qword [v_d]
    cvtss2sd xmm5, xmm5
    addsd xmm5, xmm4
    movsd qword [v_chain], xmm5
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_b]
    movsx rdx, byte [v_b]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_s]
    movsx rdx, word [v_s]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_ch]
    movzx edx, word [v_ch]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_i]
    movsxd rdx, dword [v_i]
    xor eax, eax
    call printf
    lea rdi, [__fmt_str_i64]
    lea rsi, [__name_v_l]
    mov rdx, qword [v_l]
    xor eax, eax
    call printf
    lea rsi, [__name_v_f]
    mov eax, dword [v_f]
    call __print_f32
    lea rsi, [__name_v_d]
    mov rax, qword [v_d]
    call __print_f64
    lea rsi, [__name_v_iToF]
    mov eax, dword [v_iToF]
    call __print_f32
    lea rsi, [__name_v_lToF]
    mov eax, dword [v_lToF]
    call __print_f32
    lea rsi, [__name_v_fToD]
    mov rax, qword [v_fToD]
    call __print_f64
    lea rsi, [__name_v_chain]
    mov rax, qword [v_chain]
    call __print_f64
    xor edi, edi
    call fflush
    xor eax, eax
    pop rbp
    ret
