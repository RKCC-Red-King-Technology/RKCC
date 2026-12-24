#pragma once

#include "ast/ast.h"
#include "parser/parser.h"
#include "semantic/semantic_result.h"

namespace rkcc::alias {

class DiagnosticEngine;

/**
 * @brief Performs deterministic semantic validation, symbol resolution, and
 *        Tier-1 type checking over a parsed AST.
 */
class SemanticAnalyzer {
public:
    explicit SemanticAnalyzer(DiagnosticEngine& diagnostics) noexcept;

    SemanticResult analyze(const ParseResult& parseResult);
    SemanticResult analyze(const ProgramNode& program);

private:
    void analyzeFunction(const FunctionDeclarationNode& function, SemanticResult& result);
    void analyzeBlockStatements(const BlockStatementNode& block, SemanticResult& result);
    void analyzeStatement(const StatementNode& stmt, SemanticResult& result);
    void analyzeVariableDeclaration(const VariableDeclarationNode& decl, SemanticResult& result);
    void analyzeAssignment(const AssignmentStatementNode& assign, SemanticResult& result);
    void analyzeReturn(const ReturnStatementNode& ret,
                       const SemanticType& expectedReturnType,
                       SemanticResult& result);

    ExpressionMetadata analyzeExpression(const ExpressionNode& expr, SemanticResult& result);
    ExpressionMetadata analyzeIdentifier(const IdentifierExpressionNode& id, SemanticResult& result);
    ExpressionMetadata analyzeIntegerLiteral(const IntegerLiteralExpressionNode& lit,
                                             SemanticResult& result,
                                             bool allowIntMinMagnitude);
    ExpressionMetadata analyzeUnaryExpression(const UnaryExpressionNode& un, SemanticResult& result);
    ExpressionMetadata analyzeBinaryExpression(const BinaryExpressionNode& bin, SemanticResult& result);
    ExpressionMetadata combineBinaryMetadata(const BinaryExpressionNode& bin,
                                             const ExpressionMetadata& lhs,
                                             const ExpressionMetadata& rhs,
                                             SemanticResult& result);

    void reportSemanticError(const std::string& code,
                             const std::string& message,
                             const SourceRange& range);

    DiagnosticEngine& diagnostics_;
    SemanticType currentReturnType_ = SemanticType::makeInt();
    bool hadSemanticErrors_ = false;
};

} // namespace rkcc::alias
