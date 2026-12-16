#pragma once

#include "ast/ast.h"
#include "ir/ir_builder.h"
#include "ir/ir_program.h"
#include "parser/parser.h"
#include "semantic/semantic_result.h"

#include <memory>

namespace rkcc::alias {

class DiagnosticEngine;

struct IRGenerationResult {
    std::unique_ptr<IRProgram> program;
    bool ok = false;

    bool success() const noexcept { return ok && program != nullptr; }
};

/**
 * @brief Lowers a semantically validated AST into typed, non-SSA structured IR.
 */
class IRGenerator {
public:
    explicit IRGenerator(DiagnosticEngine& diagnostics) noexcept;

    IRGenerationResult generate(const ParseResult& parseResult,
                                const SemanticResult& semanticResult);

    IRGenerationResult generate(const ProgramNode& program,
                                const SemanticResult& semanticResult);

private:
    bool lowerFunction(const FunctionDeclarationNode& fn,
                       const SemanticResult& sem,
                       IRBuilder& builder);
    bool lowerBlock(const BlockStatementNode& block,
                    const SemanticResult& sem,
                    IRBuilder& builder,
                    bool isFunctionRootBlock);
    bool lowerStatement(const StatementNode& stmt,
                        const SemanticResult& sem,
                        IRBuilder& builder);
    bool lowerVariableDeclaration(const VariableDeclarationNode& decl,
                                  const SemanticResult& sem,
                                  IRBuilder& builder);
    bool lowerAssignment(const AssignmentStatementNode& assign,
                         const SemanticResult& sem,
                         IRBuilder& builder);
    bool lowerReturn(const ReturnStatementNode& ret,
                     const SemanticResult& sem,
                     IRBuilder& builder);

    bool lowerExpressionInto(const ExpressionNode& expr,
                             const IROperand& destination,
                             const SourceRange& statementRange,
                             const SemanticResult& sem,
                             IRBuilder& builder);
    IROperand lowerRValue(const ExpressionNode& expr,
                          const SemanticResult& sem,
                          IRBuilder& builder,
                          bool& ok);
    IROperand lowerUnaryRValue(const UnaryExpressionNode& un,
                               const SemanticResult& sem,
                               IRBuilder& builder,
                               bool& ok);
    IROperand lowerBinaryRValue(const BinaryExpressionNode& bin,
                                const SemanticResult& sem,
                                IRBuilder& builder,
                                bool& ok);

    void reportIrError(const std::string& code,
                       const std::string& message,
                       const SourceRange& range);

    DiagnosticEngine& diagnostics_;
    ScopeId nextScopeId_ = 1;
};

} // namespace rkcc::alias
