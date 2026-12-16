#include "semantic/type.h"

namespace rkcc::alias {

SemanticType SemanticType::fromSyntacticType(const SyntacticType& syntactic) noexcept {
    if (syntactic.baseType != BaseType::Int) {
        return makeError();
    }
    if (syntactic.pointerDepth == 0) {
        return makeInt();
    }
    if (syntactic.pointerDepth == 1) {
        return makeIntPointer();
    }
    return makeError();
}

std::string toString(TypeKind kind) {
    switch (kind) {
        case TypeKind::Int:
            return "int";
        case TypeKind::IntPointer:
            return "int*";
        case TypeKind::Error:
            return "<error>";
    }
    return "<error>";
}

std::string toString(const SemanticType& type) {
    return toString(type.kind);
}

std::string toString(ValueCategory category) {
    switch (category) {
        case ValueCategory::LValue:
            return "LValue";
        case ValueCategory::RValue:
            return "RValue";
        case ValueCategory::Error:
            return "Error";
    }
    return "Error";
}

} // namespace rkcc::alias
