#include "semantic/semantic_analyzer.h"

#include "diagnostics/diagnostic_engine.h"

#include <cstdint>
#include <limits>
#include <string>
#include <utility>
#include <vector>

namespace rkcc::alias {
namespace {

struct ParsedLiteralResult {
    bool ok = false;
    bool isIntMinMagnitude = false;
    std::int32_t value = 0;
};

ParsedLiteralResult parseSignedInt32Literal(const std::string& lexeme,
                                            bool allowIntMinMagnitude) noexcept {
    if (lexeme.empty()) {
        return ParsedLiteralResult{};
    }

    constexpr std::uint64_t kMaxPos = 2147483647ULL;
    constexpr std::uint64_t kMaxNegMag = 2147483648ULL;
    const std::uint64_t limit = allowIntMinMagnitude ? kMaxNegMag : kMaxPos;

    std::uint64_t acc = 0;
    for (char ch : lexeme) {
        if (ch < '0' || ch > '9') {
            return ParsedLiteralResult{};
        }
        const std::uint64_t digit = static_cast<std::uint64_t>(ch - '0');
        if (acc > (limit - digit) / 10ULL) {
            return ParsedLiteralResult{};
        }
        acc = acc * 10ULL + digit;
    }

    if (acc == kMaxNegMag) {
        return ParsedLiteralResult{true, true, std::numeric_limits<std::int32_t>::min()};
    }
    return ParsedLiteralResult{true, false, static_cast<std::int32_t>(acc)};
}

const char* binaryOperatorSymbol(BinaryOperator op) noexcept {
    switch (op) {
        case BinaryOperator::Add:
            return "+";
        case BinaryOperator::Sub:
            return "-";
        case BinaryOperator::Mul:
            return "*";
        case BinaryOperator::Div:
            return "/";
        case BinaryOperator::Mod:
            return "%";
    }
    return "?";
}

const char* unaryOperatorSymbol(UnaryOperator op) noexcept {
    switch (op) {
        case UnaryOperator::Plus:
            return "+";
        case UnaryOperator::Minus:
            return "-";
        case UnaryOperator::Dereference:
            return "*";
        case UnaryOperator::AddressOf:
            return "&";
    }
    return "?";
}

} // namespace

SemanticAnalyzer::SemanticAnalyzer(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

void SemanticAnalyzer::reportSemanticError(const std::string& code,
                                           const std::string& message,
                                           const SourceRange& range) {
    hadSemanticErrors_ = true;
    diagnostics_.reportError(code, CompilerPhase::Semantic, message, range);
}

SemanticResult SemanticAnalyzer::analyze(const ParseResult& parseResult) {
    if (!parseResult.success()) {
        SemanticResult failed;
        failed.ok = false;
        return failed;
    }
    return analyze(*parseResult.program);
}

SemanticResult SemanticAnalyzer::analyze(const ProgramNode& program) {
    SemanticResult result;
    hadSemanticErrors_ = false;
    const bool initialHadErrors = diagnostics_.hasErrors();

    if (initialHadErrors) {
        result.ok = false;
        return result;
    }

    for (const auto& fn : program.functions()) {
        if (fn != nullptr) {
            analyzeFunction(*fn, result);
        }
    }

    result.ok = !initialHadErrors && !hadSemanticErrors_ && !diagnostics_.hasErrors();
    return result;
}

void SemanticAnalyzer::analyzeFunction(const FunctionDeclarationNode& function,
                                       SemanticResult& result) {
    const SemanticType returnType = SemanticType::fromSyntacticType(function.returnType());
    if (!returnType.isInt()) {
        reportSemanticError("SEM-003",
                            "unsupported function return type '" +
                                toString(function.returnType()) + "'",
                            function.returnType().range);
        currentReturnType_ = SemanticType::makeInt();
    } else {
        currentReturnType_ = returnType;
    }

    if (function.body() == nullptr) {
        return;
    }

    SymbolTable::ScopeGuard functionScope(result.symbolTable);
    analyzeBlockStatements(*function.body(), result);
}

void SemanticAnalyzer::analyzeBlockStatements(const BlockStatementNode& block,
                                              SemanticResult& result) {
    for (const auto& stmt : block.statements()) {
        if (stmt != nullptr) {
            analyzeStatement(*stmt, result);
        }
    }
}

void SemanticAnalyzer::analyzeStatement(const StatementNode& stmt, SemanticResult& result) {
    switch (stmt.kind()) {
        case AstNodeKind::BlockStatement: {
            SymbolTable::ScopeGuard nestedScope(result.symbolTable);
            analyzeBlockStatements(static_cast<const BlockStatementNode&>(stmt), result);
            break;
        }
        case AstNodeKind::VariableDeclaration:
            analyzeVariableDeclaration(static_cast<const VariableDeclarationNode&>(stmt), result);
            break;
        case AstNodeKind::AssignmentStatement:
            analyzeAssignment(static_cast<const AssignmentStatementNode&>(stmt), result);
            break;
        case AstNodeKind::ReturnStatement:
            analyzeReturn(static_cast<const ReturnStatementNode&>(stmt), currentReturnType_, result);
            break;
        default:
            break;
    }
}

void SemanticAnalyzer::analyzeVariableDeclaration(const VariableDeclarationNode& decl,
                                                  SemanticResult& result) {
    const SemanticType declType = SemanticType::fromSyntacticType(decl.type());
    if (!declType.isValid()) {
        reportSemanticError("SEM-003",
                            "unsupported variable type '" + toString(decl.type()) + "'",
                            decl.type().range);
    }

    const Symbol* existing = result.symbolTable.lookupCurrentScope(decl.name());
    if (existing != nullptr) {
        reportSemanticError("SEM-002",
                            "redeclaration of variable '" + decl.name() + "' in the same scope",
                            decl.range());
        diagnostics_.reportNote("SEM-002",
                                CompilerPhase::Semantic,
                                "previous declaration of '" + decl.name() + "' was here",
                                existing->declarationRange);
    } else if (declType.isValid()) {
        // Insert symbol before analyzing initializer so self-referential `int a = a;` sees `a` in scope.
        const SymbolId id = result.symbolTable.declare(
            decl.name(), declType, decl.range(), decl.hasInitializer());
        if (id != kInvalidSymbolId) {
            result.declarationSymbols[&decl] = id;
        }
    }

    if (!decl.hasInitializer()) {
        return;
    }

    const ExpressionMetadata initMeta = analyzeExpression(*decl.initializer(), result);
    if (!declType.isValid() || initMeta.type.isError()) {
        return;
    }

    if (!declType.isAssignableFrom(initMeta.type)) {
        if (declType.isPointer() && initMeta.type.isInt()) {
            reportSemanticError(
                "SEM-004",
                "cannot initialize variable '" + decl.name() + "' of type '" +
                    toString(declType) + "' with expression of type '" +
                    toString(initMeta.type) +
                    "' (integer-to-pointer conversion and null pointer constants are not supported in Tier 1)",
                decl.initializer()->range());
        } else {
            reportSemanticError(
                "SEM-004",
                "cannot initialize variable '" + decl.name() + "' of type '" +
                    toString(declType) + "' with expression of type '" +
                    toString(initMeta.type) + "'",
                decl.initializer()->range());
        }
    }
}

void SemanticAnalyzer::analyzeAssignment(const AssignmentStatementNode& assign,
                                         SemanticResult& result) {
    if (assign.target() == nullptr || assign.value() == nullptr) {
        return;
    }

    const ExpressionMetadata targetMeta = analyzeExpression(*assign.target(), result);
    const ExpressionMetadata valueMeta = analyzeExpression(*assign.value(), result);

    if (targetMeta.type.isError()) {
        return;
    }

    if (targetMeta.valueCategory != ValueCategory::LValue) {
        reportSemanticError("SEM-010",
                            "expression is not assignable",
                            assign.target()->range());
        return;
    }

    if (valueMeta.type.isError()) {
        return;
    }

    if (!targetMeta.type.isAssignableFrom(valueMeta.type)) {
        reportSemanticError("SEM-005",
                            "cannot assign expression of type '" + toString(valueMeta.type) +
                                "' to target of type '" + toString(targetMeta.type) + "'",
                            assign.range());
    }
}

void SemanticAnalyzer::analyzeReturn(const ReturnStatementNode& ret,
                                     const SemanticType& expectedReturnType,
                                     SemanticResult& result) {
    if (ret.value() == nullptr) {
        return;
    }

    const ExpressionMetadata valueMeta = analyzeExpression(*ret.value(), result);
    if (valueMeta.type.isError() || !expectedReturnType.isValid()) {
        return;
    }

    if (valueMeta.type != expectedReturnType) {
        reportSemanticError("SEM-011",
                            "cannot return expression of type '" + toString(valueMeta.type) +
                                "' from function returning '" + toString(expectedReturnType) + "'",
                            ret.value()->range());
    }
}

ExpressionMetadata SemanticAnalyzer::analyzeExpression(const ExpressionNode& expr,
                                                       SemanticResult& result) {
    switch (expr.kind()) {
        case AstNodeKind::IdentifierExpression:
            return analyzeIdentifier(static_cast<const IdentifierExpressionNode&>(expr), result);
        case AstNodeKind::IntegerLiteralExpression:
            return analyzeIntegerLiteral(
                static_cast<const IntegerLiteralExpressionNode&>(expr), result, false);
        case AstNodeKind::UnaryExpression:
            return analyzeUnaryExpression(static_cast<const UnaryExpressionNode&>(expr), result);
        case AstNodeKind::BinaryExpression:
            return analyzeBinaryExpression(static_cast<const BinaryExpressionNode&>(expr), result);
        default:
            return ExpressionMetadata{};
    }
}

ExpressionMetadata SemanticAnalyzer::analyzeIdentifier(const IdentifierExpressionNode& id,
                                                       SemanticResult& result) {
    const Symbol* symbol = result.symbolTable.lookup(id.name());
    if (symbol == nullptr) {
        reportSemanticError("SEM-001",
                            "use of undeclared identifier '" + id.name() + "'",
                            id.range());
        const ExpressionMetadata errMeta{};
        result.expressionMetadata[&id] = errMeta;
        return errMeta;
    }

    result.identifierSymbols[&id] = symbol->id;
    result.resolutions.push_back(IdentifierResolution{
        id.name(), symbol->id, symbol->type, id.range()
    });
    const ExpressionMetadata meta{symbol->type, ValueCategory::LValue, symbol->id};
    result.expressionMetadata[&id] = meta;
    return meta;
}

ExpressionMetadata SemanticAnalyzer::analyzeIntegerLiteral(
    const IntegerLiteralExpressionNode& lit,
    SemanticResult& result,
    bool allowIntMinMagnitude) {
    const ParsedLiteralResult parsed =
        parseSignedInt32Literal(lit.lexeme(), allowIntMinMagnitude);
    if (!parsed.ok) {
        reportSemanticError("SEM-009",
                            "integer literal '" + lit.lexeme() +
                                "' is out of signed 32-bit range [-2147483648, 2147483647]",
                            lit.range());
        const ExpressionMetadata errMeta{};
        result.expressionMetadata[&lit] = errMeta;
        return errMeta;
    }

    if (!parsed.isIntMinMagnitude) {
        result.literalValues[&lit] = parsed.value;
    }
    const ExpressionMetadata meta{
        SemanticType::makeInt(), ValueCategory::RValue, kInvalidSymbolId};
    result.expressionMetadata[&lit] = meta;
    return meta;
}

ExpressionMetadata SemanticAnalyzer::analyzeUnaryExpression(const UnaryExpressionNode& un,
                                                            SemanticResult& result) {
    if (un.operand() == nullptr) {
        return ExpressionMetadata{};
    }

    // Handle unary '-' directly applied to decimal literal 2147483648 (INT32_MIN boundary).
    if (un.op() == UnaryOperator::Minus &&
        un.operand()->kind() == AstNodeKind::IntegerLiteralExpression) {
        const auto& lit = static_cast<const IntegerLiteralExpressionNode&>(*un.operand());
        const ExpressionMetadata litMeta = analyzeIntegerLiteral(lit, result, true);
        if (litMeta.type.isError()) {
            const ExpressionMetadata errMeta{};
            result.expressionMetadata[&un] = errMeta;
            return errMeta;
        }
        const ExpressionMetadata meta{
            SemanticType::makeInt(), ValueCategory::RValue, kInvalidSymbolId};
        result.expressionMetadata[&un] = meta;
        return meta;
    }

    const ExpressionMetadata operandMeta = analyzeExpression(*un.operand(), result);
    if (operandMeta.type.isError()) {
        const ExpressionMetadata errMeta{};
        result.expressionMetadata[&un] = errMeta;
        return errMeta;
    }

    ExpressionMetadata meta{};
    switch (un.op()) {
        case UnaryOperator::AddressOf: {
            if (un.operand()->kind() != AstNodeKind::IdentifierExpression) {
                if (operandMeta.valueCategory == ValueCategory::LValue) {
                    reportSemanticError(
                        "SEM-012",
                        "address-of requires a direct variable identifier in Tier 1",
                        un.range());
                } else {
                    reportSemanticError(
                        "SEM-007",
                        "cannot take address of non-lvalue expression",
                        un.operand()->range());
                }
                break;
            }
            const SemanticType addrType = operandMeta.type.addressOfType();
            if (!addrType.isValid()) {
                reportSemanticError(
                    "SEM-012",
                    "cannot take address of pointer type '" + toString(operandMeta.type) +
                        "' (multi-level pointers are not supported in Tier 1)",
                    un.range());
                break;
            }
            meta = ExpressionMetadata{addrType, ValueCategory::RValue, kInvalidSymbolId};
            break;
        }
        case UnaryOperator::Dereference: {
            if (!operandMeta.type.isPointer()) {
                reportSemanticError(
                    "SEM-006",
                    "cannot dereference expression of non-pointer type '" +
                        toString(operandMeta.type) + "'",
                    un.operand()->range());
                break;
            }
            meta = ExpressionMetadata{
                operandMeta.type.pointeeType(), ValueCategory::LValue, kInvalidSymbolId};
            break;
        }
        case UnaryOperator::Plus:
        case UnaryOperator::Minus: {
            if (!operandMeta.type.isInt()) {
                reportSemanticError(
                    "SEM-008",
                    std::string("unary operator '") + unaryOperatorSymbol(un.op()) +
                        "' requires operand of type 'int', got '" +
                        toString(operandMeta.type) + "'",
                    un.operand()->range());
                break;
            }
            meta = ExpressionMetadata{
                SemanticType::makeInt(), ValueCategory::RValue, kInvalidSymbolId};
            break;
        }
    }

    result.expressionMetadata[&un] = meta;
    return meta;
}

ExpressionMetadata SemanticAnalyzer::combineBinaryMetadata(const BinaryExpressionNode& bin,
                                                           const ExpressionMetadata& lhs,
                                                           const ExpressionMetadata& rhs,
                                                           SemanticResult& result) {
    if (lhs.type.isError() || rhs.type.isError()) {
        const ExpressionMetadata errMeta{};
        result.expressionMetadata[&bin] = errMeta;
        return errMeta;
    }

    if (!lhs.type.isInt() || !rhs.type.isInt()) {
        if (lhs.type.isPointer() || rhs.type.isPointer()) {
            reportSemanticError(
                "SEM-008",
                std::string("binary operator '") + binaryOperatorSymbol(bin.op()) +
                    "' requires 'int' operands, got '" + toString(lhs.type) +
                    "' and '" + toString(rhs.type) +
                    "' (pointer arithmetic is not supported in Tier 1)",
                bin.range());
        } else {
            reportSemanticError(
                "SEM-008",
                std::string("binary operator '") + binaryOperatorSymbol(bin.op()) +
                    "' requires 'int' operands, got '" + toString(lhs.type) +
                    "' and '" + toString(rhs.type) + "'",
                bin.range());
        }
        const ExpressionMetadata errMeta{};
        result.expressionMetadata[&bin] = errMeta;
        return errMeta;
    }

    const ExpressionMetadata okMeta{
        SemanticType::makeInt(), ValueCategory::RValue, kInvalidSymbolId};
    result.expressionMetadata[&bin] = okMeta;
    return okMeta;
}

ExpressionMetadata SemanticAnalyzer::analyzeBinaryExpression(const BinaryExpressionNode& bin,
                                                             SemanticResult& result) {
    // Walk left-associative binary spines iteratively so deep `a + b + c + ...` chains never overflow the stack.
    std::vector<const BinaryExpressionNode*> spine;
    const ExpressionNode* cursor = &bin;
    while (cursor != nullptr && cursor->kind() == AstNodeKind::BinaryExpression) {
        const auto* node = static_cast<const BinaryExpressionNode*>(cursor);
        spine.push_back(node);
        cursor = node->lhs();
    }

    ExpressionMetadata lhsMeta = (cursor != nullptr)
        ? analyzeExpression(*cursor, result)
        : ExpressionMetadata{};

    for (auto it = spine.rbegin(); it != spine.rend(); ++it) {
        const BinaryExpressionNode* node = *it;
        const ExpressionMetadata rhsMeta = (node->rhs() != nullptr)
            ? analyzeExpression(*node->rhs(), result)
            : ExpressionMetadata{};
        lhsMeta = combineBinaryMetadata(*node, lhsMeta, rhsMeta, result);
    }

    return lhsMeta;
}

} // namespace rkcc::alias
