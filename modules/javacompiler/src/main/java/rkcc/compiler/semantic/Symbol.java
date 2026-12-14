package rkcc.compiler.semantic;

import java.math.BigInteger;
import java.util.Objects;
import java.util.Optional;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.types.BooleanType;
import rkcc.compiler.types.NumericType;
import rkcc.compiler.types.TypeDescriptor;

/** Immutable binding for a declared variable. */
public record Symbol(
        String name,
        TypeDescriptor type,
        int scopeDepth,
        SourceLocation declarationLocation,
        boolean isFinal,
        Optional<BigInteger> constantValue) {

    public Symbol {
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        Objects.requireNonNull(type, "type");
        if (scopeDepth < 0) throw new IllegalArgumentException("scopeDepth must be >= 0");
        constantValue = Objects.requireNonNull(constantValue, "constantValue");
        if (!isFinal && constantValue.isPresent()) {
            throw new IllegalArgumentException("Only final variables may carry a compile-time constant value");
        }
    }

    public Symbol(String name, NumericType type, int scopeDepth,
                  SourceLocation location, boolean isFinal) {
        this(name, type, scopeDepth, location, isFinal, Optional.empty());
    }

    public Symbol(String name, TypeDescriptor type, int scopeDepth,
                  SourceLocation location, boolean isFinal) {
        this(name, type, scopeDepth, location, isFinal, Optional.empty());
    }

    public boolean isBoolean() {
        return type == BooleanType.BOOLEAN;
    }
}
