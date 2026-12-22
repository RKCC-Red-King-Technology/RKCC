package compiler.nativecode.codegen;

import compiler.nativecode.tree.BlockStatement;
import compiler.nativecode.tree.IfStatement;
import compiler.nativecode.tree.NativeExpression;
import compiler.nativecode.tree.NativeFunction;
import compiler.nativecode.tree.NativeParameter;
import compiler.nativecode.tree.NativeProgram;
import compiler.nativecode.tree.NativeStatement;
import compiler.nativecode.tree.ReturnStatement;
import compiler.nativecode.tree.VariableDeclaration;
import compiler.nativecode.tree.WhileStatement;

import java.util.List;

/** Coordinates Linux x86-64 assembly generation. */
public final class NativeAssemblyGenerator {
    public String generate(NativeProgram program) {
        if (program == null) {
            throw new IllegalArgumentException("Program is required");
        }
        AssemblyWriter code = start();
        code.line("extern printf");
        code.line("extern exit");
        DataSectionBuilder data = new DataSectionBuilder();
        data.write(code, program.getDivisionMessage());
        code.line("section .text");
        String divisionError = code.newLabel("division_by_zero");
        FunctionTable functions = new FunctionTable(program.getFunctions(), code);
        for (NativeFunction function : program.getFunctions()) {
            generateFunction(function, functions, code, divisionError, data);
        }
        data.writeNames(code);
        code.line("section .text");
        finish(code, divisionError);
        return code.toString();
    }

    private void generateFunction(NativeFunction function, FunctionTable functions,
            AssemblyWriter code, String divisionError, DataSectionBuilder data) {
        List<NativeParameter> parameters = function.getParameters();
        List<NativeStatement> statements = function.getBody().getStatements();
        int slots = parameters.size() + countDeclarations(statements);
        int frameSize = ((slots * 8 + 15) / 16) * 16;
        SystemVCallingConvention convention = new SystemVCallingConvention(code);
        convention.startFunction(functions.label(function.getName()), frameSize);
        LocalVariableTable locals = new LocalVariableTable();
        locals.enterScope();
        for (int i = 0; i < parameters.size(); i++) {
            NativeParameter parameter = parameters.get(i);
            LocalVariableTable.Local local = locals.declare(parameter.getName(), parameter.getType());
            convention.receiveParameter(i, local.getOffset(), local.getType());
            local.markInitialized();
        }
        String epilogue = code.newLabel("return");
        ExpressionGenerator expressions = new ExpressionGenerator(code, locals, divisionError, convention, functions);
        StatementGenerator generator = new StatementGenerator(code, locals, expressions, epilogue,
                convention, function.getReturnType(), data);
        generator.generateBlock(statements);
        locals.leaveScope();
        if (!function.getName().equals("main")) {
            if (!generator.hasReturn()) {
                throw new IllegalArgumentException("Function needs a return: " + function.getName());
            }
            // A non-main function must return on every reachable path.
            if (!returns(statements)) {
                throw new IllegalArgumentException("Missing return path: " + function.getName());
            }
        }
        code.line("    xor eax, eax");
        convention.endFunction(epilogue);
    }

    private boolean returns(List<NativeStatement> statements) {
        for (NativeStatement statement : statements) {
            if (statement instanceof ReturnStatement) return true;
            if (statement instanceof BlockStatement && returns(((BlockStatement) statement).getStatements())) return true;
            if (statement instanceof IfStatement) {
                IfStatement branch = (IfStatement) statement;
                if (branch.getElseBranch() != null && returns(List.of(branch.getThenBranch()))
                        && returns(List.of(branch.getElseBranch()))) return true;
            }
        }
        return false;
    }

    public String generate(NativeExpression expression) {
        if (expression == null) {
            throw new IllegalArgumentException("Expression is required");
        }
        AssemblyWriter code = start();
        code.line("extern exit");
        new DataSectionBuilder().write(code);
        code.line("section .text");
        code.label("main");
        String divisionError = code.newLabel("division_by_zero");
        SystemVCallingConvention convention = new SystemVCallingConvention(code);
        new ExpressionGenerator(code, new LocalVariableTable(), divisionError, convention, null).generate(expression);
        code.line("    ret");
        finish(code, divisionError);
        return code.toString();
    }

    private int countDeclarations(List<NativeStatement> statements) {
        int count = 0;
        for (NativeStatement statement : statements) {
            if (statement instanceof VariableDeclaration) count++;
            else if (statement instanceof BlockStatement) {
                count += countDeclarations(((BlockStatement) statement).getStatements());
            } else if (statement instanceof IfStatement) {
                IfStatement branch = (IfStatement) statement;
                count += countDeclarations(List.of(branch.getThenBranch()));
                if (branch.getElseBranch() != null) count += countDeclarations(List.of(branch.getElseBranch()));
            } else if (statement instanceof WhileStatement) {
                count += countDeclarations(List.of(((WhileStatement) statement).getBody()));
            }
        }
        return count;
    }

    private AssemblyWriter start() {
        AssemblyWriter code = new AssemblyWriter();
        code.line("bits 64");
        code.line("default rel");
        code.line("global main");
        return code;
    }

    private void finish(AssemblyWriter code, String divisionError) {
        code.label(divisionError);
        code.line("    mov eax, 1");
        code.line("    mov edi, 2");
        code.line("    lea rsi, [rel division_error]");
        code.line("    mov edx, division_error_length");
        code.line("    syscall");
        new SystemVCallingConvention(code).exitWithError();
        code.line("section .note.GNU-stack noalloc noexec nowrite progbits");
    }
}
