package compiler.nativecode.tree;

import compiler.nativecode.*;
import compiler.nativecode.tree.*;

import compiler.nativecode.tree.Assignment;
import compiler.nativecode.tree.BinaryExpression;
import compiler.nativecode.tree.BlockStatement;
import compiler.nativecode.tree.BooleanValue;
import compiler.nativecode.tree.BreakStatement;
import compiler.nativecode.tree.ComparisonExpression;
import compiler.nativecode.tree.ContinueStatement;
import compiler.nativecode.tree.IfStatement;
import compiler.nativecode.tree.IntegerValue;
import compiler.nativecode.tree.LogicalExpression;
import compiler.nativecode.tree.NativeExpression;
import compiler.nativecode.tree.NativeStatement;
import compiler.nativecode.tree.NotExpression;
import compiler.nativecode.tree.PrintStatement;
import compiler.nativecode.tree.VariableDeclaration;
import compiler.nativecode.tree.VariableReference;
import compiler.nativecode.tree.WhileStatement;

import java.util.List;

public final class ControlFlowTests {
    private final NativeTestRunner runner;

    public ControlFlowTests(NativeTestRunner runner) {
        this.runner = runner;
    }

    public void run() throws Exception {
        sum();
        factorial();
        fibonacci();
        nested();
        prime();
        gcd();
        branches();
        shortCircuit();
        loopControl();
        comparisons();
        booleanLocals();
    }

    private void sum() throws Exception {
        runner.compare("sum 1..N", List.of(
                declare("i", n(1)), declare("sum", n(0)),
                loop(c("<=", v("i"), n(10)), block(
                        set("sum", b("+", v("sum"), v("i"))), inc("i"))),
                print(v("sum"))), """
                int i = 1, sum = 0;
                while (i <= 10) { sum = sum + i; i = i + 1; }
                System.out.println(sum);
                """);
    }

    private void factorial() throws Exception {
        NativeExpression result = new VariableReference("result", NativeType.LONG);
        runner.compare("long factorial", List.of(
                new VariableDeclaration("result", NativeType.LONG, new IntegerValue(1, NativeType.LONG)),
                declare("i", n(1)),
                loop(c("<=", v("i"), n(20)), block(
                        set("result", new BinaryExpression("*", result, v("i"), NativeType.LONG)), inc("i"))),
                print(result)), """
                long result = 1;
                int i = 1;
                while (i <= 20) { result = result * i; i = i + 1; }
                System.out.println(result);
                """);
    }

    private void fibonacci() throws Exception {
        runner.compare("fibonacci", List.of(
                declare("a", n(0)), declare("b", n(1)), declare("i", n(0)),
                loop(c("<", v("i"), n(12)), block(
                        declare("next", b("+", v("a"), v("b"))),
                        set("a", v("b")), set("b", v("next")), inc("i"))),
                print(v("a"))), """
                int a = 0, b = 1, i = 0;
                while (i < 12) { int next = a + b; a = b; b = next; i = i + 1; }
                System.out.println(a);
                """);
    }

    private void nested() throws Exception {
        runner.compare("nested loops", List.of(
                declare("i", n(0)), declare("sum", n(0)),
                loop(c("<", v("i"), n(3)), block(declare("j", n(0)),
                        loop(c("<", v("j"), n(4)), block(
                                set("sum", b("+", v("sum"), n(1))), inc("j"))), inc("i"))),
                print(v("sum"))), """
                int i = 0, sum = 0;
                while (i < 3) {
                    int j = 0;
                    while (j < 4) { sum = sum + 1; j = j + 1; }
                    i = i + 1;
                }
                System.out.println(sum);
                """);
    }

    private void prime() throws Exception {
        runner.compare("prime check", List.of(
                declare("n", n(29)), declare("i", n(2)), declare("prime", n(1)),
                loop(c("<", b("*", v("i"), v("i")), b("+", v("n"), n(1))), block(
                        new IfStatement(c("==", b("%", v("n"), v("i")), n(0)),
                                block(set("prime", n(0)), new BreakStatement())), inc("i"))),
                print(v("prime"))), """
                int n = 29, i = 2, prime = 1;
                while (i * i < n + 1) {
                    if (n % i == 0) { prime = 0; break; }
                    i = i + 1;
                }
                System.out.println(prime);
                """);
    }

    private void gcd() throws Exception {
        runner.compare("gcd", List.of(
                declare("a", n(48)), declare("b", n(18)),
                loop(c("!=", v("b"), n(0)), block(
                        declare("r", b("%", v("a"), v("b"))),
                        set("a", v("b")), set("b", v("r")))), print(v("a"))), """
                int a = 48, b = 18;
                while (b != 0) { int r = a % b; a = b; b = r; }
                System.out.println(a);
                """);
    }

    private void branches() throws Exception {
        runner.compare("if else chain", List.of(
                declare("x", n(-4)), new VariableDeclaration("result", NativeType.INT, null),
                new IfStatement(c(">", v("x"), n(0)), set("result", n(1)),
                        new IfStatement(c("==", v("x"), n(0)), set("result", n(0)), set("result", n(-1)))),
                print(v("result"))), """
                int x = -4, result;
                if (x > 0) result = 1;
                else if (x == 0) result = 0;
                else result = -1;
                System.out.println(result);
                """);
    }

    private void shortCircuit() throws Exception {
        NativeExpression bad = c(">", b("/", n(1), n(0)), n(0));
        NativeExpression yes = new BooleanValue(true);
        NativeExpression no = new BooleanValue(false);
        runner.compare("short circuit and not", List.of(
                new IfStatement(new LogicalExpression("||", yes, bad), print(n(1)), print(n(0))),
                new IfStatement(new NotExpression(new LogicalExpression("&&", no, bad)),
                        print(n(2)), print(n(0)))), """
                int zero = 0;
                if (true || 1 / zero > 0) System.out.println(1); else System.out.println(0);
                if (!(false && 1 / zero > 0)) System.out.println(2); else System.out.println(0);
                """);
    }

    private void loopControl() throws Exception {
        runner.compare("nested break and continue", List.of(
                declare("i", n(0)), declare("sum", n(0)),
                loop(c("<", v("i"), n(5)), block(inc("i"),
                        new IfStatement(c("==", v("i"), n(2)), new ContinueStatement()),
                        declare("j", n(0)),
                        loop(c("<", v("j"), n(4)), block(inc("j"),
                                new IfStatement(c("==", v("j"), n(3)), new BreakStatement()),
                                set("sum", b("+", v("sum"), n(1))))))), print(v("sum"))), """
                int i = 0, sum = 0;
                while (i < 5) {
                    i = i + 1;
                    if (i == 2) continue;
                    int j = 0;
                    while (j < 4) {
                        j = j + 1;
                        if (j == 3) break;
                        sum = sum + 1;
                    }
                }
                System.out.println(sum);
                """);
    }

    private void comparisons() throws Exception {
        String[] operators = {"==", "!=", "<", "<=", ">", ">="};
        List<NativeStatement> statements = new java.util.ArrayList<NativeStatement>();
        StringBuilder source = new StringBuilder();
        for (String operator : operators) {
            statements.add(new IfStatement(c(operator, n(-1), new IntegerValue(4294967295L, NativeType.LONG)),
                    print(n(1)), print(n(0))));
            source.append("if (-1 ").append(operator).append(" 4294967295L) ")
                    .append("System.out.println(1); else System.out.println(0);\n");
        }
        runner.compare("signed mixed-width comparisons", statements, source.toString());
    }

    private void booleanLocals() throws Exception {
        NativeExpression flag = new VariableReference("flag", NativeType.BOOLEAN);
        runner.compare("boolean locals and equality", List.of(
                new VariableDeclaration("flag", NativeType.BOOLEAN, new BooleanValue(false)),
                set("flag", new NotExpression(flag)),
                new IfStatement(c("==", flag, new BooleanValue(true)), print(n(1)), print(n(0)))), """
                boolean flag = false;
                flag = !flag;
                if (flag == true) System.out.println(1); else System.out.println(0);
                """);
    }

    private IntegerValue n(int value) {
        return new IntegerValue(value, NativeType.INT);
    }
    private VariableReference v(String name) {
        return new VariableReference(name, NativeType.INT);
    }
    private BinaryExpression b(String op, NativeExpression a, NativeExpression b) {
        return new BinaryExpression(op, a, b, NativeType.INT);
    }
    private ComparisonExpression c(String op, NativeExpression a, NativeExpression b) {
        return new ComparisonExpression(op, a, b);
    }
    private VariableDeclaration declare(String name, NativeExpression value) {
        return new VariableDeclaration(name, NativeType.INT, value);
    }
    private Assignment set(String name, NativeExpression value) {
        return new Assignment(name, value);
    }
    private Assignment inc(String name) {
        return set(name, b("+", v(name), n(1)));
    }
    private PrintStatement print(NativeExpression value) {
        return new PrintStatement(value);
    }
    private BlockStatement block(NativeStatement... statements) {
        return new BlockStatement(List.of(statements));
    }
    private WhileStatement loop(NativeExpression condition, NativeStatement body) {
        return new WhileStatement(condition, body);
    }
}
