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
        IdentityHashMap<AstNode, TypeDescriptor> copy = new IdentityHashMap<>();
        copy.putAll(source);
        this.types = Collections.unmodifiableMap(copy);
        IdentityHashMap<AstNode, BigInteger> constantCopy = new IdentityHashMap<>();
        constantCopy.putAll(constantSource);
        this.constants = Collections.unmodifiableMap(constantCopy);
        IdentityHashMap<AstNode, Double> fpCopy = new IdentityHashMap<>();
        fpCopy.putAll(floatingConstantSource);
        this.floatingConstants = Collections.unmodifiableMap(fpCopy);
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

    public Optional<TypeDescriptor> typeOf(AstNode node) {
        return Optional.ofNullable(types.get(node));
    }

    public Map<AstNode, TypeDescriptor> typeMap() { return types; }

    /**
     * Returns a new {@link TypedAst} containing all entries from this instance overlaid with
     * the supplied type and constant annotations (used by optimization passes without mutating
     * the original {@link TypedAst}).
     */
    public TypedAst withOverrides(
            Map<AstNode, TypeDescriptor> extraTypes,
            Map<AstNode, BigInteger> extraConstants,
            Map<AstNode, Double> extraFloatingConstants) {
        IdentityHashMap<AstNode, TypeDescriptor> mergedTypes = new IdentityHashMap<>(this.types);
        if (extraTypes != null) {
            mergedTypes.putAll(extraTypes);
        }
        IdentityHashMap<AstNode, BigInteger> mergedConstants = new IdentityHashMap<>(this.constants);
        if (extraConstants != null) {
            mergedConstants.putAll(extraConstants);
        }
        IdentityHashMap<AstNode, Double> mergedFloating = new IdentityHashMap<>(this.floatingConstants);
        if (extraFloatingConstants != null) {
            mergedFloating.putAll(extraFloatingConstants);
        }
        return new TypedAst(mergedTypes, mergedConstants, mergedFloating);
    }
}
