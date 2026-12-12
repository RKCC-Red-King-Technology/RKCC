#include "diagnostics/diagnostic_engine.h"
#include "lexer/lexer.h"
#include "source/source_manager.h"

#include <iostream>
#include <string>
#include <vector>

namespace {

int gFailures = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

struct ExpectedTok {
    rkcc::alias::TokenKind kind;
    const char* lexeme;
};

void checkStream(const std::string& src,
                 const std::vector<ExpectedTok>& expected,
                 bool expectErrors = false) {
    using namespace rkcc::alias;
    SourceManager sm;
    DiagnosticEngine diag;
    const SourceBuffer& buf = sm.loadFromString(src, "test.cpp");
    Lexer lexer(buf, diag);
    const std::vector<Token> tokens = lexer.tokenize();

    CHECK(diag.hasErrors() == expectErrors);
    CHECK(tokens.size() == expected.size());
    if (tokens.size() == expected.size()) {
        for (std::size_t i = 0; i < expected.size(); ++i) {
            CHECK(tokens[i].kind == expected[i].kind);
            CHECK(tokens[i].lexeme == expected[i].lexeme);
        }
    }
}

} // namespace

int main() {
    using namespace rkcc::alias;

    // LEX-001, LEX-002, LEX-008: Empty & whitespace-only inputs produce single EOF
    checkStream("", {{TokenKind::EndOfFile, ""}});
    checkStream("   \t\r\n  \n ", {{TokenKind::EndOfFile, ""}});

    // LEX-003..007: Keywords, identifiers, literals, operators, delimiters
    checkStream("int return void if else while for", {
        {TokenKind::KeywordInt, "int"},
        {TokenKind::KeywordReturn, "return"},
        {TokenKind::KeywordVoid, "void"},
        {TokenKind::KeywordIf, "if"},
        {TokenKind::KeywordElse, "else"},
        {TokenKind::KeywordWhile, "while"},
        {TokenKind::KeywordFor, "for"},
        {TokenKind::EndOfFile, ""}
    });

    // LEX-009..012: Identifier boundaries & case sensitivity
    checkStream("int integer returnValue _ptr p1 Int RETURN", {
        {TokenKind::KeywordInt, "int"},
        {TokenKind::Identifier, "integer"},
        {TokenKind::Identifier, "returnValue"},
        {TokenKind::Identifier, "_ptr"},
        {TokenKind::Identifier, "p1"},
        {TokenKind::Identifier, "Int"},
        {TokenKind::Identifier, "RETURN"},
        {TokenKind::EndOfFile, ""}
    });

    // LEX-013..018, LEX-025: Pointer syntax & adjacent tokens without whitespace
    checkStream("int*p=&a;*p=50;int c=*p+*q;", {
        {TokenKind::KeywordInt, "int"},
        {TokenKind::Star, "*"},
        {TokenKind::Identifier, "p"},
        {TokenKind::Equal, "="},
        {TokenKind::Ampersand, "&"},
        {TokenKind::Identifier, "a"},
        {TokenKind::Semicolon, ";"},
        {TokenKind::Star, "*"},
        {TokenKind::Identifier, "p"},
        {TokenKind::Equal, "="},
        {TokenKind::IntegerLiteral, "50"},
        {TokenKind::Semicolon, ";"},
        {TokenKind::KeywordInt, "int"},
        {TokenKind::Identifier, "c"},
        {TokenKind::Equal, "="},
        {TokenKind::Star, "*"},
        {TokenKind::Identifier, "p"},
        {TokenKind::Plus, "+"},
        {TokenKind::Star, "*"},
        {TokenKind::Identifier, "q"},
        {TokenKind::Semicolon, ";"},
        {TokenKind::EndOfFile, ""}
    });

    // LEX-019..024: Arithmetic, unary +/-, parentheses, comma
    checkStream("int x = (-10 + +5) * 3 / 2 % 4;", {
        {TokenKind::KeywordInt, "int"},
        {TokenKind::Identifier, "x"},
        {TokenKind::Equal, "="},
        {TokenKind::LeftParen, "("},
        {TokenKind::Minus, "-"},
        {TokenKind::IntegerLiteral, "10"},
        {TokenKind::Plus, "+"},
        {TokenKind::Plus, "+"},
        {TokenKind::IntegerLiteral, "5"},
        {TokenKind::RightParen, ")"},
        {TokenKind::Star, "*"},
        {TokenKind::IntegerLiteral, "3"},
        {TokenKind::Slash, "/"},
        {TokenKind::IntegerLiteral, "2"},
        {TokenKind::Percent, "%"},
        {TokenKind::IntegerLiteral, "4"},
        {TokenKind::Semicolon, ";"},
        {TokenKind::EndOfFile, ""}
    });

    // LEX-026..031: Comments & division vs comment & unterminated block comment
    checkStream("int a = 8 / 2; // div\n/* multi\nline */ /* empty */ int b = 1; // eof", {
        {TokenKind::KeywordInt, "int"},
        {TokenKind::Identifier, "a"},
        {TokenKind::Equal, "="},
        {TokenKind::IntegerLiteral, "8"},
        {TokenKind::Slash, "/"},
        {TokenKind::IntegerLiteral, "2"},
        {TokenKind::Semicolon, ";"},
        {TokenKind::KeywordInt, "int"},
        {TokenKind::Identifier, "b"},
        {TokenKind::Equal, "="},
        {TokenKind::IntegerLiteral, "1"},
        {TokenKind::Semicolon, ";"},
        {TokenKind::EndOfFile, ""}
    });
    checkStream("int a = 1; /* unterminated", {
        {TokenKind::KeywordInt, "int"},
        {TokenKind::Identifier, "a"},
        {TokenKind::Equal, "="},
        {TokenKind::IntegerLiteral, "1"},
        {TokenKind::Semicolon, ";"},
        {TokenKind::EndOfFile, ""}
    }, /*expectErrors=*/true);

    // LEX-032..039: Exact 1-based columns & half-open source ranges on "int *p = &a;" and CRLF/tabs
    {
        SourceManager sm;
        DiagnosticEngine diag;
        const SourceBuffer& buf = sm.loadFromString("int *p = &a;", "pos.cpp");
        Lexer lexer(buf, diag);
        const auto toks = lexer.tokenize();
        CHECK(!diag.hasErrors());
        CHECK(toks.size() == 8);
        if (toks.size() == 8) {
            const std::size_t expectedCols[] = {1, 5, 6, 8, 10, 11, 12, 13};
            for (std::size_t i = 0; i < 8; ++i) {
                CHECK(toks[i].range.begin.line == 1);
                CHECK(toks[i].range.begin.column == expectedCols[i]);
            }
            CHECK(toks[0].range.begin.offset == 0);
            CHECK(toks[0].range.end.offset == 3);
            CHECK(toks[0].range.end.column == 4);
            CHECK(toks[7].kind == TokenKind::EndOfFile);
            // Repeated nextToken at EOF stays safely at EOF
            const Token extraEof = lexer.nextToken();
            CHECK(extraEof.kind == TokenKind::EndOfFile);
            CHECK(extraEof.range.begin.column == 13);
        }

        const SourceBuffer& crlf = sm.loadFromString("int a;\r\n\t*p;", "crlf.cpp");
        Lexer crlfLexer(crlf, diag);
        const auto crlfToks = crlfLexer.tokenize();
        CHECK(crlfToks.size() == 7);
        if (crlfToks.size() == 7) {
            CHECK(crlfToks[3].kind == TokenKind::Star);
            CHECK(crlfToks[3].range.begin.line == 2);
            CHECK(crlfToks[3].range.begin.column == 2); // tab counts as 1 column
        }
    }

    // LEX-040..049: Negative cases, longest-match unsupported operators, malformed numbers, NUL, recovery
    checkStream("x++ == y; @ # \"hi\" 123abc 3.14 999999999999999999999999999 +", {
        {TokenKind::Identifier, "x"},
        {TokenKind::Invalid, "++"},
        {TokenKind::Invalid, "=="},
        {TokenKind::Identifier, "y"},
        {TokenKind::Semicolon, ";"},
        {TokenKind::Invalid, "@"},
        {TokenKind::Invalid, "#"},
        {TokenKind::Invalid, "\"hi\""},
        {TokenKind::Invalid, "123abc"},
        {TokenKind::Invalid, "3.14"},
        {TokenKind::IntegerLiteral, "999999999999999999999999999"},
        {TokenKind::Plus, "+"},
        {TokenKind::EndOfFile, ""}
    }, /*expectErrors=*/true);

    {
        SourceManager sm;
        DiagnosticEngine diag;
        std::string withNul = "int a";
        withNul.push_back('\0');
        withNul += "= 1;";
        const SourceBuffer& buf = sm.loadFromString(withNul, "nul.cpp");
        Lexer lexer(buf, diag);
        const auto toks = lexer.tokenize();
        CHECK(diag.hasErrors());
        CHECK(toks.size() == 7);
        CHECK(toks[2].kind == TokenKind::Invalid);
        CHECK(toks[3].kind == TokenKind::Equal);
    }

    // LEX-050..053: Full representative program & deterministic repeated runs
    {
        const std::string rep =
            "int main() {\n"
            "    int a = 10;\n"
            "    int b = 20;\n"
            "\n"
            "    int *p = &a;\n"
            "    int *q = p;\n"
            "    int *r = &b;\n"
            "\n"
            "    *p = 50;\n"
            "\n"
            "    int c = *q + *r;\n"
            "\n"
            "    return 0;\n"
            "}\n";

        SourceManager sm;
        DiagnosticEngine diag1;
        DiagnosticEngine diag2;
        const SourceBuffer& buf = sm.loadFromString(rep, "representative.cpp");

        Lexer l1(buf, diag1);
        Lexer l2(buf, diag2);
        const auto t1 = l1.tokenize();
        const auto t2 = l2.tokenize();

        CHECK(!diag1.hasErrors());
        CHECK(!diag2.hasErrors());
        CHECK(t1.size() == t2.size());
        CHECK(t1.size() == 54);
        for (std::size_t i = 0; i < t1.size() && i < t2.size(); ++i) {
            CHECK(t1[i].kind == t2[i].kind);
            CHECK(t1[i].lexeme == t2[i].lexeme);
            CHECK(t1[i].range == t2[i].range);
        }
        CHECK(t1.back().kind == TokenKind::EndOfFile);

        std::cout << "--- Representative Token Stream (" << t1.size() << " tokens) ---\n";
        for (const auto& tok : t1) {
            std::cout << formatToken(tok) << '\n';
        }
    }

    if (gFailures != 0) {
        std::cerr << "lexer_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "lexer_test: all checks passed\n";
    return 0;
}
