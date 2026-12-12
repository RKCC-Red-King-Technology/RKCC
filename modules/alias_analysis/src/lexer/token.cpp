#include "lexer/token.h"

#include <sstream>

namespace rkcc::alias {

std::string toString(TokenKind kind) {
    switch (kind) {
        case TokenKind::KeywordInt:
            return "KeywordInt";
        case TokenKind::KeywordReturn:
            return "KeywordReturn";
        case TokenKind::KeywordVoid:
            return "KeywordVoid";
        case TokenKind::KeywordIf:
            return "KeywordIf";
        case TokenKind::KeywordElse:
            return "KeywordElse";
        case TokenKind::KeywordWhile:
            return "KeywordWhile";
        case TokenKind::KeywordFor:
            return "KeywordFor";
        case TokenKind::Identifier:
            return "Identifier";
        case TokenKind::IntegerLiteral:
            return "IntegerLiteral";
        case TokenKind::Star:
            return "Star";
        case TokenKind::Ampersand:
            return "Ampersand";
        case TokenKind::Equal:
            return "Equal";
        case TokenKind::Plus:
            return "Plus";
        case TokenKind::Minus:
            return "Minus";
        case TokenKind::Slash:
            return "Slash";
        case TokenKind::Percent:
            return "Percent";
        case TokenKind::LeftParen:
            return "LeftParen";
        case TokenKind::RightParen:
            return "RightParen";
        case TokenKind::LeftBrace:
            return "LeftBrace";
        case TokenKind::RightBrace:
            return "RightBrace";
        case TokenKind::Semicolon:
            return "Semicolon";
        case TokenKind::Comma:
            return "Comma";
        case TokenKind::EndOfFile:
            return "EndOfFile";
        case TokenKind::Invalid:
            return "Invalid";
    }
    return "Invalid";
}

std::string formatToken(const Token& token) {
    std::ostringstream oss;
    oss << toString(token.kind);
    if (!token.lexeme.empty()) {
        oss << "(\"" << token.lexeme << "\")";
    }
    oss << " @ " << token.range.begin.line << ':' << token.range.begin.column;
    return oss.str();
}

} // namespace rkcc::alias
