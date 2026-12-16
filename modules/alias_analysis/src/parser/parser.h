#pragma once

#include "ast/ast.h"
#include "lexer/token.h"

#include <cstddef>
#include <memory>
#include <string>
#include <vector>

namespace rkcc::alias {

class DiagnosticEngine;

/**
 * @brief Result returned by Parser::parse().
 *
 * When success() is false, program is guaranteed to be nullptr so invalid
 * partial ASTs cannot accidentally enter later semantic or IR phases.
 */
struct ParseResult {
    std::unique_ptr<ProgramNode> program;
    bool ok = false;

    bool success() const noexcept { return ok && program != nullptr; }
};

/**
 * @brief Deterministic LL(1)/LL(2) Recursive Descent Parser for the Tier-1 C/C++ subset.
 *
 * The referenced token vector and DiagnosticEngine must outlive the Parser instance.
 */
class Parser {
public:
    static constexpr std::size_t kMaxNestingDepth = 256;

    Parser(const std::vector<Token>& tokens, DiagnosticEngine& diagnostics) noexcept;

    ParseResult parse();

private:
    class DepthGuard;

    const Token& peek(std::size_t lookahead = 0) const noexcept;
    const Token& previous() const noexcept;
    bool isAtEnd() const noexcept;
    const Token& advance() noexcept;
    bool check(TokenKind kind) const noexcept;
    bool match(TokenKind kind) noexcept;

    bool expect(TokenKind kind, const std::string& code, const std::string& message);
    void reportSyntaxError(const std::string& code,
                           const std::string& message,
                           const SourceRange& range);
    void handleInvalidTokenIfNeeded();
    void synchronize();

    std::unique_ptr<FunctionDeclarationNode> parseFunctionDeclaration();
    std::unique_ptr<BlockStatementNode> parseBlockStatement();
    std::unique_ptr<StatementNode> parseStatement();
    std::unique_ptr<VariableDeclarationNode> parseVariableDeclaration();
    std::unique_ptr<AssignmentStatementNode> parseAssignmentStatement();
    std::unique_ptr<ReturnStatementNode> parseReturnStatement();

    std::unique_ptr<ExpressionNode> parseExpression();
    std::unique_ptr<ExpressionNode> parseAdditive();
    std::unique_ptr<ExpressionNode> parseMultiplicative();
    std::unique_ptr<ExpressionNode> parseUnary();
    std::unique_ptr<ExpressionNode> parsePrimary();

    const std::vector<Token>& tokens_;
    DiagnosticEngine& diagnostics_;
    std::size_t index_ = 0;
    std::size_t nestingDepth_ = 0;
    bool initialHadErrors_ = false;
    bool hadSyntaxErrors_ = false;
    bool sawInvalidToken_ = false;
    bool reportedDepthLimit_ = false;
};

} // namespace rkcc::alias
