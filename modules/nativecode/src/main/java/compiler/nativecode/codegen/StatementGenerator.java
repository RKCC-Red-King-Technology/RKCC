package compiler.nativecode.codegen;

import compiler.nativecode.NativeType;
import compiler.nativecode.tree.Assignment;
import compiler.nativecode.tree.BlockStatement;
import compiler.nativecode.tree.BreakStatement;
import compiler.nativecode.tree.ContinueStatement;
import compiler.nativecode.tree.FunctionCallStatement;
import compiler.nativecode.tree.IfStatement;
import compiler.nativecode.tree.NativeExpression;
import compiler.nativecode.tree.NativeStatement;
import compiler.nativecode.tree.PrintStatement;
import compiler.nativecode.tree.ReturnStatement;
import compiler.nativecode.tree.VariableDeclaration;
import compiler.nativecode.tree.WhileStatement;

import java.util.List;

final class StatementGenerator {
    private final AssemblyWriter code;
    private final LocalVariableTable locals;
    private final ExpressionGenerator expressions;
    private final String epilogue;
    private final SystemVCallingConvention convention;
    private final NativeType returnType;
    private final DataSectionBuilder data;
    private boolean hasReturn;
    private LoopLabels loop;

    StatementGenerator(AssemblyWriter code, LocalVariableTable locals,
            ExpressionGenerator expressions, String epilogue, SystemVCallingConvention convention,
            NativeType returnType, DataSectionBuilder data) {
        this.code = code;
        this.locals = locals;
        this.expressions = expressions;
        this.epilogue = epilogue;
        this.convention = convention;
        this.returnType = returnType;
        this.data = data;
    }

    boolean hasReturn() {
        return hasReturn;
    }

    void generateBlock(List<NativeStatement> statements) {
        locals.enterScope();
        for (NativeStatement statement : statements) generate(statement);
        locals.leaveScope();
    }

    private void generate(NativeStatement statement) {
        if (statement instanceof VariableDeclaration) {
            VariableDeclaration declaration = (VariableDeclaration) statement;
            LocalVariableTable.Local local = locals.declare(declaration.getName(), declaration.getType());
            if (declaration.getValue() != null) store(local, declaration.getValue());
        } else if (statement instanceof Assignment) {
            Assignment assignment = (Assignment) statement;
            store(locals.get(assignment.getName()), assignment.getValue());
        } else if (statement instanceof PrintStatement) {
            NativeExpression value = ((PrintStatement) statement).getValue();
            if (value.getType() == NativeType.BOOLEAN) {
                throw new IllegalArgumentException("Printing boolean is not supported");
            }
            expressions.generate(value);
            String name = ((PrintStatement) statement).getName();
            if (name == null) convention.print();
            else convention.printNamed(data.nameLabel(name));
        } else if (statement instanceof ReturnStatement) {
            hasReturn = true;
            NativeExpression value = ((ReturnStatement) statement).getValue();
            if (value == null) {
                throw new IllegalArgumentException("Return needs an integer value");
            }
            convention.checkConversion(value.getType(), returnType);
            expressions.generate(value);
            convention.returnValue(returnType);
            code.line("    jmp " + epilogue);
        } else if (statement instanceof FunctionCallStatement) {
            expressions.generate(((FunctionCallStatement) statement).getCall());
        } else if (statement instanceof BlockStatement) {
            generateBlock(((BlockStatement) statement).getStatements());
        } else if (statement instanceof IfStatement) {
            generateIf((IfStatement) statement);
        } else if (statement instanceof WhileStatement) {
            generateWhile((WhileStatement) statement);
        } else if (statement instanceof BreakStatement) {
            if (loop == null) {
                throw new IllegalArgumentException("Break outside a loop");
            }
            code.line("    jmp " + loop.getEnd());
        } else if (statement instanceof ContinueStatement) {
            if (loop == null) {
                throw new IllegalArgumentException("Continue outside a loop");
            }
            code.line("    jmp " + loop.getCondition());
        } else {
            throw new IllegalArgumentException("Unknown statement type");
        }
    }

    private void generateIf(IfStatement statement) {
        String otherwise = code.newLabel("else");
        String end = code.newLabel("if_end");
        expressions.generate(statement.getCondition());
        code.line("    test eax, eax");
        code.line("    jz " + otherwise);
        List<Boolean> before = locals.initialization();
        generateScoped(statement.getThenBranch());
        List<Boolean> thenState = locals.initialization();
        code.line("    jmp " + end);
        code.label(otherwise);
        locals.restore(before);
        if (statement.getElseBranch() != null) generateScoped(statement.getElseBranch());
        locals.merge(thenState, locals.initialization());
        code.label(end);
    }

    private void generateWhile(WhileStatement statement) {
        LoopLabels current = new LoopLabels(code, loop);
        loop = current;
        List<Boolean> before = locals.initialization();
        code.label(current.getCondition());
        expressions.generate(statement.getCondition());
        code.line("    test eax, eax");
        code.line("    jz " + current.getEnd());
        generateScoped(statement.getBody());
        code.line("    jmp " + current.getCondition());
        code.label(current.getEnd());
        locals.restore(before);
        loop = current.getOuter();
    }

    private void generateScoped(NativeStatement statement) {
        locals.enterScope();
        generate(statement);
        locals.leaveScope();
    }

    private void store(LocalVariableTable.Local local, NativeExpression value) {
        if ((local.getType() == NativeType.BOOLEAN) != (value.getType() == NativeType.BOOLEAN)) {
            throw new IllegalArgumentException("Incompatible assignment: " + local.getName());
        }
        if (local.getType() == NativeType.INT && value.getType() != NativeType.INT) {
            throw new IllegalArgumentException("Cannot assign long to int: " + local.getName());
        }
        expressions.generate(value);
        code.line("    mov [rbp-" + local.getOffset() + "], rax");
        local.markInitialized();
    }
}
