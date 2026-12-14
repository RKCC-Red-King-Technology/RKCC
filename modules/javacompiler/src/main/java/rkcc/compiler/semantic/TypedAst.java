package rkcc.compiler.semantic;

import java.math.BigInteger;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.types.TypeDescriptor;

/** Resolved type annotations keyed by the identity of their original AST nodes. */
public final class TypedAst {
    private final Map<AstNode, TypeDescriptor> types;
    private final Map<AstNode, BigInteger> constants;
    private final Map<AstNode, Double> floatingConstants;
    private final Map<AstNode, Boolean> booleanConstants;

    TypedAst(Map<AstNode, TypeDescriptor> source) {
        this(source, Map.of(), Map.of());
    }

    TypedAst(Map<AstNode, TypeDescriptor> source, Map<AstNode, BigInteger> constantSource) {
        this(source, constantSource, Map.of());
    }

    TypedAst(
            Map<AstNode, TypeDescriptor> source,
            Map<AstNode, BigInteger> constantSource,
            Map<AstNode, Double> floatingConstantSource) {
        this(source, constantSource, floatingConstantSource, Map.of());
    }

    TypedAst(
            Map<AstNode, TypeDescriptor> source,
            Map<AstNode, BigInteger> constantSource,
            Map<AstNode, Double> floatingConstantSource,
            Map<AstNode, Boolean> booleanConstantSource) {
        IdentityHashMap<AstNode, TypeDescriptor> copy = new IdentityHashMap<>();
        copy.putAll(source);
        this.types = Collections.unmodifiableMap(copy);
        IdentityHashMap<AstNode, BigInteger> constantCopy = new IdentityHashMap<>();
        constantCopy.putAll(constantSource);
        this.constants = Collections.unmodifiableMap(constantCopy);
        IdentityHashMap<AstNode, Double> fpCopy = new IdentityHashMap<>();
        fpCopy.putAll(floatingConstantSource);
        this.floatingConstants = Collections.unmodifiableMap(fpCopy);
        IdentityHashMap<AstNode, Boolean> booleanCopy = new IdentityHashMap<>();
        booleanCopy.putAll(booleanConstantSource);
        this.booleanConstants = Collections.unmodifiableMap(booleanCopy);
    }

    /**
     * Compile-time constant value of an expression after Java wrap-around,
     * e.g. {@code 2147483647 + 1} yields {@code -2147483648}. Empty when the
     * value is only known at run time.
     */
    public Optional<BigInteger> constantOf(AstNode node) {
        return Optional.ofNullable(constants.get(node));
    }

    /**
     * Compile-time IEEE 754 floating-point constant value of a {@code float} or
     * {@code double} constant expression (including {@code NaN}, {@code Infinity},
     * {@code -Infinity}, and {@code -0.0}).
     */
    public Optional<Double> floatingConstantOf(AstNode node) {
        return Optional.ofNullable(floatingConstants.get(node));
    }

    public Optional<Boolean> booleanConstantOf(AstNode node) {
        return Optional.ofNullable(booleanConstants.get(node));
    }

    public Optional<TypeDescriptor> typeOf(AstNode node) {
        return Optional.ofNullable(types.get(node));
    }

    public Map<AstNode, TypeDescriptor> typeMap() { return types; }
}
