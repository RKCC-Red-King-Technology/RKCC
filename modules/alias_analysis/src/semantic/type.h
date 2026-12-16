#pragma once

#include "ast/ast.h"

#include <string>

namespace rkcc::alias {

enum class TypeKind {
    Int,
    IntPointer,
    Error
};

enum class ValueCategory {
    LValue,
    RValue,
    Error
};

/**
 * @brief Semantic type representation for the Tier-1 subset (int, int*, and Error recovery).
 */
struct SemanticType {
    TypeKind kind = TypeKind::Error;

    static constexpr SemanticType makeInt() noexcept {
        return SemanticType{TypeKind::Int};
    }

    static constexpr SemanticType makeIntPointer() noexcept {
        return SemanticType{TypeKind::IntPointer};
    }

    static constexpr SemanticType makeError() noexcept {
        return SemanticType{TypeKind::Error};
    }

    static SemanticType fromSyntacticType(const SyntacticType& syntactic) noexcept;

    constexpr bool isInt() const noexcept { return kind == TypeKind::Int; }
    constexpr bool isPointer() const noexcept { return kind == TypeKind::IntPointer; }
    constexpr bool isError() const noexcept { return kind == TypeKind::Error; }
    constexpr bool isValid() const noexcept { return kind != TypeKind::Error; }

    /**
     * @brief Returns the pointee type if this is a pointer type; otherwise Error.
     */
    constexpr SemanticType pointeeType() const noexcept {
        return isPointer() ? makeInt() : makeError();
    }

    /**
     * @brief Returns the pointer type obtained by taking the address of this type in Tier 1.
     *        Taking the address of an int* would require int**, which is unsupported in Tier 1.
     */
    constexpr SemanticType addressOfType() const noexcept {
        return isInt() ? makeIntPointer() : makeError();
    }

    /**
     * @brief Checks Tier-1 assignment/initialization compatibility (strict type equality, no implicit int->ptr).
     */
    constexpr bool isAssignableFrom(const SemanticType& rhs) const noexcept {
        return isValid() && rhs.isValid() && kind == rhs.kind;
    }

    constexpr bool operator==(const SemanticType& other) const noexcept {
        return kind == other.kind;
    }

    constexpr bool operator!=(const SemanticType& other) const noexcept {
        return !(*this == other);
    }
};

std::string toString(TypeKind kind);
std::string toString(const SemanticType& type);
std::string toString(ValueCategory category);

} // namespace rkcc::alias
