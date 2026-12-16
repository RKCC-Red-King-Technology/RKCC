#include "ast/ast.h"
#include "ast/ast_printer.h"
#include "diagnostics/diagnostic_engine.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "source/source_manager.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <string>
#include <vector>

namespace {

int gFailures = 0;
int gCasesRun = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

struct ParsedOutput {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::ParseResult result;
};

ParsedOutput parseSource(const std::string& code, const std::string& file = "test.cpp") {
    using namespace rkcc::alias;
    ParsedOutput out;
    const SourceBuffer& buf = out.sm.loadFromString(code, file);
    Lexer lexer(buf, out.diag);
    const std::vector<Token> tokens = lexer.tokenize();
    Parser parser(tokens, out.diag);
    out.result = parser.parse();
    return out;
}

const rkcc::alias::BlockStatementNode* mainBody(const rkcc::alias::ParseResult& res) {
    if (!res.success() || res.program->functions().empty()) {
        return nullptr;
    }
    return res.program->functions()[0]->body();
}

struct TempDirGuard {
    std::filesystem::path dir;
    explicit TempDirGuard(std::filesystem::path p) : dir(std::move(p)) {
        std::error_code ec;
        std::filesystem::create_directories(dir, ec);
    }
    ~TempDirGuard() {
        std::error_code ec;
        std::filesystem::remove_all(dir, ec);
    }
};

} // namespace

int main() {
    using namespace rkcc::alias;

    // 1. Program & function parsing (PAR-T001..PAR-T008)
    {
        auto ok = parseSource("int main() { return 0; }");
        ++gCasesRun;
        CHECK(ok.result.success());
        CHECK(!ok.diag.hasErrors());
        CHECK(ok.result.program->functions().size() == 1);
        CHECK(ok.result.program->functions()[0]->name() == "main");
        CHECK(mainBody(ok.result)->statements().size() == 1);

        const char* invalidPrograms[] = {
            "",                              // PAR-T004: empty
            "   \n\t ",                      // PAR-T004: whitespace
            "int foo() { return 0; }",       // PAR-T002: non-main
            "void main() { return 0; }",     // PAR-T002: void return
            "int main() return 0;",          // PAR-T005: missing {
            "int main() { return 0;",        // PAR-T006: missing }
            "int main( { return 0; }",       // PAR-T007: missing )
            "int main(int x) { return 0; }", // PAR-T008: params
            "int main() {} int x = 1;"       // PAR-T008: trailing tokens
        };
        for (const char* src : invalidPrograms) {
            ++gCasesRun;
            auto bad = parseSource(src);
            CHECK(!bad.result.success());
            CHECK(bad.result.program == nullptr);
            CHECK(bad.diag.hasErrors());
        }
    }

    // 2. Variable & pointer declarations (PAR-T009..PAR-T018)
    {
        auto decls = parseSource(
            "int main() {\n"
            "  int a;\n"
            "  int b = 20;\n"
            "  int *p;\n"
            "  int *q = &a;\n"
            "  int *r = q;\n"
            "  return 0;\n"
            "}\n");
        ++gCasesRun;
        CHECK(decls.result.success());
        const auto* body = mainBody(decls.result);
        CHECK(body != nullptr && body->statements().size() == 6);
        if (body != nullptr && body->statements().size() == 6) {
            const auto* d0 = static_cast<const VariableDeclarationNode*>(body->statements()[0].get());
            const auto* d2 = static_cast<const VariableDeclarationNode*>(body->statements()[2].get());
            const auto* d3 = static_cast<const VariableDeclarationNode*>(body->statements()[3].get());
            CHECK(!d0->hasInitializer() && !d0->type().isPointer());
            CHECK(!d2->hasInitializer() && d2->type().isPointer() && d2->type().pointerDepth == 1);
            CHECK(d3->hasInitializer() && d3->type().isPointer());
            CHECK(d3->initializer()->kind() == AstNodeKind::UnaryExpression);
        }

        const char* badDecls[] = {
            "int main() { int = 10; return 0; }",
            "int main() { int a = ; return 0; }",
            "int main() { int a = 10 return 0; }",
            "int main() { int **p; return 0; }"
        };
        for (const char* src : badDecls) {
            ++gCasesRun;
            auto bad = parseSource(src);
            CHECK(!bad.result.success());
            CHECK(bad.diag.hasErrors());
        }
    }

    // 3. Assignments & dereference targets (PAR-T019..PAR-T025)
    {
        auto assigns = parseSource(
            "int main() {\n"
            "  int a;\n"
            "  int *p;\n"
            "  int *q;\n"
            "  a = 10;\n"
            "  p = &a;\n"
            "  q = p;\n"
            "  *p = 50;\n"
            "  *p = *q + 1;\n"
            "  return 0;\n"
            "}\n");
        ++gCasesRun;
        CHECK(assigns.result.success());
        const auto* body = mainBody(assigns.result);
        CHECK(body != nullptr && body->statements().size() == 9);
        if (body != nullptr && body->statements().size() == 9) {
            const auto* s7 = static_cast<const AssignmentStatementNode*>(body->statements()[7].get());
            CHECK(s7->target()->kind() == AstNodeKind::UnaryExpression);
            CHECK(static_cast<const UnaryExpressionNode*>(s7->target())->op() == UnaryOperator::Dereference);
            CHECK(s7->value()->kind() == AstNodeKind::BinaryExpression);
        }

        ++gCasesRun;
        CHECK(!parseSource("int main() { a = ; return 0; }").result.success());
        ++gCasesRun;
        CHECK(!parseSource("int main() { a + b = 10; return 0; }").result.success());
        ++gCasesRun;
        CHECK(!parseSource("int main() { 10 = a; return 0; }").result.success());
    }

    // 4. Precedence, associativity, parentheses & context-dependent operators (PAR-T026..PAR-T045)
    {
        // a + b * c => Add(a, Mul(b, c))
        ++gCasesRun;
        auto prec = parseSource("int main() { int x = a + b * c; return 0; }");
        CHECK(prec.result.success());
        const auto* decl = static_cast<const VariableDeclarationNode*>(mainBody(prec.result)->statements()[0].get());
        const auto* topAdd = static_cast<const BinaryExpressionNode*>(decl->initializer());
        CHECK(topAdd->kind() == AstNodeKind::BinaryExpression && topAdd->op() == BinaryOperator::Add);
        CHECK(topAdd->lhs()->kind() == AstNodeKind::IdentifierExpression);
        CHECK(topAdd->rhs()->kind() == AstNodeKind::BinaryExpression);
        const auto* rhsMul = static_cast<const BinaryExpressionNode*>(topAdd->rhs());
        CHECK(rhsMul->op() == BinaryOperator::Mul);

        // (a + b) * c => Mul(Add(a, b), c)
        ++gCasesRun;
        auto paren = parseSource("int main() { int x = (a + b) * c; return 0; }");
        CHECK(paren.result.success());
        const auto* pDecl = static_cast<const VariableDeclarationNode*>(mainBody(paren.result)->statements()[0].get());
        const auto* topMul = static_cast<const BinaryExpressionNode*>(pDecl->initializer());
        CHECK(topMul->op() == BinaryOperator::Mul);
        CHECK(topMul->lhs()->kind() == AstNodeKind::BinaryExpression);
        CHECK(static_cast<const BinaryExpressionNode*>(topMul->lhs())->op() == BinaryOperator::Add);

        // Left associativity: a - b - c and a / b / c
        ++gCasesRun;
        auto subAssoc = parseSource("int main() { int x = a - b - c; int y = a / b / c; int z = a % 2; return 0; }");
        CHECK(subAssoc.result.success());
        const auto* subTop = static_cast<const BinaryExpressionNode*>(
            static_cast<const VariableDeclarationNode*>(mainBody(subAssoc.result)->statements()[0].get())->initializer());
        CHECK(subTop->op() == BinaryOperator::Sub);
        CHECK(subTop->lhs()->kind() == AstNodeKind::BinaryExpression);
        CHECK(subTop->rhs()->kind() == AstNodeKind::IdentifierExpression);

        const auto* divTop = static_cast<const BinaryExpressionNode*>(
            static_cast<const VariableDeclarationNode*>(mainBody(subAssoc.result)->statements()[1].get())->initializer());
        CHECK(divTop->op() == BinaryOperator::Div);
        CHECK(divTop->lhs()->kind() == AstNodeKind::BinaryExpression);
        CHECK(static_cast<const IdentifierExpressionNode*>(divTop->rhs())->name() == "c");

        // Context-dependent * and +/-: int *p = &a; int x = *p; int y = a * b; int z = -10 + +20;
        ++gCasesRun;
        auto ctx = parseSource(
            "int main() {\n"
            "  int *p = &a;\n"
            "  int x = *p;\n"
            "  int y = a * b;\n"
            "  int z = -10 + +20;\n"
            "  return 0;\n"
            "}\n");
        CHECK(ctx.result.success());
        const auto* cb = mainBody(ctx.result);
        CHECK(static_cast<const VariableDeclarationNode*>(cb->statements()[0].get())->type().isPointer());
        CHECK(static_cast<const VariableDeclarationNode*>(cb->statements()[1].get())->initializer()->kind() == AstNodeKind::UnaryExpression);
        CHECK(static_cast<const VariableDeclarationNode*>(cb->statements()[2].get())->initializer()->kind() == AstNodeKind::BinaryExpression);
        const auto* unaryAdd = static_cast<const BinaryExpressionNode*>(
            static_cast<const VariableDeclarationNode*>(cb->statements()[3].get())->initializer());
        CHECK(static_cast<const UnaryExpressionNode*>(unaryAdd->lhs())->op() == UnaryOperator::Minus);
        CHECK(static_cast<const UnaryExpressionNode*>(unaryAdd->rhs())->op() == UnaryOperator::Plus);
    }

    // 5. Blocks, return, diagnostics, recovery, Tier-2 keywords, invalid tokens (PAR-T046..PAR-T060)
    {
        ++gCasesRun;
        auto nested = parseSource("int main() { int a = 1; { int b = 2; } return a; }");
        CHECK(nested.result.success());
        CHECK(mainBody(nested.result)->statements()[1]->kind() == AstNodeKind::BlockStatement);

        // Multiple syntax errors recovered safely in one pass
        ++gCasesRun;
        auto multiErr = parseSource(
            "int main() {\n"
            "  int a = ;\n"
            "  int b = 20\n"
            "  return ;\n"
            "}\n");
        CHECK(!multiErr.result.success());
        CHECK(multiErr.diag.errorCount() >= 3);

        // Tier-2 keywords & paren errors
        const char* badSyntax[] = {
            "int main() { int x = (a + b; return 0; }",
            "int main() { int y = (); return 0; }",
            "int main() { if (a) { a = 1; } return 0; }",
            "int main() { while (a) { a = 1; } return 0; }",
            "int main() { for (;;) {} return 0; }",
            "int main() { ; return 0; }"
        };
        for (const char* src : badSyntax) {
            ++gCasesRun;
            auto r = parseSource(src);
            CHECK(!r.result.success());
            CHECK(r.diag.hasErrors());
        }

        // Lexical error prevents misleading successful parse without duplicating diagnostics
        ++gCasesRun;
        auto lexErr = parseSource("int main() { int a = 10 @; return 0; }");
        CHECK(!lexErr.result.success());
        CHECK(lexErr.diag.errorCount() == 1);
        CHECK(lexErr.diag.diagnostics()[0].code == "LEX-001");

        // Malformed direct token stream (empty / missing EOF / synthetic Invalid token)
        {
            ++gCasesRun;
            DiagnosticEngine dEmpty;
            Parser pEmpty(std::vector<Token>{}, dEmpty);
            CHECK(!pEmpty.parse().success());
            CHECK(dEmpty.hasErrors());

            ++gCasesRun;
            DiagnosticEngine dNoEof;
            std::vector<Token> noEof{{TokenKind::KeywordInt, "int", SourceRange{}}};
            Parser pNoEof(noEof, dNoEof);
            CHECK(!pNoEof.parse().success());
            CHECK(dNoEof.hasErrors());

            ++gCasesRun;
            DiagnosticEngine dSynthInv;
            std::vector<Token> synthInv{
                {TokenKind::Invalid, "@", SourceRange{}},
                {TokenKind::EndOfFile, "", SourceRange{}}
            };
            Parser pSynthInv(synthInv, dSynthInv);
            CHECK(!pSynthInv.parse().success());
            CHECK(dSynthInv.hasErrors());
        }
    }

    // 6. Source ranges, CRLF, lifetime, large integer, valid-syntax/invalid-semantics, depth limit (PAR-T061..PAR-T075)
    {
        ++gCasesRun;
        auto crlf = parseSource("int main() {\r\n  int c = (*p + *q);\r\n  return 0;\r\n}\r\n");
        CHECK(crlf.result.success());
        const auto* cDecl = static_cast<const VariableDeclarationNode*>(mainBody(crlf.result)->statements()[0].get());
        CHECK(cDecl->range().begin.line == 2);
        CHECK(cDecl->range().begin.column == 3);
        // Parenthesized expression range spans '(' to ')' inclusive
        CHECK(cDecl->initializer()->range().begin.column == 11);
        CHECK(cDecl->initializer()->range().end.column == 20);

        // Large integer lexeme & grammatically valid / semantically invalid int *p = 20;
        ++gCasesRun;
        auto semInvalid = parseSource(
            "int main() {\n"
            "  int big = 9999999999999999999999999;\n"
            "  int *p = 20;\n"
            "  return undeclared;\n"
            "}\n");
        CHECK(semInvalid.result.success());

        // Nesting depth guard (260 > 256)
        ++gCasesRun;
        std::string deep = "int main() { int x = ";
        deep.append(260, '(');
        deep += "1";
        deep.append(260, ')');
        deep += "; return 0; }";
        auto tooDeep = parseSource(deep);
        CHECK(!tooDeep.result.success());
        CHECK(tooDeep.diag.hasErrors());
        bool foundDepthDiag = false;
        for (const auto& d : tooDeep.diag.diagnostics()) {
            if (d.code == "PAR-010") {
                foundDepthDiag = true;
            }
        }
        CHECK(foundDepthDiag);
    }

    // 7. End-to-End File & String Representative AST Demonstration (PAR-T068..PAR-T072)
    {
        const std::string representative =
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

        const TempDirGuard tmp(std::filesystem::temp_directory_path() / "rkcc_aa_parser_e2e");
        const auto samplePath = tmp.dir / "representative.cpp";
        {
            std::ofstream out(samplePath, std::ios::out | std::ios::binary | std::ios::trunc);
            out.write(representative.data(), static_cast<std::streamsize>(representative.size()));
        }

        SourceManager sm;
        DiagnosticEngine diagFile;
        const SourceBuffer* buf = sm.loadFromFile(samplePath.string(), diagFile);
        CHECK(buf != nullptr);
        CHECK(!diagFile.hasErrors());

        std::string astFromFile;
        if (buf != nullptr) {
            Lexer lexer(*buf, diagFile);
            const auto tokens = lexer.tokenize();
            Parser parser(tokens, diagFile);
            auto res = parser.parse();
            ++gCasesRun;
            CHECK(res.success());
            CHECK(!diagFile.hasErrors());
            if (res.success()) {
                astFromFile = formatAst(*res.program, false);
            }
        }

        auto fromString = parseSource(representative, "representative.cpp");
        ++gCasesRun;
        CHECK(fromString.result.success());
        const std::string astFromStr = formatAst(*fromString.result.program, false);
        CHECK(astFromFile == astFromStr);

        std::cout << "--- Representative AST ---\n" << astFromFile;
    }

    if (gFailures != 0) {
        std::cerr << "parser_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "parser_test: all checks passed (" << gCasesRun << " test groups)\n";
    return 0;
}
