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
    __name_v_sciFloat: db "sciFloat", 0
    __name_v_negExpFloat: db "negExpFloat", 0
    __name_v_sciDouble: db "sciDouble", 0
    __name_v_hexDouble: db "hexDouble", 0
    __name_v_hexFloat: db "hexFloat", 0
    __name_v_hexGrouped: db "hexGrouped", 0
    __name_v_total: db "total", 0

section .rodata
    align 4
    __f32_0: dd 0x42fa0000
    align 4
    __f32_1: dd 0x3b23d70a
    align 4
    __f32_2: dd 0x40c00000
    align 8
    __f64_0: dq 0x44dfe185ca57c517
    align 8
    __f64_1: dq 0x4020000000000000
    align 8
    __f64_2: dq 0x408579a000000000

section .bss
    __numbuf: resb 32
    alignb 4
    v_sciFloat: resd 1
    alignb 4
    v_negExpFloat: resd 1
    alignb 8
    v_sciDouble: resq 1
    alignb 8
    v_hexDouble: resq 1
    alignb 4
    v_hexFloat: resd 1
    alignb 8
    v_hexGrouped: resq 1
    alignb 8
    v_total: resq 1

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
    ; float sciFloat
    movss xmm4, dword [__f32_0]
    movss dword [v_sciFloat], xmm4
    ; float negExpFloat
    movss xmm4, dword [__f32_1]
    movss dword [v_negExpFloat], xmm4
    ; double sciDouble
    movsd xmm4, qword [__f64_0]
    movsd qword [v_sciDouble], xmm4
    ; double hexDouble
    movsd xmm4, qword [__f64_1]
    movsd qword [v_hexDouble], xmm4
    ; float hexFloat
    movss xmm4, dword [__f32_2]
    movss dword [v_hexFloat], xmm4
    ; double hexGrouped
    movsd xmm4, qword [__f64_2]
    movsd qword [v_hexGrouped], xmm4
    ; double total
    movsd xmm4, qword [v_hexDouble]
    movss xmm5, dword [v_hexFloat]
    cvtss2sd xmm5, xmm5
    addsd xmm4, xmm5
    movss xmm5, dword [v_sciFloat]
    cvtss2sd xmm5, xmm5
    addsd xmm4, xmm5
    movsd qword [v_total], xmm4
    lea rsi, [__name_v_sciFloat]
    mov eax, dword [v_sciFloat]
    call __print_f32
    lea rsi, [__name_v_negExpFloat]
    mov eax, dword [v_negExpFloat]
    call __print_f32
    lea rsi, [__name_v_sciDouble]
    mov rax, qword [v_sciDouble]
    call __print_f64
    lea rsi, [__name_v_hexDouble]
    mov rax, qword [v_hexDouble]
    call __print_f64
    lea rsi, [__name_v_hexFloat]
    mov eax, dword [v_hexFloat]
    call __print_f32
    lea rsi, [__name_v_hexGrouped]
    mov rax, qword [v_hexGrouped]
    call __print_f64
    lea rsi, [__name_v_total]
    mov rax, qword [v_total]
    call __print_f64
    xor edi, edi
    call fflush
    xor eax, eax
    pop rbp
    ret
