#include "lexer/lexer.h"

#include "diagnostics/diagnostic_engine.h"

#include <cstdio>
#include <string>
#include <string_view>

namespace rkcc::alias {
namespace {

bool isAsciiAlpha(char ch) noexcept {
    const unsigned char c = static_cast<unsigned char>(ch);
    return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
}

bool isAsciiDigit(char ch) noexcept {
    const unsigned char c = static_cast<unsigned char>(ch);
    return c >= '0' && c <= '9';
}

bool isIdentifierStart(char ch) noexcept {
    return isAsciiAlpha(ch) || ch == '_';
}

bool isIdentifierContinue(char ch) noexcept {
    return isIdentifierStart(ch) || isAsciiDigit(ch);
}

bool isHorizontalWhitespace(char ch) noexcept {
    return ch == ' ' || ch == '\t' || ch == '\v' || ch == '\f';
}

TokenKind classifyIdentifier(std::string_view lexeme) noexcept {
    if (lexeme == "int") {
        return TokenKind::KeywordInt;
    }
    if (lexeme == "return") {
        return TokenKind::KeywordReturn;
    }
    if (lexeme == "void") {
        return TokenKind::KeywordVoid;
    }
    if (lexeme == "if") {
        return TokenKind::KeywordIf;
    }
    if (lexeme == "else") {
        return TokenKind::KeywordElse;
    }
    if (lexeme == "while") {
        return TokenKind::KeywordWhile;
    }
    if (lexeme == "for") {
        return TokenKind::KeywordFor;
    }
    return TokenKind::Identifier;
}

bool isUnsupportedTwoCharOperator(char first, char second) noexcept {
    switch (first) {
        case '+':
            return second == '+' || second == '=';
        case '-':
            return second == '-' || second == '=' || second == '>';
        case '*':
        case '/':
        case '%':
        case '=':
        case '!':
        case '^':
            return second == '=';
        case '<':
            return second == '=' || second == '<';
        case '>':
            return second == '=' || second == '>';
        case '&':
            return second == '&' || second == '=';
        case '|':
            return second == '|' || second == '=';
        default:
            return false;
    }
}

std::string describeByte(char ch) {
    const unsigned char u = static_cast<unsigned char>(ch);
    if (u >= 32 && u < 127) {
        return std::string("'") + ch + "'";
    }
    char buf[16];
    std::snprintf(buf, sizeof(buf), "0x%02X", static_cast<unsigned int>(u));
    return std::string(buf);
}

} // namespace

Lexer::Lexer(const SourceBuffer& buffer, DiagnosticEngine& diagnostics) noexcept
    : buffer_(buffer), diagnostics_(diagnostics) {}

bool Lexer::isAtEnd() const noexcept {
    return offset_ >= buffer_.content.size();
}

char Lexer::peek(std::size_t lookahead) const noexcept {
    const std::size_t index = offset_ + lookahead;
    if (index >= buffer_.content.size()) {
        return '\0';
    }
    return buffer_.content[index];
}

SourceLocation Lexer::currentLocation() const {
    return SourceLocation{buffer_.name, offset_, line_, column_};
}

char Lexer::advanceSingleChar() {
    const char ch = buffer_.content[offset_++];
    ++column_;
    return ch;
}

void Lexer::advanceNewline() {
    const char ch = buffer_.content[offset_];
    if (ch == '\r' && peek(1) == '\n') {
        offset_ += 2;
    } else {
        ++offset_;
    }
    ++line_;
    column_ = 1;
}

void Lexer::skipWhitespaceAndComments() {
    while (!isAtEnd()) {
        const char ch = peek();
        if (ch == '\r' || ch == '\n') {
            advanceNewline();
            continue;
        }
        if (isHorizontalWhitespace(ch)) {
            advanceSingleChar();
            continue;
        }
        if (ch == '/' && peek(1) == '/') {
            skipLineComment();
            continue;
        }
        if (ch == '/' && peek(1) == '*') {
            skipBlockComment();
            continue;
        }
        break;
    }
}

void Lexer::skipLineComment() {
    advanceSingleChar(); // '/'
    advanceSingleChar(); // '/'
    while (!isAtEnd()) {
        const char ch = peek();
        if (ch == '\r' || ch == '\n') {
            break;
        }
        advanceSingleChar();
    }
}

void Lexer::skipBlockComment() {
    const SourceLocation startLoc = currentLocation();
    advanceSingleChar(); // '/'
    advanceSingleChar(); // '*'

    while (!isAtEnd()) {
        const char ch = peek();
        if (ch == '*' && peek(1) == '/') {
            advanceSingleChar(); // '*'
            advanceSingleChar(); // '/'
            return;
        }
        if (ch == '\r' || ch == '\n') {
            advanceNewline();
        } else {
            advanceSingleChar();
        }
    }

    diagnostics_.reportError("LEX-002", CompilerPhase::Lexer,
                             "unterminated block comment",
                             SourceRange{startLoc, currentLocation()});
}

Token Lexer::scanIdentifierOrKeyword() {
    const SourceLocation startLoc = currentLocation();
    const std::size_t startOffset = offset_;

    while (!isAtEnd() && isIdentifierContinue(peek())) {
        advanceSingleChar();
    }

    const std::string_view lexemeView(buffer_.content.data() + startOffset,
                                      offset_ - startOffset);
    const TokenKind kind = classifyIdentifier(lexemeView);
    return Token{kind, std::string(lexemeView), SourceRange{startLoc, currentLocation()}};
}

Token Lexer::scanNumber() {
    const SourceLocation startLoc = currentLocation();
    const std::size_t startOffset = offset_;

    while (!isAtEnd() && isAsciiDigit(peek())) {
        advanceSingleChar();
    }

    // Reject malformed numbers (e.g., 123abc, 0x10, 10u) and floats (e.g., 3.14) without splitting.
    if (!isAtEnd() && isIdentifierStart(peek())) {
        while (!isAtEnd() && isIdentifierContinue(peek())) {
            advanceSingleChar();
        }
        std::string lexeme = buffer_.content.substr(startOffset, offset_ - startOffset);
        const SourceRange range{startLoc, currentLocation()};
        diagnostics_.reportError("LEX-004", CompilerPhase::Lexer,
                                 "invalid or unsupported integer literal '" + lexeme + "'",
                                 range);
        return Token{TokenKind::Invalid, std::move(lexeme), range};
    }

    if (!isAtEnd() && peek() == '.') {
        advanceSingleChar(); // '.'
        while (!isAtEnd() && (isIdentifierContinue(peek()) || peek() == '.')) {
            advanceSingleChar();
        }
        std::string lexeme = buffer_.content.substr(startOffset, offset_ - startOffset);
        const SourceRange range{startLoc, currentLocation()};
        diagnostics_.reportError("LEX-004", CompilerPhase::Lexer,
                                 "floating-point literals are not supported in Tier 1: '" + lexeme + "'",
                                 range);
        return Token{TokenKind::Invalid, std::move(lexeme), range};
    }

    std::string lexeme = buffer_.content.substr(startOffset, offset_ - startOffset);
    return Token{TokenKind::IntegerLiteral, std::move(lexeme), SourceRange{startLoc, currentLocation()}};
}

Token Lexer::scanQuotedLiteral(char quoteChar) {
    const SourceLocation startLoc = currentLocation();
    const std::size_t startOffset = offset_;
    advanceSingleChar(); // opening quote

    while (!isAtEnd()) {
        const char ch = peek();
        if (ch == '\r' || ch == '\n') {
            break;
        }
        if (ch == '\\' && offset_ + 1 < buffer_.content.size() &&
            peek(1) != '\r' && peek(1) != '\n') {
            advanceSingleChar();
            advanceSingleChar();
            continue;
        }
        advanceSingleChar();
        if (ch == quoteChar) {
            break;
        }
    }

    std::string lexeme = buffer_.content.substr(startOffset, offset_ - startOffset);
    const SourceRange range{startLoc, currentLocation()};
    diagnostics_.reportError("LEX-006", CompilerPhase::Lexer,
                             "string and character literals are not supported in Tier 1: " + lexeme,
                             range);
    return Token{TokenKind::Invalid, std::move(lexeme), range};
}

Token Lexer::scanOperatorDelimiterOrInvalid() {
    const SourceLocation startLoc = currentLocation();
    const char ch = peek();
    const char next = peek(1);

    // Longest-match unsupported multi-character operators must not be split into Tier-1 tokens.
    if (!isAtEnd() && offset_ + 1 < buffer_.content.size() &&
        isUnsupportedTwoCharOperator(ch, next)) {
        advanceSingleChar();
        advanceSingleChar();
        std::string lexeme{ch, next};
        const SourceRange range{startLoc, currentLocation()};
        diagnostics_.reportError("LEX-003", CompilerPhase::Lexer,
                                 "unsupported operator '" + lexeme + "'",
                                 range);
        return Token{TokenKind::Invalid, std::move(lexeme), range};
    }

    advanceSingleChar();
    const SourceRange range{startLoc, currentLocation()};

    switch (ch) {
        case '*':
            return Token{TokenKind::Star, "*", range};
        case '&':
            return Token{TokenKind::Ampersand, "&", range};
        case '=':
            return Token{TokenKind::Equal, "=", range};
        case '+':
            return Token{TokenKind::Plus, "+", range};
        case '-':
            return Token{TokenKind::Minus, "-", range};
        case '/':
            return Token{TokenKind::Slash, "/", range};
        case '%':
            return Token{TokenKind::Percent, "%", range};
        case '(':
            return Token{TokenKind::LeftParen, "(", range};
        case ')':
            return Token{TokenKind::RightParen, ")", range};
        case '{':
            return Token{TokenKind::LeftBrace, "{", range};
        case '}':
            return Token{TokenKind::RightBrace, "}", range};
        case ';':
            return Token{TokenKind::Semicolon, ";", range};
        case ',':
            return Token{TokenKind::Comma, ",", range};
        case '!':
        case '<':
        case '>':
        case '|':
        case '^':
        case '~':
        case '[':
        case ']':
        case '.':
        case ':':
        case '?': {
            std::string lexeme(1, ch);
            diagnostics_.reportError("LEX-003", CompilerPhase::Lexer,
                                     "unsupported operator or punctuation '" + lexeme + "'",
                                     range);
            return Token{TokenKind::Invalid, std::move(lexeme), range};
        }
        case '#':
            diagnostics_.reportError("LEX-005", CompilerPhase::Lexer,
                                     "preprocessor directives are not supported in Tier 1",
                                     range);
            return Token{TokenKind::Invalid, "#", range};
        case '\0':
            diagnostics_.reportError("LEX-001", CompilerPhase::Lexer,
                                     "unexpected NUL byte in source",
                                     range);
            return Token{TokenKind::Invalid, std::string(1, '\0'), range};
        default: {
            std::string lexeme(1, ch);
            diagnostics_.reportError("LEX-001", CompilerPhase::Lexer,
                                     "unsupported character " + describeByte(ch),
                                     range);
            return Token{TokenKind::Invalid, std::move(lexeme), range};
        }
    }
}

Token Lexer::nextToken() {
    skipWhitespaceAndComments();

    if (isAtEnd()) {
        const SourceLocation eofLoc = currentLocation();
        return Token{TokenKind::EndOfFile, "", SourceRange{eofLoc, eofLoc}};
    }

    const char ch = peek();
    if (isIdentifierStart(ch)) {
        return scanIdentifierOrKeyword();
    }
    if (isAsciiDigit(ch)) {
        return scanNumber();
    }
    if (ch == '"' || ch == '\'') {
        return scanQuotedLiteral(ch);
    }
    return scanOperatorDelimiterOrInvalid();
}

std::vector<Token> Lexer::tokenize() {
    std::vector<Token> tokens;
    while (true) {
        Token token = nextToken();
        const bool isEof = token.is(TokenKind::EndOfFile);
        tokens.push_back(std::move(token));
        if (isEof) {
            break;
        }
    }
    return tokens;
}

} // namespace rkcc::alias
