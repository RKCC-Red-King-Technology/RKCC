#include "parser/parser.h"

#include "diagnostics/diagnostic_engine.h"

#include <utility>

namespace rkcc::alias {
namespace {

const Token& fallbackEofToken() noexcept {
    static const Token kEof{TokenKind::EndOfFile, "", SourceRange{}};
    return kEof;
}

bool isTier2ReservedKeyword(TokenKind kind) noexcept {
    return kind == TokenKind::KeywordVoid || kind == TokenKind::KeywordIf ||
           kind == TokenKind::KeywordElse || kind == TokenKind::KeywordWhile ||
           kind == TokenKind::KeywordFor;
}

std::string tokenDisplay(const Token& token) {
    if (token.is(TokenKind::EndOfFile)) {
        return "end of file";
    }
    if (token.lexeme.empty()) {
        return toString(token.kind);
    }
    return "'" + token.lexeme + "'";
}

} // namespace

class Parser::DepthGuard {
public:
    explicit DepthGuard(Parser& parser, const SourceRange& range)
        : parser_(parser) {
        ++parser_.nestingDepth_;
        if (parser_.nestingDepth_ > Parser::kMaxNestingDepth) {
            exceeded_ = true;
            if (!parser_.reportedDepthLimit_) {
                parser_.reportedDepthLimit_ = true;
                parser_.reportSyntaxError(
                    "PAR-010",
                    "maximum parser nesting depth (256) exceeded",
                    range);
            }
        }
    }

    ~DepthGuard() {
        if (parser_.nestingDepth_ > 0) {
            --parser_.nestingDepth_;
        }
    }

    bool exceeded() const noexcept { return exceeded_; }

private:
    Parser& parser_;
    bool exceeded_ = false;
};

Parser::Parser(const std::vector<Token>& tokens, DiagnosticEngine& diagnostics) noexcept
    : tokens_(tokens), diagnostics_(diagnostics) {}

const Token& Parser::peek(std::size_t lookahead) const noexcept {
    if (tokens_.empty()) {
        return fallbackEofToken();
    }
    const std::size_t pos = index_ + lookahead;
    if (pos >= tokens_.size()) {
        return tokens_.back();
    }
    return tokens_[pos];
}

const Token& Parser::previous() const noexcept {
    if (tokens_.empty() || index_ == 0) {
        return fallbackEofToken();
    }
    const std::size_t prevIndex = (index_ - 1 < tokens_.size()) ? (index_ - 1) : (tokens_.size() - 1);
    return tokens_[prevIndex];
}

bool Parser::isAtEnd() const noexcept {
    return index_ >= tokens_.size() || peek().is(TokenKind::EndOfFile);
}

const Token& Parser::advance() noexcept {
    if (!isAtEnd()) {
        ++index_;
    }
    return previous();
}

bool Parser::check(TokenKind kind) const noexcept {
    if (isAtEnd()) {
        return kind == TokenKind::EndOfFile;
    }
    return peek().is(kind);
}

bool Parser::match(TokenKind kind) noexcept {
    if (!check(kind)) {
        return false;
    }
    advance();
    return true;
}

void Parser::reportSyntaxError(const std::string& code,
                               const std::string& message,
                               const SourceRange& range) {
    hadSyntaxErrors_ = true;
    diagnostics_.reportError(code, CompilerPhase::Parser, message, range);
}

void Parser::handleInvalidTokenIfNeeded() {
    if (!peek().is(TokenKind::Invalid)) {
        return;
    }
    sawInvalidToken_ = true;
    // Avoid duplicating diagnostics when the Lexer already recorded the lexical error.
    if (!initialHadErrors_) {
        reportSyntaxError("PAR-001",
                          "unexpected invalid token " + tokenDisplay(peek()),
                          peek().range);
    }
}

bool Parser::expect(TokenKind kind, const std::string& code, const std::string& message) {
    if (check(kind)) {
        advance();
        return true;
    }
    if (peek().is(TokenKind::Invalid)) {
        handleInvalidTokenIfNeeded();
        return false;
    }
    reportSyntaxError(code, message + " (found " + tokenDisplay(peek()) + ")", peek().range);
    return false;
}

void Parser::synchronize() {
    while (!isAtEnd()) {
        if (peek().is(TokenKind::Invalid)) {
            handleInvalidTokenIfNeeded();
            advance();
            continue;
        }
        if (peek().is(TokenKind::Semicolon)) {
            advance();
            return;
        }
        if (peek().is(TokenKind::RightBrace)) {
            // Leave '}' unconsumed so the enclosing block can match it cleanly.
            return;
        }
        if (peek().is(TokenKind::KeywordInt) || peek().is(TokenKind::KeywordReturn) ||
            isTier2ReservedKeyword(peek().kind)) {
            return;
        }
        advance();
    }
}

ParseResult Parser::parse() {
    index_ = 0;
    nestingDepth_ = 0;
    initialHadErrors_ = diagnostics_.hasErrors();
    hadSyntaxErrors_ = false;
    sawInvalidToken_ = false;
    reportedDepthLimit_ = false;

    if (tokens_.empty()) {
        reportSyntaxError("PAR-001", "cannot parse empty token stream", SourceRange{});
        return ParseResult{nullptr, false};
    }

    if (!tokens_.back().is(TokenKind::EndOfFile)) {
        reportSyntaxError("PAR-001",
                          "malformed token stream missing trailing EndOfFile token",
                          tokens_.back().range);
        return ParseResult{nullptr, false};
    }

    if (isAtEnd()) {
        reportSyntaxError("PAR-001",
                          "expected 'int main()' function definition before end of file",
                          peek().range);
        return ParseResult{nullptr, false};
    }

    std::vector<std::unique_ptr<FunctionDeclarationNode>> functions;
    const SourceLocation programStart = peek().range.begin;
    auto fn = parseFunctionDeclaration();
    if (fn != nullptr) {
        functions.push_back(std::move(fn));
    }

    if (!isAtEnd()) {
        if (peek().is(TokenKind::Invalid)) {
            handleInvalidTokenIfNeeded();
        } else {
            reportSyntaxError("PAR-009",
                              "unexpected trailing token " + tokenDisplay(peek()) +
                                  " after function definition",
                              peek().range);
        }
    }

    const bool ok = !initialHadErrors_ && !hadSyntaxErrors_ && !sawInvalidToken_ &&
                    !diagnostics_.hasErrors() && !functions.empty();
    if (!ok) {
        return ParseResult{nullptr, false};
    }

    const SourceLocation programEnd = functions.back()->range().end;
    auto program = std::make_unique<ProgramNode>(
        std::move(functions),
        SourceRange{programStart, programEnd});
    return ParseResult{std::move(program), true};
}

std::unique_ptr<FunctionDeclarationNode> Parser::parseFunctionDeclaration() {
    const SourceLocation startLoc = peek().range.begin;

    if (check(TokenKind::KeywordVoid)) {
        reportSyntaxError("PAR-008",
                          "void return type is not supported in Tier 1; expected 'int'",
                          peek().range);
        return nullptr;
    }
    if (!expect(TokenKind::KeywordInt, "PAR-001", "expected 'int' return type")) {
        return nullptr;
    }

    const SyntacticType returnType{BaseType::Int, 0, previous().range};

    if (!expect(TokenKind::Identifier, "PAR-002", "expected function name 'main'")) {
        return nullptr;
    }
    const std::string funcName = previous().lexeme;
    if (funcName != "main") {
        reportSyntaxError("PAR-008",
                          "only 'int main()' is supported in Tier 1 (found '" + funcName + "')",
                          previous().range);
    }

    if (!expect(TokenKind::LeftParen, "PAR-001", "expected '(' after function name")) {
        return nullptr;
    }

    if (!check(TokenKind::RightParen)) {
        reportSyntaxError("PAR-008",
                          "function parameters are not supported in Tier 1",
                          peek().range);
        while (!isAtEnd() && !check(TokenKind::RightParen) && !check(TokenKind::LeftBrace)) {
            advance();
        }
    }

    if (!expect(TokenKind::RightParen, "PAR-005", "expected ')' after function parameter list")) {
        return nullptr;
    }

    if (!check(TokenKind::LeftBrace)) {
        reportSyntaxError("PAR-001",
                          "expected '{' before function body (found " + tokenDisplay(peek()) + ")",
                          peek().range);
        return nullptr;
    }

    auto body = parseBlockStatement();
    if (body == nullptr) {
        return nullptr;
    }

    const SourceRange fnRange{startLoc, body->range().end};
    return std::make_unique<FunctionDeclarationNode>(
        returnType, funcName, std::move(body), fnRange);
}

std::unique_ptr<BlockStatementNode> Parser::parseBlockStatement() {
    const SourceRange openRange = peek().range;
    DepthGuard guard(*this, openRange);
    if (guard.exceeded()) {
        while (!isAtEnd() && !check(TokenKind::RightBrace)) {
            advance();
        }
        match(TokenKind::RightBrace);
        return nullptr;
    }

    if (!expect(TokenKind::LeftBrace, "PAR-001", "expected '{'")) {
        return nullptr;
    }
    const SourceLocation startLoc = previous().range.begin;

    std::vector<std::unique_ptr<StatementNode>> statements;
    while (!isAtEnd() && !check(TokenKind::RightBrace)) {
        const std::size_t beforeIndex = index_;
        auto stmt = parseStatement();
        if (stmt != nullptr) {
            statements.push_back(std::move(stmt));
        }
        if (index_ == beforeIndex && !isAtEnd()) {
            advance();
        }
    }

    if (!expect(TokenKind::RightBrace, "PAR-006", "expected '}' to close block")) {
        return nullptr;
    }

    const SourceLocation endLoc = previous().range.end;
    return std::make_unique<BlockStatementNode>(
        std::move(statements),
        SourceRange{startLoc, endLoc});
}

std::unique_ptr<StatementNode> Parser::parseStatement() {
    if (check(TokenKind::Invalid)) {
        handleInvalidTokenIfNeeded();
        synchronize();
        return nullptr;
    }
    if (check(TokenKind::KeywordInt)) {
        return parseVariableDeclaration();
    }
    if (check(TokenKind::LeftBrace)) {
        return parseBlockStatement();
    }
    if (check(TokenKind::KeywordReturn)) {
        return parseReturnStatement();
    }
    if (isTier2ReservedKeyword(peek().kind)) {
        reportSyntaxError("PAR-008",
                          "unsupported keyword " + tokenDisplay(peek()) + " in Tier 1",
                          peek().range);
        advance();
        synchronize();
        return nullptr;
    }
    if (check(TokenKind::Identifier) || check(TokenKind::Star)) {
        return parseAssignmentStatement();
    }
    if (check(TokenKind::Semicolon)) {
        reportSyntaxError("PAR-008",
                          "empty statements are not supported in Tier 1",
                          peek().range);
        advance();
        return nullptr;
    }

    reportSyntaxError("PAR-001",
                      "unexpected token " + tokenDisplay(peek()) + " at start of statement",
                      peek().range);
    advance();
    synchronize();
    return nullptr;
}

std::unique_ptr<VariableDeclarationNode> Parser::parseVariableDeclaration() {
    const SourceLocation startLoc = peek().range.begin;
    advance(); // 'int'
    SyntacticType declType{BaseType::Int, 0, previous().range};

    if (match(TokenKind::Star)) {
        declType.pointerDepth = 1;
        declType.range.end = previous().range.end;

        if (check(TokenKind::Star)) {
            reportSyntaxError("PAR-008",
                              "multi-level pointer declarations are not supported in Tier 1",
                              peek().range);
            synchronize();
            return nullptr;
        }
    }

    if (!expect(TokenKind::Identifier, "PAR-002", "expected identifier in variable declaration")) {
        synchronize();
        return nullptr;
    }
    const std::string varName = previous().lexeme;

    std::unique_ptr<ExpressionNode> initializer;
    if (match(TokenKind::Equal)) {
        if (check(TokenKind::Semicolon) || check(TokenKind::RightBrace) || isAtEnd()) {
            reportSyntaxError("PAR-003",
                              "expected initializer expression before " + tokenDisplay(peek()),
                              peek().range);
            synchronize();
            return nullptr;
        }
        initializer = parseExpression();
        if (initializer == nullptr) {
            synchronize();
            return nullptr;
        }
    }

    if (!expect(TokenKind::Semicolon, "PAR-004", "expected ';' after variable declaration")) {
        synchronize();
        return nullptr;
    }

    return std::make_unique<VariableDeclarationNode>(
        declType, varName, std::move(initializer),
        SourceRange{startLoc, previous().range.end});
}

std::unique_ptr<AssignmentStatementNode> Parser::parseAssignmentStatement() {
    const SourceLocation startLoc = peek().range.begin;
    std::unique_ptr<ExpressionNode> target;

    if (match(TokenKind::Star)) {
        const SourceLocation starLoc = previous().range.begin;
        auto operand = parseUnary();
        if (operand == nullptr) {
            synchronize();
            return nullptr;
        }
        const SourceRange targetRange{starLoc, operand->range().end};
        target = std::make_unique<UnaryExpressionNode>(
            UnaryOperator::Dereference, std::move(operand), targetRange);
    } else if (match(TokenKind::Identifier)) {
        target = std::make_unique<IdentifierExpressionNode>(
            previous().lexeme, previous().range);
    } else {
        reportSyntaxError("PAR-007",
                          "invalid assignment target before " + tokenDisplay(peek()),
                          peek().range);
        synchronize();
        return nullptr;
    }

    if (!match(TokenKind::Equal)) {
        if (peek().is(TokenKind::Invalid)) {
            handleInvalidTokenIfNeeded();
        } else {
            reportSyntaxError("PAR-007",
                              "invalid assignment target or expected '=' before " +
                                  tokenDisplay(peek()),
                              peek().range);
        }
        synchronize();
        return nullptr;
    }

    if (check(TokenKind::Semicolon) || check(TokenKind::RightBrace) || isAtEnd()) {
        reportSyntaxError("PAR-003",
                          "expected assignment expression before " + tokenDisplay(peek()),
                          peek().range);
        synchronize();
        return nullptr;
    }

    auto value = parseExpression();
    if (value == nullptr) {
        synchronize();
        return nullptr;
    }

    if (!expect(TokenKind::Semicolon, "PAR-004", "expected ';' after assignment statement")) {
        synchronize();
        return nullptr;
    }

    return std::make_unique<AssignmentStatementNode>(
        std::move(target), std::move(value),
        SourceRange{startLoc, previous().range.end});
}

std::unique_ptr<ReturnStatementNode> Parser::parseReturnStatement() {
    const SourceLocation startLoc = peek().range.begin;
    advance(); // 'return'

    if (check(TokenKind::Semicolon) || check(TokenKind::RightBrace) || isAtEnd()) {
        reportSyntaxError("PAR-003",
                          "expected return expression before " + tokenDisplay(peek()),
                          peek().range);
        synchronize();
        return nullptr;
    }

    auto value = parseExpression();
    if (value == nullptr) {
        synchronize();
        return nullptr;
    }

    if (!expect(TokenKind::Semicolon, "PAR-004", "expected ';' after return statement")) {
        synchronize();
        return nullptr;
    }

    return std::make_unique<ReturnStatementNode>(
        std::move(value), SourceRange{startLoc, previous().range.end});
}

std::unique_ptr<ExpressionNode> Parser::parseExpression() {
    return parseAdditive();
}

std::unique_ptr<ExpressionNode> Parser::parseAdditive() {
    auto lhs = parseMultiplicative();
    if (lhs == nullptr) {
        return nullptr;
    }

    while (check(TokenKind::Plus) || check(TokenKind::Minus)) {
        const TokenKind opTok = advance().kind;
        const BinaryOperator op = (opTok == TokenKind::Plus)
            ? BinaryOperator::Add
            : BinaryOperator::Sub;
        auto rhs = parseMultiplicative();
        if (rhs == nullptr) {
            return nullptr;
        }
        const SourceRange span{lhs->range().begin, rhs->range().end};
        lhs = std::make_unique<BinaryExpressionNode>(
            op, std::move(lhs), std::move(rhs), span);
    }

    return lhs;
}

std::unique_ptr<ExpressionNode> Parser::parseMultiplicative() {
    auto lhs = parseUnary();
    if (lhs == nullptr) {
        return nullptr;
    }

    while (check(TokenKind::Star) || check(TokenKind::Slash) || check(TokenKind::Percent)) {
        const TokenKind opTok = advance().kind;
        BinaryOperator op = BinaryOperator::Mul;
        if (opTok == TokenKind::Slash) {
            op = BinaryOperator::Div;
        } else if (opTok == TokenKind::Percent) {
            op = BinaryOperator::Mod;
        }
        auto rhs = parseUnary();
        if (rhs == nullptr) {
            return nullptr;
        }
        const SourceRange span{lhs->range().begin, rhs->range().end};
        lhs = std::make_unique<BinaryExpressionNode>(
            op, std::move(lhs), std::move(rhs), span);
    }

    return lhs;
}

std::unique_ptr<ExpressionNode> Parser::parseUnary() {
    if (check(TokenKind::Plus) || check(TokenKind::Minus) ||
        check(TokenKind::Star) || check(TokenKind::Ampersand)) {
        const Token opToken = advance();
        DepthGuard guard(*this, opToken.range);
        if (guard.exceeded()) {
            return nullptr;
        }

        UnaryOperator op = UnaryOperator::Plus;
        if (opToken.is(TokenKind::Minus)) {
            op = UnaryOperator::Minus;
        } else if (opToken.is(TokenKind::Star)) {
            op = UnaryOperator::Dereference;
        } else if (opToken.is(TokenKind::Ampersand)) {
            op = UnaryOperator::AddressOf;
        }

        auto operand = parseUnary();
        if (operand == nullptr) {
            return nullptr;
        }
        const SourceRange span{opToken.range.begin, operand->range().end};
        return std::make_unique<UnaryExpressionNode>(op, std::move(operand), span);
    }

    return parsePrimary();
}

std::unique_ptr<ExpressionNode> Parser::parsePrimary() {
    if (match(TokenKind::Identifier)) {
        return std::make_unique<IdentifierExpressionNode>(
            previous().lexeme, previous().range);
    }

    if (match(TokenKind::IntegerLiteral)) {
        return std::make_unique<IntegerLiteralExpressionNode>(
            previous().lexeme, previous().range);
    }

    if (match(TokenKind::LeftParen)) {
        const Token lparen = previous();
        DepthGuard guard(*this, lparen.range);
        if (guard.exceeded()) {
            return nullptr;
        }

        if (check(TokenKind::RightParen)) {
            reportSyntaxError("PAR-003",
                              "empty parenthesized expression '()'",
                              SourceRange{lparen.range.begin, peek().range.end});
            advance();
            return nullptr;
        }

        auto inner = parseExpression();
        if (inner == nullptr) {
            return nullptr;
        }

        if (!expect(TokenKind::RightParen, "PAR-005", "expected ')' after expression")) {
            return nullptr;
        }
        inner->setRange(SourceRange{lparen.range.begin, previous().range.end});
        return inner;
    }

    if (peek().is(TokenKind::Invalid)) {
        handleInvalidTokenIfNeeded();
        return nullptr;
    }

    reportSyntaxError("PAR-003",
                      "expected expression before " + tokenDisplay(peek()),
                      peek().range);
    return nullptr;
}

} // namespace rkcc::alias
