package rkcc.compiler.codegen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Post-generation peephole optimizer for x86-64 NASM instruction sequences ({@code -O1}).
 *
 * <p>Operates strictly within basic blocks (never optimizing across labels, jumps, calls, or
 * syscalls) and handles comment lines transparently between consecutive instructions.</p>
 */
public final class PeepholeOptimizer {
    private static final int MAX_PASSES = 8;
    private static final Pattern LABEL_DEF = Pattern.compile("^([A-Za-z0-9_.$]+):\\s*(?:;.*)?$");
    private static final Pattern MEM_VAR_OPERAND = Pattern.compile(
            "^(byte|word|dword|qword)\\s+\\[(v_[A-Za-z0-9_]+)\\]$");

    private static final Map<String, String> GP_CANONICAL = Map.ofEntries(
            Map.entry("rax", "rax"), Map.entry("eax", "rax"), Map.entry("ax", "rax"), Map.entry("al", "rax"),
            Map.entry("rbx", "rbx"), Map.entry("ebx", "rbx"), Map.entry("bx", "rbx"), Map.entry("bl", "rbx"),
            Map.entry("rcx", "rcx"), Map.entry("ecx", "rcx"), Map.entry("cx", "rcx"), Map.entry("cl", "rcx"),
            Map.entry("rdx", "rdx"), Map.entry("edx", "rdx"), Map.entry("dx", "rdx"), Map.entry("dl", "rdx"),
            Map.entry("rsi", "rsi"), Map.entry("esi", "rsi"), Map.entry("si", "rsi"), Map.entry("sil", "rsi"),
            Map.entry("rdi", "rdi"), Map.entry("edi", "rdi"), Map.entry("di", "rdi"), Map.entry("dil", "rdi"),
            Map.entry("rbp", "rbp"), Map.entry("ebp", "rbp"), Map.entry("bp", "rbp"), Map.entry("bpl", "rbp"),
            Map.entry("rsp", "rsp"), Map.entry("esp", "rsp"), Map.entry("sp", "rsp"), Map.entry("spl", "rsp"),
            Map.entry("r8", "r8"), Map.entry("r8d", "r8"), Map.entry("r8w", "r8"), Map.entry("r8b", "r8"),
            Map.entry("r9", "r9"), Map.entry("r9d", "r9"), Map.entry("r9w", "r9"), Map.entry("r9b", "r9"),
            Map.entry("r10", "r10"), Map.entry("r10d", "r10"), Map.entry("r10w", "r10"), Map.entry("r10b", "r10"),
            Map.entry("r11", "r11"), Map.entry("r11d", "r11"), Map.entry("r11w", "r11"), Map.entry("r11b", "r11"),
            Map.entry("r12", "r12"), Map.entry("r12d", "r12"), Map.entry("r12w", "r12"), Map.entry("r12b", "r12"),
            Map.entry("r13", "r13"), Map.entry("r13d", "r13"), Map.entry("r13w", "r13"), Map.entry("r13b", "r13"),
            Map.entry("r14", "r14"), Map.entry("r14d", "r14"), Map.entry("r14w", "r14"), Map.entry("r14b", "r14"),
            Map.entry("r15", "r15"), Map.entry("r15d", "r15"), Map.entry("r15w", "r15"), Map.entry("r15b", "r15")
    );

    /**
     * Optimizes the supplied NASM body lines and returns a new {@link AssemblyEmitter}.
     */
    public AssemblyEmitter optimize(AssemblyEmitter body) {
        if (body == null) {
            throw new IllegalArgumentException("body must not be null");
        }
        List<String> optimized = optimizeLines(body.getLines());
        AssemblyEmitter result = new AssemblyEmitter();
        for (String line : optimized) {
            result.raw(line);
        }
        return result;
    }

    /**
     * Optimizes an immutable list of NASM assembly lines to a fixed point (bounded by {@value #MAX_PASSES}).
     */
    public List<String> optimizeLines(List<String> inputLines) {
        if (inputLines == null) {
            throw new IllegalArgumentException("inputLines must not be null");
        }
        List<String> lines = new ArrayList<>(inputLines);
        for (int pass = 0; pass < MAX_PASSES; pass++) {
            boolean changed = runSinglePass(lines);
            if (!changed) {
                break;
            }
        }
        return List.copyOf(lines);
    }

    private boolean runSinglePass(List<String> lines) {
        boolean changed = false;

        // 1. Single-instruction simplifications
        for (int i = 0; i < lines.size(); i++) {
            ParsedInsn insn = parseInstruction(lines.get(i));
            if (insn == null) {
                continue;
            }
            if (isRedundantSelfMove(insn) || isNoOpArithmetic(insn)) {
                lines.remove(i);
                i--;
                changed = true;
                continue;
            }
            if (isZeroMove(insn)) {
                int nextIdx = nextCodeOrLabelIndex(lines, i + 1);
                ParsedInsn next = nextIdx >= 0 ? parseInstruction(lines.get(nextIdx)) : null;
                if (next == null || !isConditionalJump(next.op)) {
                    String reg32 = toReg32(insn.op1);
                    if (reg32 != null) {
                        lines.set(i, "    xor " + reg32 + ", " + reg32);
                        changed = true;
                    }
                }
            }
        }

        // 2. Two-instruction window optimizations (skipping comments/blank lines, never crossing labels)
        for (int i = 0; i < lines.size(); i++) {
            ParsedInsn first = parseInstruction(lines.get(i));
            if (first == null) {
                continue;
            }
            int nextIdx = nextCodeOrLabelIndex(lines, i + 1);
            if (nextIdx < 0) {
                continue;
            }
            String nextLine = lines.get(nextIdx);
            Matcher labelMatcher = LABEL_DEF.matcher(nextLine.trim());
            if (labelMatcher.matches()) {
                // jmp .L_x immediately followed by .L_x:
                if ("jmp".equals(first.op) && first.op1 != null && first.op1.equals(labelMatcher.group(1))) {
                    lines.remove(i);
                    i--;
                    changed = true;
                }
                continue;
            }

            ParsedInsn second = parseInstruction(nextLine);
            if (second == null) {
                continue;
            }

            // push rA; pop rB
            if ("push".equals(first.op) && "pop".equals(second.op)
                    && isGpReg(first.op1) && isGpReg(second.op1)) {
                if (first.op1.equals(second.op1)) {
                    lines.remove(nextIdx);
                    lines.remove(i);
                } else {
                    lines.set(i, "    mov " + second.op1 + ", " + first.op1);
                    lines.remove(nextIdx);
                }
                i = Math.max(-1, i - 1);
                changed = true;
                continue;
            }

            // Store-reload forwarding: mov <mem>, regA; mov regB, <mem>
            if (isSameWidthMoveOp(first.op, second.op)
                    && first.op1 != null && first.op2 != null
                    && second.op1 != null && second.op2 != null
                    && MEM_VAR_OPERAND.matcher(first.op1).matches()
                    && first.op1.equals(second.op2)
                    && isAnyRegister(first.op2)
                    && isAnyRegister(second.op1)
                    && registerWidthBits(first.op2) == registerWidthBits(second.op1)) {
                if (first.op2.equals(second.op1)) {
                    lines.remove(nextIdx);
                } else {
                    lines.set(nextIdx, "    " + second.op + " " + second.op1 + ", " + first.op2);
                }
                changed = true;
                continue;
            }

            // Dead register write: mov reg, X; mov/movsx/movzx/movsxd reg, Y (where Y doesn't read reg)
            if (isPureMoveWrite(first) && isAnyMoveWrite(second)
                    && first.op1 != null && second.op1 != null
                    && isAnyRegister(first.op1) && isAnyRegister(second.op1)
                    && canonicalRegister(first.op1).equals(canonicalRegister(second.op1))
                    && registerWidthBits(second.op1) >= registerWidthBits(first.op1)
                    && !operandMentionsRegister(second.op2, first.op1)) {
                lines.remove(i);
                i = Math.max(-1, i - 1);
                changed = true;
            }
        }

        return changed;
    }

    private static int nextCodeOrLabelIndex(List<String> lines, int start) {
        for (int i = start; i < lines.size(); i++) {
            String trimmed = lines.get(i).trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith(";")) {
                return i;
            }
        }
        return -1;
    }

    private static boolean isRedundantSelfMove(ParsedInsn insn) {
        return ("mov".equals(insn.op) || "movss".equals(insn.op) || "movsd".equals(insn.op))
                && insn.op1 != null
                && insn.op1.equals(insn.op2);
    }

    private static boolean isNoOpArithmetic(ParsedInsn insn) {
        if (insn.op1 == null || insn.op2 == null) {
            return false;
        }
        if (("add".equals(insn.op) || "sub".equals(insn.op)
                || "or".equals(insn.op) || "xor".equals(insn.op)
                || "shl".equals(insn.op) || "sar".equals(insn.op) || "shr".equals(insn.op))
                && isZeroLiteral(insn.op2)) {
            return true;
        }
        return "imul".equals(insn.op) && insn.op3 != null
                && insn.op1.equals(insn.op2) && "1".equals(insn.op3);
    }

    private static boolean isZeroMove(ParsedInsn insn) {
        return "mov".equals(insn.op) && insn.op1 != null && isGpReg(insn.op1)
                && isZeroLiteral(insn.op2)
                && registerWidthBits(insn.op1) >= 32;
    }

    private static boolean isZeroLiteral(String operand) {
        return "0".equals(operand) || "0x0".equals(operand);
    }

    private static boolean isConditionalJump(String op) {
        return op != null && op.startsWith("j") && !"jmp".equals(op);
    }

    private static boolean isSameWidthMoveOp(String op1, String op2) {
        return op1.equals(op2) && ("mov".equals(op1) || "movss".equals(op1) || "movsd".equals(op1));
    }

    private static boolean isPureMoveWrite(ParsedInsn insn) {
        return "mov".equals(insn.op) || "movss".equals(insn.op) || "movsd".equals(insn.op);
    }

    private static boolean isAnyMoveWrite(ParsedInsn insn) {
        return isPureMoveWrite(insn)
                || "movsx".equals(insn.op)
                || "movzx".equals(insn.op)
                || "movsxd".equals(insn.op);
    }

    private static boolean isGpReg(String operand) {
        return operand != null && GP_CANONICAL.containsKey(operand);
    }

    private static boolean isXmmReg(String operand) {
        return operand != null && operand.startsWith("xmm") && operand.length() <= 5;
    }

    private static boolean isAnyRegister(String operand) {
        return isGpReg(operand) || isXmmReg(operand);
    }

    private static String canonicalRegister(String reg) {
        if (isXmmReg(reg)) {
            return reg;
        }
        return GP_CANONICAL.getOrDefault(reg, reg);
    }

    private static int registerWidthBits(String reg) {
        if (isXmmReg(reg)) {
            return 128;
        }
        if (reg.startsWith("r") && reg.length() <= 3 && !reg.endsWith("d") && !reg.endsWith("w") && !reg.endsWith("b")) {
            return 64;
        }
        if (reg.equals("rax") || reg.equals("rbx") || reg.equals("rcx") || reg.equals("rdx")
                || reg.equals("rsi") || reg.equals("rdi") || reg.equals("rbp") || reg.equals("rsp")) {
            return 64;
        }
        if (reg.startsWith("e") || reg.endsWith("d")) {
            return 32;
        }
        if (reg.endsWith("w") || reg.equals("ax") || reg.equals("bx") || reg.equals("cx")
                || reg.equals("dx") || reg.equals("si") || reg.equals("di")
                || reg.equals("bp") || reg.equals("sp")) {
            return 16;
        }
        return 8;
    }

    private static String toReg32(String reg) {
        String canon = GP_CANONICAL.get(reg);
        if (canon == null) {
            return null;
        }
        return switch (canon) {
            case "rax" -> "eax";
            case "rbx" -> "ebx";
            case "rcx" -> "ecx";
            case "rdx" -> "edx";
            case "rsi" -> "esi";
            case "rdi" -> "edi";
            case "rbp" -> "ebp";
            case "rsp" -> "esp";
            default -> canon + "d";
        };
    }

    private static boolean operandMentionsRegister(String operand, String targetReg) {
        if (operand == null) {
            return false;
        }
        String canonTarget = canonicalRegister(targetReg);
        // Tokenize identifier-like segments in operand
        StringBuilder token = new StringBuilder();
        for (int i = 0; i <= operand.length(); i++) {
            char ch = i < operand.length() ? operand.charAt(i) : ' ';
            if (Character.isLetterOrDigit(ch) || ch == '_') {
                token.append(ch);
            } else if (!token.isEmpty()) {
                String tok = token.toString();
                if (isAnyRegister(tok) && canonicalRegister(tok).equals(canonTarget)) {
                    return true;
                }
                token.setLength(0);
            }
        }
        return false;
    }

    private static ParsedInsn parseInstruction(String rawLine) {
        String trimmed = rawLine.trim();
        if (trimmed.isEmpty() || trimmed.startsWith(";") || trimmed.startsWith("section ")
                || LABEL_DEF.matcher(trimmed).matches()) {
            return null;
        }
        int commentIdx = trimmed.indexOf(';');
        if (commentIdx >= 0) {
            trimmed = trimmed.substring(0, commentIdx).trim();
        }
        int spaceIdx = trimmed.indexOf(' ');
        if (spaceIdx < 0) {
            return new ParsedInsn(trimmed, null, null, null);
        }
        String op = trimmed.substring(0, spaceIdx).trim();
        String rest = trimmed.substring(spaceIdx + 1).trim();
        String[] parts = rest.split("\\s*,\\s*");
        String op1 = parts.length >= 1 ? parts[0].trim() : null;
        String op2 = parts.length >= 2 ? parts[1].trim() : null;
        String op3 = parts.length >= 3 ? parts[2].trim() : null;
        return new ParsedInsn(op, op1, op2, op3);
    }

    private record ParsedInsn(String op, String op1, String op2, String op3) { }
}
