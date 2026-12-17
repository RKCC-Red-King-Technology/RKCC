package rkcc.compiler.semantic;

import java.math.BigInteger;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.Optional;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.diagnostics.SourceSpan;
import rkcc.compiler.types.FloatingPointLiteralParser;
import rkcc.compiler.types.FloatingPointType;
import rkcc.compiler.types.BooleanType;
import rkcc.compiler.types.IntegerType;
import rkcc.compiler.types.NumericConversion;
import rkcc.compiler.types.NumericType;
import rkcc.compiler.types.NumericTypePromotion;
import rkcc.compiler.types.RangeValidator;
import rkcc.compiler.types.TypeConverter;
import rkcc.compiler.types.TypeDescriptor;

/**
 * Semantic analyzer for the Java primitive subset ({@code boolean}, {@code byte},
 * {@code short}, {@code char}, {@code int}, {@code long}, {@code float},
 * and {@code double}).
 */
public final class SemanticAnalyzer {
    private static final BigInteger ZERO = BigInteger.ZERO;
    private final RangeValidator rangeValidator = new RangeValidator();
    private final FloatingPointLiteralParser floatParser = new FloatingPointLiteralParser();
    private final TypeConverter converter = new TypeConverter();
    private final TypeChecker checker = new TypeChecker();

    public SemanticAnalysisResult analyze(AstNode root, SemanticAstAdapter adapter,
                                          DiagnosticCollector diagnostics) {
        if (root == null) throw new IllegalArgumentException("root must not be null");
        if (adapter == null) throw new IllegalArgumentException("adapter must not be null");
        return analyze(adapter.adapt(root), diagnostics);
    }

    public SemanticAnalysisResult analyze(SemanticNode root, DiagnosticCollector diagnostics) {
        if (root == null) throw new IllegalArgumentException("root must not be null");
        if (diagnostics == null) throw new IllegalArgumentException("diagnostics must not be null");
        State state = new State(diagnostics);
        visitStatement(root, state);
        return new SemanticAnalysisResult(
                new TypedAst(state.types, state.constants, state.floatingConstants, state.booleanConstants),
                state.symbols.snapshotVisible(),
                diagnostics.getDiagnostics());
    }

    private void visitStatement(SemanticNode node, State state) {
        switch (node.kind()) {
            case PROGRAM -> node.children().forEach(child -> visitStatement(child, state));
            case BLOCK -> {
                state.symbols.enterScope();
                try {
                    node.children().forEach(child -> visitStatement(child, state));
                } finally {
                    state.symbols.exitScope();
                }
            }
            case VARIABLE_DECLARATION -> declare(node, state);
            case ASSIGNMENT -> assign(node, state);
            case IF_STATEMENT -> visitIfStatement(node, state);
            case WHILE_STATEMENT -> visitWhileStatement(node, state);
            case FOR_STATEMENT -> visitForStatement(node, state);
            case BREAK_STATEMENT -> {
                if (state.loopDepth == 0) {
                    report(state, DiagnosticCode.SEM_CONTROL_FLOW,
                            "break statement is only valid inside a loop", node);
                }
            }
            case CONTINUE_STATEMENT -> {
                if (state.loopDepth == 0) {
                    report(state, DiagnosticCode.SEM_CONTROL_FLOW,
                            "continue statement is only valid inside a loop", node);
                }
            }
            case EXPRESSION_STATEMENT -> evaluate(node.child(0), state);
            default -> evaluate(node, state);
        }
    }

    private void visitWhileStatement(SemanticNode node, State state) {
        Eval condition = evaluate(node.child(0), state);
        checkBooleanCondition(condition, node.child(0), "while", state);
        Set<Symbol> assignedBefore = identitySet(state.assigned);
        IdentityHashMap<Symbol, Double> floatingBefore =
                new IdentityHashMap<>(state.finalFloatingSymbols);
        IdentityHashMap<Symbol, Boolean> booleanBefore =
                new IdentityHashMap<>(state.finalBooleanSymbols);

        state.loopDepth++;
        try {
            visitStatement(node.child(1), state);
        } finally {
            state.loopDepth--;
        }

        state.assigned.clear();
        state.assigned.addAll(assignedBefore);
        state.finalFloatingSymbols.clear();
        state.finalFloatingSymbols.putAll(floatingBefore);
        state.finalBooleanSymbols.clear();
        state.finalBooleanSymbols.putAll(booleanBefore);
    }

    private void visitForStatement(SemanticNode node, State state) {
        state.symbols.enterScope();
        try {
            if (node.child(0).kind() != SemanticNode.Kind.EMPTY) {
                visitStatement(node.child(0), state);
            }
            Set<Symbol> assignedAfterInit = identitySet(state.assigned);
            IdentityHashMap<Symbol, Double> floatingAfterInit =
                    new IdentityHashMap<>(state.finalFloatingSymbols);
            IdentityHashMap<Symbol, Boolean> booleanAfterInit =
                    new IdentityHashMap<>(state.finalBooleanSymbols);

            if (node.child(1).kind() != SemanticNode.Kind.EMPTY) {
                Eval condition = evaluate(node.child(1), state);
                checkBooleanCondition(condition, node.child(1), "for", state);
            }
            state.loopDepth++;
            try {
                visitStatement(node.child(3), state);
            } finally {
                state.loopDepth--;
            }
            if (node.child(2).kind() != SemanticNode.Kind.EMPTY) {
                visitStatement(node.child(2), state);
            }

            state.assigned.clear();
            state.assigned.addAll(assignedAfterInit);
            state.finalFloatingSymbols.clear();
            state.finalFloatingSymbols.putAll(floatingAfterInit);
            state.finalBooleanSymbols.clear();
            state.finalBooleanSymbols.putAll(booleanAfterInit);
        } finally {
            state.symbols.exitScope();
        }
    }

    private void checkBooleanCondition(Eval condition, SemanticNode at, String construct, State state) {
        if (condition.type() != null && condition.type() != BooleanType.BOOLEAN) {
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                    construct + " condition must be boolean, found " + condition.type().typeName(), at);
        }
    }

    private void visitIfStatement(SemanticNode node, State state) {
        Eval condition = evaluate(node.child(0), state);
        checkBooleanCondition(condition, node.child(0), "if", state);

        Set<Symbol> assignedBefore = identitySet(state.assigned);
        IdentityHashMap<Symbol, Double> floatingBefore =
                new IdentityHashMap<>(state.finalFloatingSymbols);
        IdentityHashMap<Symbol, Boolean> booleanBefore =
                new IdentityHashMap<>(state.finalBooleanSymbols);

        visitStatement(node.child(1), state);
        Set<Symbol> assignedThen = identitySet(state.assigned);
        IdentityHashMap<Symbol, Double> floatingThen =
                new IdentityHashMap<>(state.finalFloatingSymbols);
        IdentityHashMap<Symbol, Boolean> booleanThen =
                new IdentityHashMap<>(state.finalBooleanSymbols);

        state.assigned.clear();
        state.assigned.addAll(assignedBefore);
        state.finalFloatingSymbols.clear();
        state.finalFloatingSymbols.putAll(floatingBefore);
        state.finalBooleanSymbols.clear();
        state.finalBooleanSymbols.putAll(booleanBefore);

        if (node.children().size() == 3) {
            visitStatement(node.child(2), state);
        }
        Set<Symbol> assignedElse = identitySet(state.assigned);
        IdentityHashMap<Symbol, Double> floatingElse =
                new IdentityHashMap<>(state.finalFloatingSymbols);
        IdentityHashMap<Symbol, Boolean> booleanElse =
                new IdentityHashMap<>(state.finalBooleanSymbols);

        Boolean knownCondition = condition.type() == BooleanType.BOOLEAN
                ? condition.booleanConstant()
                : null;
        state.assigned.clear();
        if (Boolean.TRUE.equals(knownCondition)) {
            state.assigned.addAll(assignedThen);
        } else if (Boolean.FALSE.equals(knownCondition)) {
            state.assigned.addAll(assignedElse);
        } else {
            assignedThen.retainAll(assignedElse);
            state.assigned.addAll(assignedThen);
        }
        mergeBranchConstants(
                state.finalFloatingSymbols, floatingBefore, floatingThen, floatingElse, knownCondition);
        mergeBranchConstants(
                state.finalBooleanSymbols, booleanBefore, booleanThen, booleanElse, knownCondition);
    }

    private static Set<Symbol> identitySet(Set<Symbol> source) {
        Set<Symbol> copy = Collections.newSetFromMap(new IdentityHashMap<>());
        copy.addAll(source);
        return copy;
    }

    private static <T> void mergeBranchConstants(
            IdentityHashMap<Symbol, T> destination,
            IdentityHashMap<Symbol, T> before,
            IdentityHashMap<Symbol, T> thenBranch,
            IdentityHashMap<Symbol, T> elseBranch,
            Boolean knownCondition) {
        destination.clear();
        if (Boolean.TRUE.equals(knownCondition)) {
            destination.putAll(thenBranch);
        } else if (Boolean.FALSE.equals(knownCondition)) {
            destination.putAll(elseBranch);
        } else {
            destination.putAll(before);
            for (Map.Entry<Symbol, T> entry : thenBranch.entrySet()) {
                if (elseBranch.containsKey(entry.getKey())
                        && java.util.Objects.equals(entry.getValue(), elseBranch.get(entry.getKey()))) {
                    destination.put(entry.getKey(), entry.getValue());
                } else {
                    destination.remove(entry.getKey());
                }
            }
            for (Symbol symbol : before.keySet()) {
                if (!thenBranch.containsKey(symbol) || !elseBranch.containsKey(symbol)
                        || !java.util.Objects.equals(thenBranch.get(symbol), elseBranch.get(symbol))) {
                    destination.remove(symbol);
                }
            }
        }
    }

    private void declare(SemanticNode node, State state) {
        TypeDescriptor declaredType = requireDeclaredType(node.typeName(), node, state);
        if (declaredType == null) return;

        Eval initializer = node.children().isEmpty() ? null : evaluate(node.child(0), state);
        if (initializer != null) {
            checkAssignment(initializer, declaredType, node.child(0), state);
        }

        Optional<BigInteger> finalIntConst =
                node.isFinal() && initializer != null && initializer.constant() != null
                        && declaredType instanceof NumericType numericType && numericType.isIntegral()
                        ? Optional.of(initializer.constant())
                        : Optional.empty();
        Symbol symbol = new Symbol(node.name(), declaredType, state.symbols.scopeDepth(),
                location(node), node.isFinal(), finalIntConst);
        boolean sameScope = state.symbols.resolveInCurrentScope(node.name()).isPresent();
        if (!state.symbols.declareLocal(symbol)) {
            report(state, DiagnosticCode.SEM_DUPLICATE_DECLARATION,
                    "Variable '" + node.name() + "' is already declared in "
                            + (sameScope ? "this scope" : "an enclosing scope"),
                    "Choose a unique variable name or remove this declaration.",
                    node);
        } else if (initializer != null) {
            // A declaration with an initializer is definitely assigned.
            state.assigned.add(symbol);
            if (node.isFinal() && declaredType instanceof FloatingPointType fp && initializer.hasNumericConstant()) {
                double folded = NumericConversion.castFloatingToFloating(initializer.asDouble(), fp);
                state.finalFloatingSymbols.put(symbol, folded);
            } else if (node.isFinal() && declaredType == BooleanType.BOOLEAN
                    && initializer.booleanConstant() != null) {
                state.finalBooleanSymbols.put(symbol, initializer.booleanConstant());
            }
        }
        annotate(node, declaredType, state);
    }

    private void assign(SemanticNode node, State state) {
        Symbol symbol = state.symbols.resolve(node.name()).orElse(null);
        if (symbol == null) {
            report(state, DiagnosticCode.SEM_UNDEFINED_VARIABLE,
                    "Cannot assign to undeclared variable '" + node.name() + "'", node);
            if (!node.children().isEmpty()) evaluate(node.child(0), state);
            return;
        }
        Eval value = evaluate(node.child(0), state);
        // A final variable may be assigned exactly once (blank final); any
        // assignment after it is definitely assigned is an error.
        if (symbol.isFinal() && state.assigned.contains(symbol)) {
            report(state, DiagnosticCode.SEM_FINAL_REASSIGNMENT,
                    "Cannot assign a value to final variable '" + symbol.name() + "'", node);
        } else {
            checkAssignment(value, symbol.type(), node.child(0), state);
            state.assigned.add(symbol);
            if (symbol.isFinal()
                    && symbol.type() instanceof FloatingPointType fp
                    && value.hasNumericConstant()) {
                state.finalFloatingSymbols.put(
                        symbol,
                        NumericConversion.castFloatingToFloating(value.asDouble(), fp));
            } else if (symbol.isFinal() && symbol.isBoolean() && value.booleanConstant() != null) {
                state.finalBooleanSymbols.put(symbol, value.booleanConstant());
            }
        }
        annotate(node, symbol.type(), state);
    }

    private Eval evaluate(SemanticNode node, State state) {
        Eval result = switch (node.kind()) {
            case IDENTIFIER -> identifier(node, state);
            case INTEGER_LITERAL -> integerLiteral(node, state);
            case FLOATING_LITERAL -> floatingLiteral(node, state);
            case CHARACTER_LITERAL -> characterLiteral(node, state);
            case BOOLEAN_LITERAL -> booleanLiteral(node);
            case BINARY_EXPRESSION -> binary(node, state);
            case UNARY_EXPRESSION -> unary(node, state);
            case UPDATE_EXPRESSION -> update(node, state);
            case CAST_EXPRESSION -> cast(node, state);
            default -> {
                report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                        "Node kind '" + node.kind() + "' is not a valid numeric expression", node);
                yield Eval.unknown();
            }
        };
        if (result.type() != null) annotate(node, result, state);
        return result;
    }

    private Eval identifier(SemanticNode node, State state) {
        Symbol symbol = state.symbols.resolve(node.name()).orElse(null);
        if (symbol == null) {
            report(state, DiagnosticCode.SEM_UNDEFINED_VARIABLE,
                    "Variable '" + node.name() + "' is not declared",
                    "Declare '" + node.name() + "' before this use or check the variable name.",
                    node);
            return Eval.unknown();
        }
        if (!state.assigned.contains(symbol)) {
            report(state, DiagnosticCode.SEM_UNINITIALIZED_VARIABLE,
                    "Variable '" + node.name() + "' might not have been initialized", node);
        }
        BigInteger constant = symbol.isFinal() ? symbol.constantValue().orElse(null) : null;
        Double fpConstant = symbol.isFinal() ? state.finalFloatingSymbols.get(symbol) : null;
        Boolean boolConstant = symbol.isFinal() ? state.finalBooleanSymbols.get(symbol) : null;
        return new Eval(symbol.type(), constant, fpConstant, boolConstant);
    }

    private Eval integerLiteral(SemanticNode node, State state) {
        try {
            RangeValidator.ParsedIntegerLiteral parsed =
                    rangeValidator.parseJavaIntegerLiteral(node.literal());
            return Eval.integral(parsed.type(), parsed.value());
        } catch (IllegalArgumentException ex) {
            report(state, DiagnosticCode.TYP_INTEGER_OUT_OF_RANGE, ex.getMessage(), node);
            return Eval.unknown();
        }
    }

    private Eval floatingLiteral(SemanticNode node, State state) {
        try {
            FloatingPointLiteralParser.ParsedFloatingLiteral parsed = floatParser.parse(node.literal());
            double stored = parsed.type() == FloatingPointType.FLOAT ? parsed.floatValue() : parsed.doubleValue();
            return Eval.floating(parsed.type(), stored);
        } catch (IllegalArgumentException ex) {
            report(state, DiagnosticCode.TYP_INTEGER_OUT_OF_RANGE, ex.getMessage(), node);
            return Eval.unknown();
        }
    }

    private Eval characterLiteral(SemanticNode node, State state) {
        try {
            int value = rangeValidator.parseJavaCharacterLiteral(node.literal());
            return Eval.integral(IntegerType.CHAR, BigInteger.valueOf(value));
        } catch (IllegalArgumentException ex) {
            report(state, DiagnosticCode.TYP_INTEGER_OUT_OF_RANGE, ex.getMessage(), node);
            return Eval.unknown();
        }
    }

    private Eval booleanLiteral(SemanticNode node) {
        return Eval.bool(Boolean.parseBoolean(node.literal()));
    }

    private Eval update(SemanticNode node, State state) {
        Symbol symbol = state.symbols.resolve(node.name()).orElse(null);
        if (symbol == null) {
            report(state, DiagnosticCode.SEM_UNDEFINED_VARIABLE,
                    "Variable '" + node.name() + "' is not declared",
                    "Declare '" + node.name() + "' before this use or check the variable name.",
                    node);
            return Eval.unknown();
        }
        if (!state.assigned.contains(symbol)) {
            report(state, DiagnosticCode.SEM_UNINITIALIZED_VARIABLE,
                    "Variable '" + node.name() + "' might not have been initialized", node);
        }
        if (symbol.isFinal()) {
            report(state, DiagnosticCode.SEM_FINAL_REASSIGNMENT,
                    "Cannot assign a value to final variable '" + node.name() + "'", node);
        }
        if (!(symbol.type() instanceof IntegerType)) {
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                    "Increment/decrement operator requires an integral variable, found "
                            + symbol.type().typeName(), node);
            return Eval.unknown();
        }
        state.assigned.add(symbol);
        state.finalFloatingSymbols.remove(symbol);
        state.finalBooleanSymbols.remove(symbol);
        return symbol.type() instanceof FloatingPointType
                ? Eval.floating((FloatingPointType) symbol.type(), null)
                : Eval.integral((IntegerType) symbol.type(), null);
    }

    private Eval unary(SemanticNode node, State state) {
        // Java permits the decimal magnitude of MIN_VALUE only as the direct
        // operand of unary minus (JLS decimal literal special case).
        if ("-".equals(node.operator()) && node.child(0).kind() == SemanticNode.Kind.INTEGER_LITERAL) {
            String raw = node.child(0).literal();
            if (rangeValidator.isMinIntDecimalLiteral(raw)) {
                Eval special = Eval.integral(IntegerType.INT, BigInteger.valueOf(Integer.MIN_VALUE));
                annotate(node.child(0), special.type(), state);
                annotate(node, special, state);
                return special;
            }
            if (rangeValidator.isMinLongDecimalLiteral(raw)) {
                Eval special = Eval.integral(IntegerType.LONG, BigInteger.valueOf(Long.MIN_VALUE));
                annotate(node.child(0), special.type(), state);
                annotate(node, special, state);
                return special;
            }
        }
        Eval operand = evaluate(node.child(0), state);
        if (operand.type() == null) return Eval.unknown();
        if (!(operand.type() instanceof NumericType operandType)) {
            if ("!".equals(node.operator()) && operand.type() == BooleanType.BOOLEAN) {
                return Eval.bool(operand.booleanConstant() == null ? null : !operand.booleanConstant());
            }
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                    "Unary numeric operator '" + node.operator() + "' cannot be applied to "
                            + operand.type().typeName(), node);
            return Eval.unknown();
        }
        NumericType promoted = checker.unaryResultType(operandType);
        if (!checker.supportsUnaryOperator(node.operator(), promoted)) {
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                    "Unary operator '" + node.operator() + "' cannot be applied to " + promoted, node);
            return Eval.unknown();
        }
        if (promoted instanceof FloatingPointType fp) {
            if (!operand.hasNumericConstant()) {
                return Eval.floating(fp, null);
            }
            double val = "+".equals(node.operator())
                    ? operand.asDouble()
                    : (fp == FloatingPointType.FLOAT ? (double) (-operand.asFloat()) : -operand.asDouble());
            return Eval.floating(fp, val);
        }
        IntegerType intPromoted = (IntegerType) promoted;
        BigInteger constant = null;
        if (operand.constant() != null) {
            constant = switch (node.operator()) {
                case "+" -> operand.constant();
                case "-" -> operand.constant().negate();
                case "~" -> operand.constant().not();
                default -> throw new IllegalStateException("Unexpected unary operator " + node.operator());
            };
            constant = wrap(constant, intPromoted);
        }
        return Eval.integral(intPromoted, constant);
    }

    private Eval binary(SemanticNode node, State state) {
        Eval left = evaluate(node.child(0), state);
        Eval right = evaluate(node.child(1), state);
        if (left.type() == null || right.type() == null) return Eval.unknown();
        String op = node.operator();
        if ("&&".equals(op) || "||".equals(op)) {
            if (left.type() != BooleanType.BOOLEAN || right.type() != BooleanType.BOOLEAN) {
                report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                        "Logical operator '" + op + "' requires boolean operands, found "
                                + left.type().typeName() + " and " + right.type().typeName(), node);
                return Eval.unknown();
            }
            Boolean leftConstant = left.booleanConstant();
            Boolean rightConstant = right.booleanConstant();
            if ("&&".equals(op)) {
                if (Boolean.FALSE.equals(leftConstant) || Boolean.FALSE.equals(rightConstant)) {
                    return Eval.bool(false);
                }
                return Eval.bool(Boolean.TRUE.equals(leftConstant) && rightConstant != null
                        ? rightConstant : null);
            }
            if (Boolean.TRUE.equals(leftConstant) || Boolean.TRUE.equals(rightConstant)) {
                return Eval.bool(true);
            }
            return Eval.bool(Boolean.FALSE.equals(leftConstant) && rightConstant != null
                    ? rightConstant : null);
        }
        if (isComparisonOperator(op)) {
            if (left.type() == BooleanType.BOOLEAN || right.type() == BooleanType.BOOLEAN) {
                if ((left.type() != BooleanType.BOOLEAN || right.type() != BooleanType.BOOLEAN)
                        || (!"==".equals(op) && !"!=".equals(op))) {
                    report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                            "Comparison operator '" + op + "' cannot be applied to "
                                    + left.type().typeName() + " and " + right.type().typeName(), node);
                    return Eval.unknown();
                }
                Boolean leftConstant = left.booleanConstant();
                Boolean rightConstant = right.booleanConstant();
                if (leftConstant == null || rightConstant == null) return Eval.bool(null);
                boolean equal = leftConstant.equals(rightConstant);
                return Eval.bool("==".equals(op) == equal);
            }
            if (!(left.type() instanceof NumericType leftType)
                    || !(right.type() instanceof NumericType rightType)) {
                report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                        "Comparison operator '" + op + "' requires numeric operands, found "
                                + left.type().typeName() + " and " + right.type().typeName(), node);
                return Eval.unknown();
            }
            NumericType promoted = checker.binaryResultType(op, leftType, rightType);
            if (!left.hasNumericConstant() || !right.hasNumericConstant()) return Eval.bool(null);
            boolean result;
            if (promoted == FloatingPointType.FLOAT) {
                result = compare(op, left.asFloat(), right.asFloat());
            } else if (promoted == FloatingPointType.DOUBLE) {
                result = compare(op, left.asDouble(), right.asDouble());
            } else {
                result = compare(op, left.constant().compareTo(right.constant()));
            }
            return Eval.bool(result);
        }
        if (!checker.isBinaryOperator(op)) {
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                    "Unsupported binary operator '" + op + "'", node);
            return Eval.unknown();
        }
        if (!(left.type() instanceof NumericType leftType)
                || !(right.type() instanceof NumericType rightType)) {
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                    "Binary numeric operator '" + op + "' cannot be applied to "
                            + left.type().typeName() + " and " + right.type().typeName(), node);
            return Eval.unknown();
        }
        if (!checker.supportsBinaryOperator(op, leftType, rightType)) {
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                    "Bad operand types '" + leftType + "' and '" + rightType
                            + "' for binary operator '" + op + "'", node);
            return Eval.unknown();
        }
        NumericType resultType = checker.binaryResultType(op, leftType, rightType);
        if (resultType instanceof FloatingPointType fp) {
            if (!left.hasNumericConstant() || !right.hasNumericConstant()) {
                return Eval.floating(fp, null);
            }
            double folded = fp == FloatingPointType.FLOAT
                    ? evalFloatBinary(op, left.asFloat(), right.asFloat())
                    : evalDoubleBinary(op, left.asDouble(), right.asDouble());
            return Eval.floating(fp, folded);
        }

        IntegerType intResultType = (IntegerType) resultType;
        // Java: x / 0 and x % 0 compile (javac warns) and throw at run time; an
        // expression dividing by a constant zero is NOT a constant expression.
        if ((op.equals("/") || op.equals("%")) && ZERO.equals(right.constant())) {
            state.diagnostics.reportWarning(DiagnosticCode.SEM_CONSTANT_DIVISION_BY_ZERO,
                    "Division or remainder by zero; this will throw ArithmeticException at run time",
                    location(node));
            return Eval.integral(intResultType, null);
        }
        if (left.constant() == null || right.constant() == null) {
            return Eval.integral(intResultType, null);
        }
        BigInteger value;
        try {
            value = switch (op) {
                case "+" -> left.constant().add(right.constant());
                case "-" -> left.constant().subtract(right.constant());
                case "*" -> left.constant().multiply(right.constant());
                case "/" -> left.constant().divide(right.constant());
                case "%" -> left.constant().remainder(right.constant());
                case "&" -> left.constant().and(right.constant());
                case "|" -> left.constant().or(right.constant());
                case "^" -> left.constant().xor(right.constant());
                case "<<" -> left.constant().shiftLeft(shiftDistance(right.constant(), intResultType));
                case ">>" -> left.constant().shiftRight(shiftDistance(right.constant(), intResultType));
                case ">>>" -> unsignedShiftRight(left.constant(), shiftDistance(right.constant(), intResultType), intResultType);
                default -> throw new IllegalStateException("Unexpected operator " + op);
            };
        } catch (ArithmeticException ex) {
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH, ex.getMessage(), node);
            return Eval.unknown();
        }
        return Eval.integral(intResultType, wrap(value, intResultType));
    }

    private Eval cast(SemanticNode node, State state) {
        NumericType target = requireType(node.typeName(), node, state);
        Eval operand = evaluate(node.child(0), state);
        if (target == null || !(operand.type() instanceof NumericType operandType)) {
            if (target != null && operand.type() != null) {
                report(state, DiagnosticCode.TYP_INVALID_CONVERSION,
                        "Cannot cast " + operand.type().typeName() + " to " + target.typeName(), node);
            }
            return Eval.unknown();
        }
        if (target instanceof FloatingPointType fpTarget) {
            if (!operand.hasNumericConstant()) {
                return Eval.floating(fpTarget, null);
            }
            double val = operandType.isFloatingPoint()
                    ? NumericConversion.castFloatingToFloating(operand.asDouble(), fpTarget)
                    : NumericConversion.castIntegralToFloating(operand.constant(), fpTarget);
            return Eval.floating(fpTarget, val);
        }
        IntegerType intTarget = (IntegerType) target;
        if (!operand.hasNumericConstant()) {
            return Eval.integral(intTarget, null);
        }
        BigInteger value = operandType.isFloatingPoint()
                ? NumericConversion.castFloatingToIntegral(operand.asDouble(), intTarget)
                : converter.explicitCast(operand.constant(), intTarget);
        return Eval.integral(intTarget, value);
    }

    private void checkAssignment(Eval value, TypeDescriptor target, SemanticNode at, State state) {
        if (value.type() == null) return;
        if (target == BooleanType.BOOLEAN) {
            if (value.type() != BooleanType.BOOLEAN) {
                report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                        "Cannot assign " + value.type().typeName() + " to boolean", at);
            }
            return;
        }
        if (!(target instanceof NumericType numericTarget)
                || !(value.type() instanceof NumericType numericSource)) {
            report(state, DiagnosticCode.TYP_TYPE_MISMATCH,
                    "Cannot assign " + value.type().typeName() + " to " + target.typeName(), at);
            return;
        }
        checker.checkAssignment(numericSource, numericTarget, value.constant()).ifPresent(message ->
                report(state, DiagnosticCode.TYP_INVALID_CONVERSION, message, at));
    }

    private TypeDescriptor requireDeclaredType(String name, SemanticNode node, State state) {
        if (BooleanType.BOOLEAN.typeName().equals(name)) {
            return BooleanType.BOOLEAN;
        }
        return requireType(name, node, state);
    }

    private NumericType requireType(String name, SemanticNode node, State state) {
        Optional<NumericType> type = NumericTypePromotion.resolve(name);
        if (type.isEmpty()) {
            report(state, DiagnosticCode.TYP_UNSUPPORTED_TYPE,
                    "Unsupported numeric type '" + name + "'", node);
            return null;
        }
        return type.get();
    }

    private void annotate(SemanticNode node, TypeDescriptor type, State state) {
        if (node.sourceNode() != null) state.types.put(node.sourceNode(), type);
    }

    private void annotate(SemanticNode node, Eval eval, State state) {
        annotate(node, eval.type(), state);
        if (node.sourceNode() != null) {
            if (eval.constant() != null && eval.type() instanceof NumericType numericType
                    && numericType.isIntegral()) {
                state.constants.put(node.sourceNode(), eval.constant());
            } else if (eval.floatingConstant() != null && eval.type() instanceof NumericType numericType
                    && numericType.isFloatingPoint()) {
                state.floatingConstants.put(node.sourceNode(), eval.floatingConstant());
            } else if (eval.booleanConstant() != null && eval.type() == BooleanType.BOOLEAN) {
                state.booleanConstants.put(node.sourceNode(), eval.booleanConstant());
            }
        }
    }

    private static double evalFloatBinary(String op, float l, float r) {
        float res = switch (op) {
            case "+" -> l + r;
            case "-" -> l - r;
            case "*" -> l * r;
            case "/" -> l / r;
            case "%" -> l % r;
            default -> throw new IllegalStateException("Unexpected float operator " + op);
        };
        return res;
    }

    private static double evalDoubleBinary(String op, double l, double r) {
        return switch (op) {
            case "+" -> l + r;
            case "-" -> l - r;
            case "*" -> l * r;
            case "/" -> l / r;
            case "%" -> l % r;
            default -> throw new IllegalStateException("Unexpected double operator " + op);
        };
    }

    private static boolean isComparisonOperator(String op) {
        return "==".equals(op) || "!=".equals(op) || "<".equals(op)
                || "<=".equals(op) || ">".equals(op) || ">=".equals(op);
    }

    private static boolean compare(String op, float left, float right) {
        return switch (op) {
            case "==" -> left == right;
            case "!=" -> left != right;
            case "<" -> left < right;
            case "<=" -> left <= right;
            case ">" -> left > right;
            case ">=" -> left >= right;
            default -> throw new IllegalStateException("Unexpected comparison operator " + op);
        };
    }

    private static boolean compare(String op, double left, double right) {
        return switch (op) {
            case "==" -> left == right;
            case "!=" -> left != right;
            case "<" -> left < right;
            case "<=" -> left <= right;
            case ">" -> left > right;
            case ">=" -> left >= right;
            default -> throw new IllegalStateException("Unexpected comparison operator " + op);
        };
    }

    private static boolean compare(String op, int comparison) {
        return switch (op) {
            case "==" -> comparison == 0;
            case "!=" -> comparison != 0;
            case "<" -> comparison < 0;
            case "<=" -> comparison <= 0;
            case ">" -> comparison > 0;
            case ">=" -> comparison >= 0;
            default -> throw new IllegalStateException("Unexpected comparison operator " + op);
        };
    }

    private void report(State state, DiagnosticCode code, String message, SemanticNode node) {
        state.diagnostics.reportError(code, message == null ? code.defaultDescription() : message, location(node));
    }

    private void report(
            State state,
            DiagnosticCode code,
            String message,
            String details,
            SemanticNode node) {
        SourceLocation location = location(node);
        state.diagnostics.report(Diagnostic.error(
                code,
                message == null ? code.defaultDescription() : message,
                location,
                details,
                location == null ? null : SourceSpan.point(location)));
    }

    private SourceLocation location(SemanticNode node) {
        return node.sourceNode() == null ? null : node.sourceNode().location().orElse(null);
    }

    private BigInteger wrap(BigInteger value, IntegerType type) {
        return converter.explicitCast(value, type);
    }

    private int shiftDistance(BigInteger distance, IntegerType type) {
        return distance.intValue() & (type == IntegerType.LONG ? 0x3f : 0x1f);
    }

    private BigInteger unsignedShiftRight(BigInteger value, int distance, IntegerType type) {
        BigInteger unsigned = value.mod(BigInteger.ONE.shiftLeft(type.bitWidth()));
        return unsigned.shiftRight(distance);
    }

    private record Eval(
            TypeDescriptor type,
            BigInteger constant,
            Double floatingConstant,
            Boolean booleanConstant) {
        static Eval integral(NumericType type, BigInteger constant) {
            return new Eval(type, constant, null, null);
        }

        static Eval floating(NumericType type, Double constant) {
            return new Eval(type, null, constant, null);
        }

        static Eval bool(Boolean constant) {
            return new Eval(BooleanType.BOOLEAN, null, null, constant);
        }

        static Eval unknown() {
            return new Eval(null, null, null, null);
        }

        boolean hasNumericConstant() {
            return constant != null || floatingConstant != null;
        }

        double asDouble() {
            if (floatingConstant != null) {
                return floatingConstant;
            }
            return constant.doubleValue();
        }

        float asFloat() {
            if (floatingConstant != null) {
                return floatingConstant.floatValue();
            }
            return constant.floatValue();
        }
    }

    private static final class State {
        final SymbolTable symbols = new SymbolTable();
        final IdentityHashMap<AstNode, rkcc.compiler.types.TypeDescriptor> types = new IdentityHashMap<>();
        final IdentityHashMap<AstNode, BigInteger> constants = new IdentityHashMap<>();
        final IdentityHashMap<AstNode, Double> floatingConstants = new IdentityHashMap<>();
        final IdentityHashMap<AstNode, Boolean> booleanConstants = new IdentityHashMap<>();
        final IdentityHashMap<Symbol, Double> finalFloatingSymbols = new IdentityHashMap<>();
        final IdentityHashMap<Symbol, Boolean> finalBooleanSymbols = new IdentityHashMap<>();
        /** Variables that are definitely assigned (identity of the Symbol instance). */
        final Set<Symbol> assigned = Collections.newSetFromMap(new IdentityHashMap<>());
        int loopDepth;
        final DiagnosticCollector diagnostics;
        State(DiagnosticCollector diagnostics) { this.diagnostics = diagnostics; }
    }
}
