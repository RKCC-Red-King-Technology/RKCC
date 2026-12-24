#include "diagnostics/diagnostic_engine.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "semantic/semantic_analyzer.h"
#include "semantic/semantic_printer.h"
#include "source/source_manager.h"

#include <cstdint>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <string>
#include <vector>

namespace {

int gFailures = 0;
int gGroupsRun = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

struct PipelineOutput {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::ParseResult parseResult;
    rkcc::alias::SemanticResult semantic;
};

PipelineOutput runPipeline(const std::string& code, const std::string& file = "sem.cpp") {
    using namespace rkcc::alias;
    PipelineOutput out;
    const SourceBuffer& buf = out.sm.loadFromString(code, file);
    Lexer lexer(buf, out.diag);
    const std::vector<Token> tokens = lexer.tokenize();
    Parser parser(tokens, out.diag);
    out.parseResult = parser.parse();
    SemanticAnalyzer analyzer(out.diag);
    out.semantic = analyzer.analyze(out.parseResult);
    return out;
}

bool hasDiagCode(const rkcc::alias::DiagnosticEngine& diag, const std::string& code) {
    for (const auto& d : diag.diagnostics()) {
        if (d.code == code) {
            return true;
        }
    }
    return false;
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

    // 1. Representative complete source program (Task 26, SEM-T066..T070)
    {
        ++gGroupsRun;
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

        const TempDirGuard tmp(std::filesystem::temp_directory_path() / "rkcc_aa_sem_e2e");
        const auto filePath = tmp.dir / "rep.cpp";
        {
            std::ofstream out(filePath, std::ios::out | std::ios::binary | std::ios::trunc);
            out.write(rep.data(), static_cast<std::streamsize>(rep.size()));
        }

        SourceManager sm;
        DiagnosticEngine diag;
        const SourceBuffer* buf = sm.loadFromFile(filePath.string(), diag);
        CHECK(buf != nullptr);
        Lexer lexer(*buf, diag);
        const auto toks = lexer.tokenize();
        Parser parser(toks, diag);
        auto parsed = parser.parse();
        CHECK(parsed.success());

        SemanticAnalyzer analyzer(diag);
        SemanticResult sem = analyzer.analyze(parsed);
        CHECK(sem.success());
        CHECK(!diag.hasErrors());
        CHECK(sem.symbolTable.symbolCount() == 6);

        const auto& stmts = parsed.program->functions()[0]->body()->statements();
        const auto* dA = static_cast<const VariableDeclarationNode*>(stmts[0].get());
        const auto* dB = static_cast<const VariableDeclarationNode*>(stmts[1].get());
        const auto* dP = static_cast<const VariableDeclarationNode*>(stmts[2].get());
        const auto* dQ = static_cast<const VariableDeclarationNode*>(stmts[3].get());
        const auto* dR = static_cast<const VariableDeclarationNode*>(stmts[4].get());
        const auto* sStore = static_cast<const AssignmentStatementNode*>(stmts[5].get());
        const auto* dC = static_cast<const VariableDeclarationNode*>(stmts[6].get());

        CHECK(sem.symbolForDeclaration(dA) == 1);
        CHECK(sem.symbolForDeclaration(dB) == 2);
        CHECK(sem.symbolForDeclaration(dP) == 3);
        CHECK(sem.symbolForDeclaration(dQ) == 4);
        CHECK(sem.symbolForDeclaration(dR) == 5);
        CHECK(sem.symbolForDeclaration(dC) == 6);

        // Expression types & identifier resolutions
        CHECK(sem.metadataFor(dP->initializer())->type == SemanticType::makeIntPointer());
        const auto* addrA = static_cast<const UnaryExpressionNode*>(dP->initializer());
        CHECK(sem.symbolForIdentifier(static_cast<const IdentifierExpressionNode*>(addrA->operand())) == 1);
        CHECK(sem.symbolForIdentifier(static_cast<const IdentifierExpressionNode*>(dQ->initializer())) == 3);
        CHECK(sem.metadataFor(sStore->target())->type == SemanticType::makeInt());
        CHECK(sem.metadataFor(sStore->target())->valueCategory == ValueCategory::LValue);
        CHECK(sem.metadataFor(dC->initializer())->type == SemanticType::makeInt());

        const std::string summary1 = formatSemanticSummary(sem);
        const std::string summary2 = formatSemanticSummary(sem);
        CHECK(summary1 == summary2);
        std::cout << "--- Representative Semantic Summary ---\n" << summary1;
    }

    // 2. Scope visibility, shadowing, declaration order, self-ref initializer (SEM-T001..T015, T072, T074)
    {
        ++gGroupsRun;
        auto shadowed = runPipeline(
            "int main() {\n"
            "  int a = 10;\n"
            "  int *outerRef = &a;\n"
            "  {\n"
            "    int a = 20;\n"
            "    int *innerRef = &a;\n"
            "  }\n"
            "  int *afterRef = &a;\n"
            "  return a;\n"
            "}\n");
        CHECK(shadowed.semantic.success());
        CHECK(shadowed.semantic.symbolTable.symbolCount() == 5);
        const auto& stmts = shadowed.parseResult.program->functions()[0]->body()->statements();
        const auto* outerDecl = static_cast<const VariableDeclarationNode*>(stmts[0].get());
        const auto* innerBlock = static_cast<const BlockStatementNode*>(stmts[2].get());
        const auto* innerDecl = static_cast<const VariableDeclarationNode*>(innerBlock->statements()[0].get());
        CHECK(shadowed.semantic.symbolForDeclaration(outerDecl) !=
              shadowed.semantic.symbolForDeclaration(innerDecl));

        const auto* innerPtrDecl = static_cast<const VariableDeclarationNode*>(innerBlock->statements()[1].get());
        const auto* innerAddr = static_cast<const UnaryExpressionNode*>(innerPtrDecl->initializer());
        const auto* afterPtrDecl = static_cast<const VariableDeclarationNode*>(stmts[3].get());
        const auto* afterAddr = static_cast<const UnaryExpressionNode*>(afterPtrDecl->initializer());

        CHECK(shadowed.semantic.symbolForIdentifier(
                  static_cast<const IdentifierExpressionNode*>(innerAddr->operand())) ==
              shadowed.semantic.symbolForDeclaration(innerDecl));
        CHECK(shadowed.semantic.symbolForIdentifier(
                  static_cast<const IdentifierExpressionNode*>(afterAddr->operand())) ==
              shadowed.semantic.symbolForDeclaration(outerDecl));

        // Self-referencing initializer `int a = a;` sees `a` in scope
        ++gGroupsRun;
        auto selfRef = runPipeline("int main() { int a = a; return 0; }");
        CHECK(selfRef.semantic.success());

        // Use before declaration & out-of-scope reference fail
        ++gGroupsRun;
        auto useBeforeDecl = runPipeline("int main() { int *p = &a; int a = 10; return 0; }");
        CHECK(!useBeforeDecl.semantic.success());
        CHECK(hasDiagCode(useBeforeDecl.diag, "SEM-001"));

        ++gGroupsRun;
        auto outOfScope = runPipeline("int main() { { int b = 20; } int c = b; return 0; }");
        CHECK(!outOfScope.semantic.success());
        CHECK(hasDiagCode(outOfScope.diag, "SEM-001"));
    }

    // 3. Integer literal range boundaries & -2147483648 (SEM-T016..T029)
    {
        ++gGroupsRun;
        auto validBounds = runPipeline(
            "int main() {\n"
            "  int z = 0;\n"
            "  int mx = 2147483647;\n"
            "  int mn = -2147483648;\n"
            "  int arith = (+mx - 1) * 2 / 3 % 5;\n"
            "  return arith;\n"
            "}\n");
        CHECK(validBounds.semantic.success());
        const auto& stmts = validBounds.parseResult.program->functions()[0]->body()->statements();
        const auto* mxDecl = static_cast<const VariableDeclarationNode*>(stmts[1].get());
        CHECK(validBounds.semantic.integerValueFor(
                  static_cast<const IntegerLiteralExpressionNode*>(mxDecl->initializer())) == 2147483647);

        const char* badInts[] = {
            "int main() { int a = 2147483648; return 0; }",
            "int main() { int a = -2147483649; return 0; }",
            "int main() { int a = 999999999999999999999999999; return 0; }"
        };
        for (const char* src : badInts) {
            ++gGroupsRun;
            auto r = runPipeline(src);
            CHECK(r.parseResult.success());
            CHECK(!r.semantic.success());
            CHECK(hasDiagCode(r.diag, "SEM-009"));
        }
    }

    // 4. Negative semantic demonstration cases (Task 27) & pointer/assignment rules (SEM-T030..T057)
    {
        const struct {
            const char* code;
            const char* expectedCode;
        } negativeCases[] = {
            {"int main() {\n    int a = 10;\n    int *p = 20;\n    return 0;\n}", "SEM-004"},
            {"int main() {\n    int a = 10;\n    int b = *a;\n    return 0;\n}", "SEM-006"},
            {"int main() {\n    int a = 10;\n    int a = 20;\n    return 0;\n}", "SEM-002"},
            {"int main() {\n    int a = unknown;\n    return 0;\n}", "SEM-001"},
            {"int main() {\n    int a = 10;\n    int *p = &a;\n    return p;\n}", "SEM-011"},
            {"int main() { int a = 1; int *p = &10; return 0; }", "SEM-007"},
            {"int main() { int a = 1; int *p = &(a + 1); return 0; }", "SEM-007"},
            {"int main() { int a = 1; int *p = &a; int *q = &p; return 0; }", "SEM-012"},
            {"int main() { int a = 1; int *p = &a; int *q = &*p; return 0; }", "SEM-012"},
            {"int main() { int *p = 0; return 0; }", "SEM-004"},
            {"int main() { int a = 1; int *p = &a; int *q = p + 1; return 0; }", "SEM-008"},
            {"int main() { int a = 1; int *p = &a; int x = -p; return 0; }", "SEM-008"},
            {"int main() { int a = 1; int *p = &a; p = 50; return 0; }", "SEM-005"},
            {"int main() { int a = 1; int *p = &a; *p = &a; return 0; }", "SEM-005"},
            {"int main() { int a = 1; *a = 20; return 0; }", "SEM-006"}
        };

        std::cout << "--- Negative Semantic Diagnostics ---\n";
        for (std::size_t i = 0; i < sizeof(negativeCases) / sizeof(negativeCases[0]); ++i) {
            ++gGroupsRun;
            auto r = runPipeline(negativeCases[i].code, "neg.cpp");
            CHECK(r.parseResult.success());
            CHECK(!r.semantic.success());
            CHECK(hasDiagCode(r.diag, negativeCases[i].expectedCode));
            if (i < 5 && !r.diag.diagnostics().empty()) {
                std::cout << "Example " << (i + 1) << ": "
                          << formatDiagnostic(r.diag.diagnostics()[0]) << '\n';
            }
        }

        // Duplicate declaration emits Note pointing to original declaration
        ++gGroupsRun;
        auto dup = runPipeline("int main() {\n  int a = 10;\n  int a = 20;\n  return 0;\n}\n");
        CHECK(dup.diag.errorCount() == 1);
        CHECK(dup.diag.noteCount() == 1);

        // Uninitialized pointer dereference is type-valid in Phase 4 (runtime safety deferred to Phase 8/9)
        ++gGroupsRun;
        auto uninitDeref = runPipeline("int main() { int *p; int x = *p; return x; }");
        CHECK(uninitDeref.semantic.success());

        // SymbolId remains stable across pointer reassignment & main without explicit return permitted
        ++gGroupsRun;
        auto reassign = runPipeline("int main() { int a = 1; int b = 2; int *p = &a; p = &b; }");
        CHECK(reassign.semantic.success());
        CHECK(reassign.semantic.symbolTable.symbolCount() == 3);
    }

    // 5. Error recovery, cascade suppression, lexer/parser blocking, CRLF & deep expression chain (SEM-T058..T075)
    {
        // Multiple independent errors without cascading on `unknown + 1`
        ++gGroupsRun;
        auto multi = runPipeline(
            "int main() {\r\n"
            "  int a = unknown + 1;\r\n"
            "  int *p = 20;\r\n"
            "  return 0;\r\n"
            "}\r\n");
        CHECK(!multi.semantic.success());
        CHECK(multi.diag.errorCount() == 2);
        CHECK(multi.diag.diagnostics()[0].location().line == 2);
        CHECK(multi.diag.diagnostics()[1].location().line == 3);

        // Syntax/lexical failure blocks semantic analysis cleanly
        ++gGroupsRun;
        auto synFail = runPipeline("int main() { int a = ; return 0; }");
        CHECK(!synFail.parseResult.success());
        CHECK(!synFail.semantic.success());
        CHECK(synFail.diag.errorCount() == 1);
        CHECK(synFail.diag.diagnostics()[0].phase == CompilerPhase::Parser);

        // Deep left-associative binary chain (500 additions) handled iteratively
        ++gGroupsRun;
        std::string chain = "int main() { int a = 1; int s = a";
        for (int i = 0; i < 500; ++i) {
            chain += " + 1";
        }
        chain += "; return s; }";
        auto deep = runPipeline(chain);
        CHECK(deep.semantic.success());
    }

    if (gFailures != 0) {
        std::cerr << "semantic_analyzer_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "semantic_analyzer_test: all checks passed (" << gGroupsRun << " test groups)\n";
    return 0;
}
