package rkcc.compiler.ir;

import java.util.Objects;

/**
 * Formats a {@link TacProgram} or individual {@link TacInstruction}s into readable text
 * for CLI inspection and debugging.
 */
public final class TacFormatter {

    public String format(TacProgram program) {
        Objects.requireNonNull(program, "program must not be null");
        StringBuilder sb = new StringBuilder();
        sb.append("; TAC Program: ").append(program.sourceName())
                .append(" (instructions=").append(program.instructions().size())
                .append(", temps=").append(program.temporaryCount())
                .append(", blocks=").append(program.basicBlocks().size())
                .append(")\n");

        for (TacBasicBlock block : program.basicBlocks()) {
            sb.append(block.id()).append(":");
            if (block.entry() || block.exit()) {
                sb.append(" [");
                if (block.entry()) sb.append("entry");
                if (block.entry() && block.exit()) sb.append(", ");
                if (block.exit()) sb.append("exit");
                sb.append(']');
            }
            sb.append('\n');
            for (TacInstruction insn : block.instructions()) {
                sb.append("  ").append(String.format("%4d", insn.index())).append(": ")
                        .append(formatInstruction(insn));
                insn.metadata().sourceLocation().ifPresent(loc ->
                        sb.append("  ; @").append(loc.line()).append(':').append(loc.column()));
                if (insn.metadata().mayTrap()) {
                    sb.append(" [mayTrap]");
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    public String formatInstruction(TacInstruction insn) {
        TacOpcode op = insn.opcode();
        return switch (op) {
            case NOP -> "nop";
            case LABEL -> insn.operands().get(0).format() + ":";
            case JUMP -> "goto " + insn.operands().get(0).format();
            case BRANCH_IF_TRUE -> "if " + insn.operands().get(0).format()
                    + " goto " + insn.operands().get(1).format();
            case BRANCH_IF_FALSE -> "ifFalse " + insn.operands().get(0).format()
                    + " goto " + insn.operands().get(1).format();
            case ASSIGN -> insn.destination().orElseThrow().format()
                    + " = " + insn.operands().get(0).format()
                    + " : " + insn.resultType().orElseThrow().typeName();
            case CAST -> insn.destination().orElseThrow().format()
                    + " = (" + insn.resultType().orElseThrow().typeName() + ") "
                    + insn.operands().get(0).format();
            case NEG, UNARY_PLUS, BIT_NOT -> insn.destination().orElseThrow().format()
                    + " = " + symbolFor(op) + insn.operands().get(0).format()
                    + " : " + insn.resultType().orElseThrow().typeName();
            default -> insn.destination().orElseThrow().format()
                    + " = " + insn.operands().get(0).format()
                    + " " + symbolFor(op) + " "
                    + insn.operands().get(1).format()
                    + " : " + insn.resultType().orElseThrow().typeName();
        };
    }

    public static String symbolFor(TacOpcode opcode) {
        return switch (opcode) {
            case ADD -> "+";
            case SUB, NEG -> "-";
            case MUL -> "*";
            case DIV -> "/";
            case MOD -> "%";
            case BIT_AND -> "&";
            case BIT_OR -> "|";
            case BIT_XOR -> "^";
            case SHL -> "<<";
            case SHR -> ">>";
            case USHR -> ">>>";
            case UNARY_PLUS -> "+";
            case BIT_NOT -> "~";
            default -> opcode.name().toLowerCase();
        };
    }
}
