#pragma once

#include "lexer/token.h"
#include "source/source_manager.h"

#include <cstddef>
#include <vector>

namespace rkcc::alias {

class DiagnosticEngine;

/**
 * @brief Deterministic character-by-character lexical scanner for Tier-1 C/C++ source.
 *
 * The referenced SourceBuffer and DiagnosticEngine must outlive the Lexer instance.
 */
class Lexer {
public:
    Lexer(const SourceBuffer& buffer, DiagnosticEngine& diagnostics) noexcept;

    /**
     * @brief Scans and returns the next token; repeated calls at EOF return EndOfFile.
     */
    Token nextToken();

    /**
     * @brief Scans from the current position until EndOfFile (inclusive).
     */
    std::vector<Token> tokenize();

private:
    bool isAtEnd() const noexcept;
    char peek(std::size_t lookahead = 0) const noexcept;
    SourceLocation currentLocation() const;
    char advanceSingleChar();
    void advanceNewline();

    void skipWhitespaceAndComments();
    void skipLineComment();
    void skipBlockComment();

    Token scanIdentifierOrKeyword();
    Token scanNumber();
    Token scanQuotedLiteral(char quoteChar);
    Token scanOperatorDelimiterOrInvalid();

    const SourceBuffer& buffer_;
    DiagnosticEngine& diagnostics_;
    std::size_t offset_ = 0;
    std::size_t line_ = 1;
    std::size_t column_ = 1;
};

} // namespace rkcc::alias
