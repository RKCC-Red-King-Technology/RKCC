#pragma once

#include "source/source_location.h"

#include <string>

namespace rkcc::alias {

/**
 * @brief Context-free lexical token kinds aligned with language_specification.md.
 */
enum class TokenKind {
    // Tier-1 Keywords
    KeywordInt,
    KeywordReturn,

    // Tier-2 Reserved Keywords (recognized lexically; rejected by Tier-1 parser)
    KeywordVoid,
    KeywordIf,
    KeywordElse,
    KeywordWhile,
    KeywordFor,

    // Identifiers and Literals
    Identifier,
    IntegerLiteral,

    // Tier-1 Operators
    Star,
    Ampersand,
    Equal,
    Plus,
    Minus,
    Slash,
    Percent,

    // Delimiters
    LeftParen,
    RightParen,
    LeftBrace,
    RightBrace,
    Semicolon,
    Comma,

    // Special Tokens
    EndOfFile,
    Invalid
};

/**
 * @brief Represents a single lexical token with preserved lexeme and half-open source span.
 */
struct Token {
    TokenKind kind = TokenKind::Invalid;
    std::string lexeme;
    SourceRange range;

    bool is(TokenKind k) const noexcept { return kind == k; }
};

std::string toString(TokenKind kind);
std::string formatToken(const Token& token);

} // namespace rkcc::alias
