package rkcc.compiler.codegen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.core.AssemblyBackend;
import rkcc.compiler.core.AssemblyGenerationContext;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.semantic.SemanticAnalysisResult;
import rkcc.compiler.semantic.SemanticNode;
import rkcc.compiler.semantic.TypedAst;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.BooleanType;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericType;
import rkcc.compiler.types.TypeCategory;
import rkcc.compiler.types.TypeDescriptor;

/** Generates complete Linux x86-64 NASM assembly from a validated SemanticNode tree. */
public class X86AssemblyGenerator implements AssemblyBackend {
    public static final String TARGET_NAME = "x86_64-nasm-proposed";

    /** Controls how variable values are printed at program exit. */
    public enum OutputMode {
        DEFAULT,
        RAW_BITS
    }

    @Override
    public String targetName() {
        return TARGET_NAME;
    }

    @Override
    public String emitAssembly(
            AstNode node,
            TypeDescriptor typeDescriptor,
            AssemblyGenerationContext context) {
        if (node == null || typeDescriptor == null || context == null) {
            throw new AssemblyException(
                    DiagnosticCode.GEN_INVALID_ASSEMBLY_OPERAND,
                    "node, typeDescriptor, and context must not be null",
                    null);
        }
        String arch = context.getTargetArchitecture();
        if (!arch.startsWith("x86_64")) {
            throw new AssemblyException(
                    DiagnosticCode.GEN_UNSUPPORTED_TARGET,
                    "Unsupported target architecture: " + arch,
                    node.location().orElse(null));
        }
        if (typeDescriptor.category() != TypeCategory.INTEGRAL
                && typeDescriptor.category() != TypeCategory.CHAR
                && typeDescriptor.category() != TypeCategory.FLOATING_POINT
                && typeDescriptor.category() != TypeCategory.BOOLEAN) {
            throw new AssemblyException(
                    DiagnosticCode.GEN_UNSUPPORTED_OPERATION,
                    "Unsupported type for x86-64 backend: " + typeDescriptor.typeName(),
                    node.location().orElse(null));
        }
        AssemblyEmitter emitter = new AssemblyEmitter();
        context.getSectionHint().ifPresent(emitter::section);
        emitter.comment("x86-64 " + typeDescriptor.typeName() + " " + node.nodeKind());
        return emitter.toString();
    }

    public String generate(SemanticNode program) {
        return generate(program, null, OutputMode.DEFAULT);
    }

    public String generate(SemanticNode program, SemanticAnalysisResult analysis) {
        return generate(program, analysis, OutputMode.DEFAULT);
    }

    public String generateRawBits(SemanticNode program, SemanticAnalysisResult analysis) {
        return generate(program, analysis, OutputMode.RAW_BITS);
    }

    public String generate(SemanticNode program, SemanticAnalysisResult analysis, OutputMode outputMode) {
        if (program == null) {
            throw new AssemblyException("Program AST must not be null");
        }
        if (analysis != null && !analysis.success()) {
            throw new AssemblyException("Cannot generate assembly when semantic analysis failed");
        }
        OutputMode mode = outputMode == null ? OutputMode.DEFAULT : outputMode;

        TypedAst typedAst = analysis == null ? null : analysis.typedAst();
        AssemblyEmitter body = new AssemblyEmitter();
        MemoryAllocator memory = new MemoryAllocator();
        RegisterAllocator registers = new RegisterAllocator();
        XmmRegisterAllocator xmmRegisters = new XmmRegisterAllocator();

        InstructionGenerator generator =
                new InstructionGenerator(body, registers, xmmRegisters, memory, typedAst);
        generator.generateStatement(program);

        boolean useLibcRuntime = memory.hasFloatingPoint() || mode == OutputMode.RAW_BITS;
        AssemblyEmitter out = new AssemblyEmitter();
        out.raw("default rel");
        if (useLibcRuntime) {
            out.raw("global main");
            out.raw("extern printf");
            out.raw("extern fflush");
            out.raw("extern fmod");
            out.raw("extern fmodf");
        } else {
            out.raw("global _start");
        }
        out.blank();

        emitDataSection(out, memory, useLibcRuntime, mode);
        if (memory.hasRodataConstants()) {
            out.blank();
            memory.emitRodata(out);
        }
        out.blank();

        out.section(".bss");
        out.raw("    __numbuf: resb 32");
        memory.emitBss(out);
        out.blank();

        out.section(".text");
        if (useLibcRuntime) {
            emitDivZeroHelper(out);
            out.blank();
            if (mode == OutputMode.DEFAULT) {
                emitPrintFloat32Helper(out);
                out.blank();
                emitPrintFloat64Helper(out);
                out.blank();
            }
            out.label("main");
            out.emit("push", "rbp");
            out.emit("mov", "rbp", "rsp");
            out.append(body);
            emitLibcVariablePrints(out, memory, mode);
            out.emit("xor", "edi", "edi");
            out.emit("call", "fflush");
            out.emit("xor", "eax", "eax");
            out.emit("pop", "rbp");
            out.emit("ret");
            return out.toString();
        }

        emitPrintHelper(out);
        out.blank();
        emitDivZeroHelper(out);
        out.blank();

        out.label("_start");
        out.append(body);
        emitVariablePrints(out, memory);
        out.emit("mov", "rax", "60");
        out.emit("xor", "rdi", "rdi");
        out.emit("syscall");
        return out.toString();
    }

    public void generateToFile(SemanticNode program, Path outputFile) {
        generateToFile(program, null, outputFile);
    }

    public void generateToFile(SemanticNode program, SemanticAnalysisResult analysis, Path outputFile) {
        try {
            Files.writeString(outputFile, generate(program, analysis));
        } catch (IOException e) {
            throw new AssemblyException("Failed to write assembly file: " + outputFile, e);
        }
    }

    private void emitDataSection(
            AssemblyEmitter out,
            MemoryAllocator memory,
            boolean useLibcRuntime,
            OutputMode mode) {
        out.section(".data");
        out.raw("    __div_zero_msg: db \"ArithmeticException: / by zero\", 10");
        out.raw("    __div_zero_len: equ $ - __div_zero_msg");
        if (useLibcRuntime) {
            out.raw("    __fmt_str_i64: db \"%s=%lld\", 10, 0");
            if (mode == OutputMode.RAW_BITS) {
                out.raw("    __fmt_str_f32_bits: db \"%s=0x%08x\", 10, 0");
                out.raw("    __fmt_str_f64_bits: db \"%s=0x%016llx\", 10, 0");
            } else {
                out.raw("    __fmt_str_f32_val: db \"%s=%.9g\", 10, 0");
                out.raw("    __fmt_str_f64_val: db \"%s=%.17g\", 10, 0");
                out.raw("    __fmt_str_special: db \"%s=%s\", 10, 0");
                out.raw("    __str_pos_zero: db \"0.0\", 0");
                out.raw("    __str_neg_zero: db \"-0.0\", 0");
                out.raw("    __str_pos_inf: db \"Infinity\", 0");
                out.raw("    __str_neg_inf: db \"-Infinity\", 0");
                out.raw("    __str_nan: db \"NaN\", 0");
            }
            for (Map.Entry<String, String> entry : memory.getRootVariables().entrySet()) {
                String name = entry.getKey();
                String label = entry.getValue();
                out.raw("    __name_" + label + ": db \"" + name + "\", 0");
            }
            return;
        }
        for (Map.Entry<String, String> entry : memory.getRootVariables().entrySet()) {
            String name = entry.getKey();
            String label = entry.getValue();
            out.raw("    __lbl_" + label + ": db \"" + name + "=\"");
            out.raw("    __lbl_" + label + "_len: equ $ - __lbl_" + label);
        }
    }

    private void emitLibcVariablePrints(AssemblyEmitter out, MemoryAllocator memory, OutputMode mode) {
        for (Map.Entry<String, String> entry : memory.getRootVariables().entrySet()) {
            String label = entry.getValue();
            TypeDescriptor descriptor = memory.getDescriptorByLabel(label);
            if (descriptor == BooleanType.BOOLEAN) {
                out.emit("lea", "rdi", "[__fmt_str_i64]");
                out.emit("lea", "rsi", "[__name_" + label + "]");
                out.emit("movzx", "edx", "byte [" + label + "]");
                out.emit("xor", "eax", "eax");
                out.emit("call", "printf");
                continue;
            }
            NumericType type = (NumericType) descriptor;
            if (type instanceof IntegerType intType) {
                out.emit("lea", "rdi", "[__fmt_str_i64]");
                out.emit("lea", "rsi", "[__name_" + label + "]");
                switch (intType) {
                    case BYTE -> out.emit("movsx", "rdx", "byte [" + label + "]");
                    case SHORT -> out.emit("movsx", "rdx", "word [" + label + "]");
                    case CHAR -> out.emit("movzx", "edx", "word [" + label + "]");
                    case INT -> out.emit("movsxd", "rdx", "dword [" + label + "]");
                    case LONG -> out.emit("mov", "rdx", "qword [" + label + "]");
                }
                out.emit("xor", "eax", "eax");
                out.emit("call", "printf");
                continue;
            }
            if (mode == OutputMode.RAW_BITS) {
                if (type == FloatingPointType.FLOAT) {
                    out.emit("lea", "rdi", "[__fmt_str_f32_bits]");
                    out.emit("lea", "rsi", "[__name_" + label + "]");
                    out.emit("mov", "edx", "dword [" + label + "]");
                } else {
                    out.emit("lea", "rdi", "[__fmt_str_f64_bits]");
                    out.emit("lea", "rsi", "[__name_" + label + "]");
                    out.emit("mov", "rdx", "qword [" + label + "]");
                }
                out.emit("xor", "eax", "eax");
                out.emit("call", "printf");
                continue;
            }
            out.emit("lea", "rsi", "[__name_" + label + "]");
            if (type == FloatingPointType.FLOAT) {
                out.emit("mov", "eax", "dword [" + label + "]");
                out.emit("call", "__print_f32");
            } else {
                out.emit("mov", "rax", "qword [" + label + "]");
                out.emit("call", "__print_f64");
            }
        }
    }

    private void emitPrintFloat32Helper(AssemblyEmitter out) {
        out.label("__print_f32");
        out.emit("push", "rbp");
        out.emit("mov", "rbp", "rsp");
        out.emit("test", "eax", "eax");
        out.emit("jz", ".pos_zero");
        out.emit("cmp", "eax", "0x80000000");
        out.emit("je", ".neg_zero");
        out.emit("cmp", "eax", "0x7f800000");
        out.emit("je", ".pos_inf");
        out.emit("cmp", "eax", "0xff800000");
        out.emit("je", ".neg_inf");
        out.emit("mov", "ecx", "eax");
        out.emit("and", "ecx", "0x7fffffff");
        out.emit("cmp", "ecx", "0x7f800000");
        out.emit("ja", ".nan");
        out.emit("movd", "xmm0", "eax");
        out.emit("cvtss2sd", "xmm0", "xmm0");
        out.emit("lea", "rdi", "[__fmt_str_f32_val]");
        out.emit("mov", "eax", "1");
        out.emit("call", "printf");
        out.emit("jmp", ".done");
        out.label(".pos_zero");
        out.emit("lea", "rdx", "[__str_pos_zero]");
        out.emit("jmp", ".special");
        out.label(".neg_zero");
        out.emit("lea", "rdx", "[__str_neg_zero]");
        out.emit("jmp", ".special");
        out.label(".pos_inf");
        out.emit("lea", "rdx", "[__str_pos_inf]");
        out.emit("jmp", ".special");
        out.label(".neg_inf");
        out.emit("lea", "rdx", "[__str_neg_inf]");
        out.emit("jmp", ".special");
        out.label(".nan");
        out.emit("lea", "rdx", "[__str_nan]");
        out.label(".special");
        out.emit("lea", "rdi", "[__fmt_str_special]");
        out.emit("xor", "eax", "eax");
        out.emit("call", "printf");
        out.label(".done");
        out.emit("pop", "rbp");
        out.emit("ret");
    }

    private void emitPrintFloat64Helper(AssemblyEmitter out) {
        out.label("__print_f64");
        out.emit("push", "rbp");
        out.emit("mov", "rbp", "rsp");
        out.emit("test", "rax", "rax");
        out.emit("jz", ".pos_zero");
        out.emit("mov", "rcx", "0x8000000000000000");
        out.emit("cmp", "rax", "rcx");
        out.emit("je", ".neg_zero");
        out.emit("mov", "rcx", "0x7ff0000000000000");
        out.emit("cmp", "rax", "rcx");
        out.emit("je", ".pos_inf");
        out.emit("mov", "rcx", "0xfff0000000000000");
        out.emit("cmp", "rax", "rcx");
        out.emit("je", ".neg_inf");
        out.emit("mov", "rcx", "0x7fffffffffffffff");
        out.emit("and", "rcx", "rax");
        out.emit("mov", "rdx", "0x7ff0000000000000");
        out.emit("cmp", "rcx", "rdx");
        out.emit("ja", ".nan");
        out.emit("movq", "xmm0", "rax");
        out.emit("lea", "rdi", "[__fmt_str_f64_val]");
        out.emit("mov", "eax", "1");
        out.emit("call", "printf");
        out.emit("jmp", ".done");
        out.label(".pos_zero");
        out.emit("lea", "rdx", "[__str_pos_zero]");
        out.emit("jmp", ".special");
        out.label(".neg_zero");
        out.emit("lea", "rdx", "[__str_neg_zero]");
        out.emit("jmp", ".special");
        out.label(".pos_inf");
        out.emit("lea", "rdx", "[__str_pos_inf]");
        out.emit("jmp", ".special");
        out.label(".neg_inf");
        out.emit("lea", "rdx", "[__str_neg_inf]");
        out.emit("jmp", ".special");
        out.label(".nan");
        out.emit("lea", "rdx", "[__str_nan]");
        out.label(".special");
        out.emit("lea", "rdi", "[__fmt_str_special]");
        out.emit("xor", "eax", "eax");
        out.emit("call", "printf");
        out.label(".done");
        out.emit("pop", "rbp");
        out.emit("ret");
    }

    private void emitVariablePrints(AssemblyEmitter out, MemoryAllocator memory) {
        for (Map.Entry<String, String> entry : memory.getRootVariables().entrySet()) {
            String label = entry.getValue();
            TypeDescriptor descriptor = memory.getDescriptorByLabel(label);

            out.emit("mov", "eax", "1");
            out.emit("mov", "edi", "1");
            out.emit("lea", "rsi", "[__lbl_" + label + "]");
            out.emit("mov", "edx", "__lbl_" + label + "_len");
            out.emit("syscall");

            if (descriptor == BooleanType.BOOLEAN) {
                out.emit("movzx", "eax", "byte [" + label + "]");
            } else {
                IntegerType type = (IntegerType) descriptor;
                switch (type) {
                    case BYTE -> out.emit("movsx", "rax", "byte [" + label + "]");
                    case SHORT -> out.emit("movsx", "rax", "word [" + label + "]");
                    case CHAR -> out.emit("movzx", "eax", "word [" + label + "]");
                    case INT -> out.emit("movsxd", "rax", "dword [" + label + "]");
                    case LONG -> out.emit("mov", "rax", "qword [" + label + "]");
                }
            }
            out.emit("call", "__print_i64");
        }
    }

    /** Prints signed 64-bit integer in RAX followed by a newline via sys_write. */
    private void emitPrintHelper(AssemblyEmitter out) {
        out.label("__print_i64");
        out.emit("lea", "rsi", "[__numbuf + 31]");
        out.emit("mov", "byte [rsi]", "10");
        out.emit("xor", "r8d", "r8d");
        out.emit("test", "rax", "rax");
        out.emit("jns", ".pos");
        out.emit("mov", "r8d", "1");
        out.emit("neg", "rax");
        out.label(".pos");
        out.emit("mov", "rcx", "10");
        out.label(".loop");
        out.emit("xor", "edx", "edx");
        out.emit("div", "rcx");
        out.emit("add", "dl", "'0'");
        out.emit("dec", "rsi");
        out.emit("mov", "[rsi]", "dl");
        out.emit("test", "rax", "rax");
        out.emit("jnz", ".loop");
        out.emit("test", "r8d", "r8d");
        out.emit("jz", ".write");
        out.emit("dec", "rsi");
        out.emit("mov", "byte [rsi]", "'-'");
        out.label(".write");
        out.emit("lea", "rdx", "[__numbuf + 32]");
        out.emit("sub", "rdx", "rsi");
        out.emit("mov", "eax", "1");
        out.emit("mov", "edi", "1");
        out.emit("syscall");
        out.emit("ret");
    }

    private void emitDivZeroHelper(AssemblyEmitter out) {
        out.label("__div_zero");
        out.emit("mov", "eax", "1");
        out.emit("mov", "edi", "2");
        out.emit("lea", "rsi", "[__div_zero_msg]");
        out.emit("mov", "edx", "__div_zero_len");
        out.emit("syscall");
        out.emit("mov", "rax", "60");
        out.emit("mov", "rdi", "1");
        out.emit("syscall");
    }
}
