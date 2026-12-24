package compiler.nativecode.tree;

import compiler.nativecode.*;
import compiler.nativecode.tree.*;

import compiler.nativecode.tree.Assignment;
import compiler.nativecode.tree.BinaryExpression;
import compiler.nativecode.tree.BlockStatement;
import compiler.nativecode.tree.ComparisonExpression;
import compiler.nativecode.tree.FunctionCall;
import compiler.nativecode.tree.FunctionCallStatement;
import compiler.nativecode.tree.IfStatement;
import compiler.nativecode.tree.IntegerValue;
import compiler.nativecode.tree.NativeExpression;
import compiler.nativecode.tree.NativeFunction;
import compiler.nativecode.tree.NativeParameter;
import compiler.nativecode.tree.NativeProgram;
import compiler.nativecode.tree.NativeStatement;
import compiler.nativecode.tree.PrintStatement;
import compiler.nativecode.tree.ReturnStatement;
import compiler.nativecode.tree.VariableDeclaration;
import compiler.nativecode.tree.VariableReference;
import compiler.nativecode.tree.WhileStatement;

import java.util.List;

public final class MethodTests {
    private final NativeTestRunner runner;

    public MethodTests(NativeTestRunner runner) {
        this.runner = runner;
    }

    public void run() throws Exception {
        factorial();
        fibonacci();
        gcd();
        power();
        mutual();
        threeCalls();
        overflow();
        widening();
        sixArguments();
        invalidCalls();
    }

    private void factorial() throws Exception {
        NativeExpression n = v("n");
        NativeFunction fact = function("fact", NativeType.LONG, List.of(p("n")),
                new IfStatement(c("<=", n, i(1)), ret(l(1)),
                        ret(b("*", n, call("fact", NativeType.LONG, b("-", n, i(1))), NativeType.LONG))));
        runner.compareMethods("recursive factorial", List.of(main(print(call("fact", NativeType.LONG, i(20)))), fact),
                "static long fact(int n) { if (n <= 1) return 1L; return n * fact(n - 1); }",
                "System.out.println(fact(20));");
    }

    private void fibonacci() throws Exception {
        NativeExpression n = v("n");
        NativeFunction fib = function("fib", NativeType.INT, List.of(p("n")),
                new IfStatement(c("<", n, i(2)), ret(n),
                        ret(b("+", call("fib", NativeType.INT, b("-", n, i(1))),
                                call("fib", NativeType.INT, b("-", n, i(2))), NativeType.INT))));
        runner.compareMethods("recursive fibonacci and nested calls", List.of(main(print(call("fib", NativeType.INT, i(12)))), fib),
                "static int fib(int n) { if (n < 2) return n; return fib(n - 1) + fib(n - 2); }",
                "System.out.println(fib(12));");
    }

    private void gcd() throws Exception {
        NativeExpression a = v("a");
        NativeExpression b = v("b");
        NativeFunction gcd = function("gcd", NativeType.INT, List.of(p("a"), p("b")),
                new WhileStatement(c("!=", b, i(0)), block(
                        new VariableDeclaration("r", NativeType.INT, b("%", a, b)),
                        new Assignment("a", b), new Assignment("b", v("r")))), ret(a));
        runner.compareMethods("method gcd", List.of(main(print(call("gcd", NativeType.INT, i(48), i(18)))), gcd),
                "static int gcd(int a, int b) { while (b != 0) { int r = a % b; a = b; b = r; } return a; }",
                "System.out.println(gcd(48, 18));");
    }

    private void power() throws Exception {
        NativeExpression n = v("n");
        NativeFunction pow = function("pow", NativeType.LONG, List.of(p("base"), p("n")),
                new IfStatement(c("==", n, i(0)), ret(l(1)),
                        ret(b("*", v("base"), call("pow", NativeType.LONG, v("base"),
                                b("-", n, i(1))), NativeType.LONG))));
        runner.compareMethods("recursive power", List.of(main(print(call("pow", NativeType.LONG, i(3), i(12)))), pow),
                "static long pow(int base, int n) { if (n == 0) return 1L; return base * pow(base, n - 1); }",
                "System.out.println(pow(3, 12));");
    }

    private void mutual() throws Exception {
        NativeFunction even = parity("odd", 1);
        NativeFunction odd = parity("even", 0);
        odd = new NativeFunction("odd", odd.getParameters(), odd.getReturnType(), odd.getBody());
        even = new NativeFunction("even", even.getParameters(), even.getReturnType(), even.getBody());
        runner.compareMethods("mutual recursion", List.of(main(print(call("even", NativeType.INT, i(10))),
                print(call("odd", NativeType.INT, i(10)))), even, odd),
                "static int even(int n) { if (n == 0) return 1; return odd(n - 1); }"
                        + "static int odd(int n) { if (n == 0) return 0; return even(n - 1); }",
                "System.out.println(even(10)); System.out.println(odd(10));");
    }

    private NativeFunction parity(String other, int base) {
        NativeExpression n = v("n");
        return function("parity", NativeType.INT, List.of(p("n")),
                new IfStatement(c("==", n, i(0)), ret(i(base)),
                        ret(call(other, NativeType.INT, b("-", n, i(1))))));
    }

    private void threeCalls() throws Exception {
        NativeFunction one = function("one", NativeType.INT, List.of(), ret(i(1)));
        NativeFunction two = function("two", NativeType.INT, List.of(), ret(i(2)));
        NativeFunction three = function("three", NativeType.INT, List.of(), ret(i(3)));
        NativeFunction sum = function("sum", NativeType.INT, List.of(),
                new FunctionCallStatement(call("one", NativeType.INT)),
                ret(b("+", call("one", NativeType.INT),
                        b("+", call("two", NativeType.INT), call("three", NativeType.INT)))));
        runner.compareMethods("method calls three others", List.of(main(print(call("sum", NativeType.INT))),
                one, two, three, sum), "static int one() { return 1; } static int two() { return 2; }"
                        + "static int three() { return 3; } static int sum() { one(); return one() + (two() + three()); }",
                "System.out.println(sum());");
    }

    private void overflow() throws Exception {
        NativeFunction add = function("add", NativeType.INT, List.of(p("n")), ret(b("+", v("n"), i(1))));
        runner.compareMethods("int overflow in method", List.of(main(print(call("add", NativeType.INT,
                i(Integer.MAX_VALUE)))), add), "static int add(int n) { return n + 1; }",
                "System.out.println(add(2147483647));");
    }

    private void widening() throws Exception {
        NativeFunction widen = function("widen", NativeType.LONG, List.of(new NativeParameter("x", NativeType.LONG)),
                ret(new VariableReference("x", NativeType.LONG)));
        NativeFunction result = function("result", NativeType.LONG, List.of(), ret(i(-7)));
        runner.compareMethods("argument and return widening", List.of(main(
                print(call("widen", NativeType.LONG, i(-123))), print(call("result", NativeType.LONG))), widen, result),
                "static long widen(long x) { return x; } static long result() { return -7; }",
                "System.out.println(widen(-123)); System.out.println(result());");
    }

    private void sixArguments() throws Exception {
        NativeFunction sixth = function("sixth", NativeType.LONG, List.of(p("a"), p("b"), p("c"), p("d"),
                p("e"), new NativeParameter("f", NativeType.LONG)), ret(new VariableReference("f", NativeType.LONG)));
        NativeFunction one = function("one", NativeType.INT, List.of(), ret(i(1)));
        runner.compareMethods("six arguments with nested call", List.of(main(print(call("sixth", NativeType.LONG,
                i(1), i(2), i(3), call("one", NativeType.INT), i(5), i(-6)))), sixth, one),
                "static int one() { return 1; } static long sixth(int a,int b,int c,int d,int e,long f) { return f; }",
                "System.out.println(sixth(1,2,3,one(),5,-6));");
    }

    private void invalidCalls() throws Exception {
        NativeFunction wide = function("wide", NativeType.LONG, List.of(), ret(l(3)));
        boolean rejected = false;
        try {
            NativeFunction entry = main(new VariableDeclaration("x", NativeType.INT, call("wide", NativeType.LONG)));
            new NativeCompiler().generateAssembly(NativeProgram.withFunctions(List.of(entry, wide)));
        } catch (IllegalArgumentException ex) {
            rejected = ex.getMessage().contains("Cannot assign long to int");
        }
        boolean javaRejected = false;
        try {
            new JavaReferenceRunner().runMethods("static long wide() { return 3L; }", "int x = wide();");
        } catch (java.io.IOException ex) {
            javaRejected = ex.getMessage().contains("lossy conversion");
        }
        if (rejected && javaRejected) runner.pass("long to int rejected");
        else runner.fail("long to int rejected", "Expected native and Java rejection");
        boolean tooMany = false;
        try {
            call("seven", NativeType.INT, i(1), i(2), i(3), i(4), i(5), i(6), i(7));
        } catch (UnsupportedNativeFeatureException ex) {
            tooMany = true;
        }
        if (tooMany) runner.pass("more than six arguments rejected");
        else runner.fail("more than six arguments rejected", "Expected unsupported feature");
    }

    private NativeFunction main(NativeStatement... body) {
        return function("main", NativeType.INT, List.of(), body);
    }
    private NativeFunction function(String name, NativeType type, List<NativeParameter> parameters,
            NativeStatement... body) {
        return new NativeFunction(name, parameters, type, block(body));
    }
    private NativeParameter p(String name) {
        return new NativeParameter(name, NativeType.INT);
    }
    private IntegerValue i(int value) {
        return new IntegerValue(value, NativeType.INT);
    }
    private IntegerValue l(long value) {
        return new IntegerValue(value, NativeType.LONG);
    }
    private VariableReference v(String name) {
        return new VariableReference(name, NativeType.INT);
    }
    private BinaryExpression b(String op, NativeExpression a, NativeExpression b) {
        return b(op, a, b, NativeType.INT);
    }
    private BinaryExpression b(String op, NativeExpression a, NativeExpression b, NativeType type) {
        return new BinaryExpression(op, a, b, type);
    }
    private ComparisonExpression c(String op, NativeExpression a, NativeExpression b) {
        return new ComparisonExpression(op, a, b);
    }
    private FunctionCall call(String name, NativeType type, NativeExpression... arguments) {
        return new FunctionCall(name, List.of(arguments), type);
    }
    private ReturnStatement ret(NativeExpression value) {
        return new ReturnStatement(value);
    }
    private PrintStatement print(NativeExpression value) {
        return new PrintStatement(value);
    }
    private BlockStatement block(NativeStatement... statements) {
        return new BlockStatement(List.of(statements));
    }
}
