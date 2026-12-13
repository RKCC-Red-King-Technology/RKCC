#include "ast/ast.h"

namespace rkcc::alias {

std::string toString(AstNodeKind kind) {
    switch (kind) {
        case AstNodeKind::Program:
            return "Program";
        case AstNodeKind::FunctionDeclaration:
            return "FunctionDeclaration";
        case AstNodeKind::BlockStatement:
            return "BlockStatement";
        case AstNodeKind::VariableDeclaration:
            return "VariableDeclaration";
        case AstNodeKind::AssignmentStatement:
            return "AssignmentStatement";
        case AstNodeKind::ReturnStatement:
            return "ReturnStatement";
        case AstNodeKind::IdentifierExpression:
            return "IdentifierExpression";
        case AstNodeKind::IntegerLiteralExpression:
            return "IntegerLiteralExpression";
        case AstNodeKind::UnaryExpression:
            return "UnaryExpression";
        case AstNodeKind::BinaryExpression:
            return "BinaryExpression";
    }
    return "UnknownAstNode";
}

std::string toString(const SyntacticType& type) {
    std::string result = (type.baseType == BaseType::Int) ? "int" : "unknown";
    for (std::uint8_t i = 0; i < type.pointerDepth; ++i) {
        result.push_back('*');
    }
    return result;
}

std::string toString(UnaryOperator op) {
    switch (op) {
        case UnaryOperator::Plus:
            return "Plus";
        case UnaryOperator::Minus:
            return "Minus";
        case UnaryOperator::Dereference:
            return "Dereference";
        case UnaryOperator::AddressOf:
            return "AddressOf";
    }
    return "UnknownUnaryOperator";
}

std::string toString(BinaryOperator op) {
    switch (op) {
        case BinaryOperator::Add:
            return "Add";
        case BinaryOperator::Sub:
            return "Sub";
        case BinaryOperator::Mul:
            return "Mul";
        case BinaryOperator::Div:
            return "Div";
        case BinaryOperator::Mod:
            return "Mod";
    }
    return "UnknownBinaryOperator";
}

} // namespace rkcc::alias
