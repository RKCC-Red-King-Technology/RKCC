package compiler.nativecode;

import compiler.nativecode.codegen.AssemblyCallCheck;
import compiler.nativecode.tree.ControlFlowTests;
import compiler.nativecode.tree.MethodTests;

import compiler.nativecode.build.NativeToolchain;
import compiler.nativecode.tree.Assignment;
import compiler.nativecode.tree.BinaryExpression;
import compiler.nativecode.tree.BlockStatement;
import compiler.nativecode.tree.BooleanValue;
import compiler.nativecode.tree.BreakStatement;
import compiler.nativecode.tree.ContinueStatement;
import compiler.nativecode.tree.IfStatement;
import compiler.nativecode.tree.IntegerValue;
import compiler.nativecode.tree.NativeExpression;
import compiler.nativecode.tree.NativeFunction;
import compiler.nativecode.tree.NativeProgram;
import compiler.nativecode.tree.NativeStatement;
import compiler.nativecode.tree.PrintStatement;
import compiler.nativecode.tree.ReturnStatement;
import compiler.nativecode.tree.VariableDeclaration;
import compiler.nativecode.tree.VariableReference;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class NativeTestRunner {
    private final JavaReferenceRunner java = new JavaReferenceRunner();
    private final NativeTestSupport nativeTest = new NativeTestSupport();
    private final NativeCompiler compiler = new NativeCompiler();
    private final boolean toolsAvailable = nativeTest.isAvailable();
    private int passed;
    private int failed;
    private int skipped;
    private final List<String> skippedTests = new ArrayList<String>();

    public static void main(String[] args) throws Exception {
        NativeTestRunner runner = new NativeTestRunner();
        boolean requireNative = args.length > 0 && args[0].equals("--require-native");
        try {
            runner.run();
        } catch (Exception ex) {
            runner.fail("test runner", ex.toString());
            ex.printStackTrace(System.err);
        }
        runner.printSkipped();
        System.out.println("Passed: " + runner.passed + ", failed: " + runner.failed
                + ", skipped: " + runner.skipped);
        if (runner.failed != 0 || (requireNative && runner.skipped != 0)) System.exit(1);
    }

    private void run() throws Exception {
        if (!toolsAvailable) {
            System.out.println("Native comparisons require Linux x86-64 or WSL with nasm, ld and gcc.");
        }
        arithmetic();
        inferredArithmetic();
        variables();
        divisionByZero();
        returnValue();
        duplicateVariable();
        new ControlFlowTests(this).run();
        invalidControlFlow();
        new MethodTests(this).run();
        toolchainHelp();
    }

    private void inferredArithmetic() throws Exception {
        BinaryExpression sum = new BinaryExpression("+", number(Integer.MAX_VALUE, NativeType.INT),
                number(1, NativeType.INT));
        BinaryExpression wide = new BinaryExpression("+", number(Integer.MAX_VALUE, NativeType.INT),
                number(1, NativeType.LONG));
        if (sum.getType() == NativeType.INT && wide.getType() == NativeType.LONG) {
            pass("inferred integer promotion");
        } else {
            fail("inferred integer promotion", "Unexpected expression type");
        }
        compare("inferred arithmetic overflow", List.of(new PrintStatement(sum), new PrintStatement(wide)),
                "int a = 2147483647; System.out.println(a + 1); System.out.println(a + 1L);");
    }

    private void toolchainHelp() {
        String linux = NativeToolchain.installationHelp("Linux");
        String windows = NativeToolchain.installationHelp("Windows 11");
        if (linux.contains("sudo apt install nasm binutils gcc")
                && windows.contains("wsl --install -d Ubuntu")
                && windows.contains("sudo apt install nasm binutils gcc")) {
            pass("toolchain installation guidance");
        } else {
            fail("toolchain installation guidance", "Missing install command");
        }
    }

    public void compareMethods(String name, List<NativeFunction> functions, String methods, String main) throws Exception {
        ReferenceResult reference = java.runMethods(methods, main);
        String assembly = compiler.generateAssembly(NativeProgram.withFunctions(functions));
        new AssemblyCallCheck().check(assembly);
        if (!toolsAvailable) {
            skip(name, "native toolchain unavailable; Java reference ran");
            return;
        }
        NativeBuildResult result = nativeTest.run(assembly);
        if (normalize(reference.getOutput()).equals(normalize(result.getProgramOutput()))
                && referenceError(reference.getError()).equals(normalize(result.getProgramError()))
                && (reference.getExitCode() & 255) == (result.getProgramExitCode() & 255)) {
            pass(name);
        } else {
            fail(name, "stdout: " + result.getProgramOutput() + "\\nstderr: " + result.getProgramError()
                    + "\\nexit: " + result.getProgramExitCode() + "\\nJava stdout: " + reference.getOutput()
                    + "\\nJava stderr: " + reference.getError() + "\\nJava exit: " + reference.getExitCode());
        }
    }

    public void pass(String name) {
        passed++;
        System.out.println("PASS " + name);
    }

    public void fail(String name, String detail) {
        failed++;
        System.out.println("FAIL " + name + ": " + detail);
    }

    private void invalidControlFlow() {
        checkRejected("break outside loop", new BreakStatement());
        checkRejected("continue outside loop", new ContinueStatement());
        checkRejected("uninitialized after if", new BlockStatement(List.of(
                new VariableDeclaration("a", NativeType.INT, null),
                new IfStatement(new BooleanValue(true), new Assignment("a", number(1, NativeType.INT))),
                new PrintStatement(new VariableReference("a", NativeType.INT)))));
    }

    private void checkRejected(String name, NativeStatement statement) {
        try {
            compiler.generateAssembly(new NativeProgram(List.of(statement)));
            fail(name, "Expected an error");
        } catch (IllegalArgumentException ex) {
            pass(name);
        }
    }

    private void arithmetic() throws Exception {
        List<NativeStatement> statements = new ArrayList<NativeStatement>();
        StringBuilder source = new StringBuilder();
        int count = 0;
        long[] values = {0, 1, -1, 2, -2, Integer.MIN_VALUE, Integer.MAX_VALUE};
        String[] operators = {"+", "-", "*", "/", "%"};
        for (String operator : operators) {
            for (long left : values) {
                for (long right : values) {
                    if ((operator.equals("/") || operator.equals("%")) && right == 0) continue;
                    addPrint(statements, source, binary(operator, number(left, NativeType.INT),
                            number(right, NativeType.INT), NativeType.INT),
                            "(" + left + ") " + operator + " (" + right + ")");
                    count++;
                }
            }
        }
        long[] longs = {Long.MIN_VALUE, Long.MAX_VALUE, -1, 0, 1};
        for (String operator : operators) {
            for (long left : longs) {
                for (long right : longs) {
                    if ((operator.equals("/") || operator.equals("%")) && right == 0) continue;
                    addPrint(statements, source, binary(operator, number(left, NativeType.LONG),
                            number(right, NativeType.LONG), NativeType.LONG),
                            "(" + left + "L) " + operator + " (" + right + "L)");
                    count++;
                }
            }
        }
        Random random = new Random(47291);
        for (int i = 0; i < 350; i++) {
            NativeType type = i % 2 == 0 ? NativeType.INT : NativeType.LONG;
            long left = type == NativeType.INT ? random.nextInt() : random.nextLong();
            long right = type == NativeType.INT ? random.nextInt() : random.nextLong();
            if (right == 0) right = 1;
            String first = operators[random.nextInt(operators.length)];
            String second = operators[random.nextInt(operators.length)];
            NativeExpression inner = binary(first, number(left, type), number(right, type), type);
            NativeExpression value = binary(second, inner, number(-1, type), type);
            String suffix = type == NativeType.LONG ? "L" : "";
            String expression = "((" + left + suffix + ") " + first + " (" + right + suffix + ")) "
                    + second + " (-1" + suffix + ")";
            addPrint(statements, source, value, expression);
        }
        compare("integer arithmetic (" + count + " cases)", statements, source.toString());
    }

    private void variables() throws Exception {
        NativeExpression a = new VariableReference("a", NativeType.INT);
        NativeExpression b = new VariableReference("b", NativeType.LONG);
        List<NativeStatement> statements = new ArrayList<NativeStatement>();
        statements.add(new VariableDeclaration("a", NativeType.INT, number(Integer.MAX_VALUE, NativeType.INT)));
        statements.add(new Assignment("a", binary("+", a, number(1, NativeType.INT), NativeType.INT)));
        statements.add(new PrintStatement(a));
        statements.add(new VariableDeclaration("b", NativeType.LONG, a));
        statements.add(new Assignment("b", binary("*", b, number(3, NativeType.LONG), NativeType.LONG)));
        statements.add(new PrintStatement(b));
        statements.add(new BlockStatement(List.of(new VariableDeclaration("c", NativeType.INT,
                number(7, NativeType.INT)), new PrintStatement(new VariableReference("c", NativeType.INT)))));
        statements.add(new BlockStatement(List.of(new VariableDeclaration("c", NativeType.INT,
                number(8, NativeType.INT)), new PrintStatement(new VariableReference("c", NativeType.INT)))));
        compare("locals, overflow, widening and blocks", statements,
                "int a = 2147483647; a = a + 1; System.out.println(a);"
                + "long b = a; b = b * 3L; System.out.println(b);"
                + "{ int c = 7; System.out.println(c); } { int c = 8; System.out.println(c); }");
    }

    private void divisionByZero() throws Exception {
        for (String operator : new String[]{"/", "%"}) {
            List<NativeStatement> statements = List.of(
                    new PrintStatement(number(5, NativeType.INT)),
                    new PrintStatement(binary(operator, number(1, NativeType.INT),
                            number(0, NativeType.INT), NativeType.INT)));
            compare("zero " + operator, statements, "System.out.println(5); int zero = 0; "
                    + "System.out.println(1 " + operator + " zero);");
        }
    }

    private void returnValue() throws Exception {
        List<NativeStatement> statements = List.of(new PrintStatement(number(9, NativeType.INT)),
                new ReturnStatement(number(258, NativeType.INT)), new PrintStatement(number(10, NativeType.INT)));
        compare("return exits early", statements, "System.out.println(9); System.exit(258);");
    }

    private void duplicateVariable() throws Exception {
        List<NativeStatement> statements = List.of(new VariableDeclaration("a", NativeType.INT, null),
                new BlockStatement(List.of(new VariableDeclaration("a", NativeType.INT, null))));
        boolean nativeRejected = false;
        boolean javaRejected = false;
        try {
            compiler.generateAssembly(new NativeProgram(statements));
        } catch (IllegalArgumentException ex) {
            nativeRejected = ex.getMessage().contains("Duplicate variable");
        }
        try {
            java.runProgram("int a; { int a; }");
        } catch (IOException ex) {
            javaRejected = ex.getMessage().contains("already defined");
        }
        if (nativeRejected && javaRejected) pass("local redeclaration rejected");
        else fail("local redeclaration rejected", "Native: " + nativeRejected + ", Java: " + javaRejected);
    }

    public void compare(String name, List<NativeStatement> statements, String source) throws Exception {
        ReferenceResult reference = java.runProgram(source);
        String assembly = compiler.generateAssembly(new NativeProgram(statements));
        if (!toolsAvailable) {
            skip(name, "native toolchain unavailable; Java reference ran");
            return;
        }
        NativeBuildResult result = nativeTest.run(assembly);
        if (normalize(reference.getOutput()).equals(normalize(result.getProgramOutput()))
                && referenceError(reference.getError()).equals(normalize(result.getProgramError()))
                && (reference.getExitCode() & 255) == (result.getProgramExitCode() & 255)) {
            pass(name);
        } else {
            fail(name, "stdout: " + result.getProgramOutput() + "\nstderr: " + result.getProgramError()
                    + "\nexit: " + result.getProgramExitCode() + "\nJava stdout: " + reference.getOutput()
                    + "\nJava stderr: " + reference.getError() + "\nJava exit: " + reference.getExitCode());
        }
    }

    private void addPrint(List<NativeStatement> statements, StringBuilder source,
            NativeExpression expression, String text) {
        statements.add(new PrintStatement(expression));
        source.append("System.out.println(").append(text).append(");\n");
    }

    private IntegerValue number(long value, NativeType type) {
        return new IntegerValue(value, type);
    }

    private BinaryExpression binary(String operator, NativeExpression left, NativeExpression right, NativeType type) {
        return new BinaryExpression(operator, left, right, type);
    }

    private String normalize(String text) {
        return text.replace("\r\n", "\n");
    }

    private String referenceError(String text) {
        String error = normalize(text);
        // The native runtime has no JVM stack frames. Compare the real exception header.
        String header = "Exception in thread \"main\" java.lang.ArithmeticException: / by zero\n";
        if (error.startsWith(header)) return header;
        return error;
    }

    private void skip(String name, String reason) {
        skipped++;
        skippedTests.add(name + " (" + reason + ")");
        System.out.println("SKIP " + name + " (" + reason + ")");
    }

    private void printSkipped() {
        System.out.println("Skipped tests:");
        if (skippedTests.isEmpty()) System.out.println("  None");
        for (String test : skippedTests) System.out.println("  " + test);
    }

}
