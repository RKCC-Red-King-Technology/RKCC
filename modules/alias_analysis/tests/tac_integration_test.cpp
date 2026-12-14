#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"
#include "tac/tac_formatter.h"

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

struct TacPipelineOutput {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::TACFormattingResult tac;
};

TacPipelineOutput compileToTac(const std::string& code, const std::string& file = "tac.cpp") {
    using namespace rkcc::alias;
    TacPipelineOutput out;
    const SourceBuffer& buf = out.sm.loadFromString(code, file);
    Lexer lexer(buf, out.diag);
    const auto tokens = lexer.tokenize();
    Parser parser(tokens, out.diag);
    const auto parsed = parser.parse();
    SemanticAnalyzer sem(out.diag);
    const auto semantic = sem.analyze(parsed);
    IRGenerator irGen(out.diag);
    const auto ir = irGen.generate(parsed, semantic);
    TACFormatter formatter(out.diag);
    out.tac = formatter.format(ir);
    return out;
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

    // TAC-E001..E002: Representative complete source program via SourceManager::loadFromFile
    {
        ++gCasesRun;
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

        const TempDirGuard tmp(std::filesystem::temp_directory_path() / "rkcc_aa_tac_e2e");
        const auto filePath = tmp.dir / "representative.cpp";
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
        const auto parsed = parser.parse();
        SemanticAnalyzer sem(diag);
        const auto semantic = sem.analyze(parsed);
        IRGenerator irGen(diag);
        const auto ir = irGen.generate(parsed, semantic);
        TACFormatter formatter(diag);
        const auto tac = formatter.format(ir);

        CHECK(tac.success());
        CHECK(!diag.hasErrors());
        const std::string expected =
            "a = 10\n"
            "b = 20\n"
            "p = &a\n"
            "q = p\n"
            "r = &b\n"
            "*p = 50\n"
            "t1 = *q\n"
            "t2 = *r\n"
            "t3 = t1 + t2\n"
            "c = t3\n"
            "return 0";
        CHECK(tac.formatText() == expected);
        CHECK(tac.lines.size() == 11);
        CHECK(tac.findLineForInstruction(6)->text == "*p = 50");
        CHECK(tac.findLineForInstruction(6)->sourceRange.begin.line == 9);
        std::cout << "--- Representative TAC ---\n" << tac.formatText() << '\n';
    }

    // TAC-E003..E015: Cases A, B, C, H (reassignment, load/store, precedence, self-ref update)
    {
        ++gCasesRun; // Case A: Pointer reassignment
        auto a = compileToTac(
            "int main() { int a = 10; int b = 20; int *p = &a; p = &b; return *p; }");
        CHECK(a.tac.success());
        CHECK(a.tac.formatText() == "a = 10\nb = 20\np = &a\np = &b\nt1 = *p\nreturn t1");

        ++gCasesRun; // Case B: Memory Load and Store
        auto b = compileToTac(
            "int main() { int a = 10; int b = 20; int *p = &a; int *q = &b; *p = *q + 5; return *p; }");
        CHECK(b.tac.success());
        CHECK(b.tac.formatText() ==
              "a = 10\nb = 20\np = &a\nq = &b\nt1 = *q\nt2 = t1 + 5\n*p = t2\nt3 = *p\nreturn t3");

        ++gCasesRun; // Case C: Arithmetic precedence vs parentheses
        auto c = compileToTac(
            "int main() { int a = 10; int b = 20; int c = a + b * 2; int d = (a + b) * 2; return c; }");
        CHECK(c.tac.success());
        CHECK(c.tac.formatText() ==
              "a = 10\nb = 20\nt1 = b * 2\nt2 = a + t1\nc = t2\n"
              "t3 = a + b\nt4 = t3 * 2\nd = t4\nreturn c");

        ++gCasesRun; // Case H: Self-referential memory update
        auto h = compileToTac("int main() { int a = 10; int *p = &a; *p = *p + 1; return *p; }");
        CHECK(h.tac.success());
        CHECK(h.tac.formatText() == "a = 10\np = &a\nt1 = *p\nt2 = t1 + 1\n*p = t2\nt3 = *p\nreturn t3");
    }

    // TAC-E016..E023: Cases D, E, F, G, I, J (collisions, shadowing, uninitialized, bounds, implicit/post-return)
    {
        ++gCasesRun; // Case D: Temp name collisions (t1, t2, _t1)
        auto d = compileToTac(
            "int main() { int t1 = 10; int t2 = 20; int _t1 = 30; int c = t1 + t2; return c; }");
        CHECK(d.tac.success());
        CHECK(d.tac.formatText() ==
              "t1 = 10\nt2 = 20\n_t1 = 30\n_t1_1 = t1 + t2\nc = _t1_1\nreturn c");

        ++gCasesRun; // Case E: Shadowed variables
        auto e = compileToTac(
            "int main() { int a = 10; { int a = 20; int *p = &a; *p = 30; } int *q = &a; return a; }");
        CHECK(e.tac.success());
        CHECK(e.tac.formatText() ==
              "a = 10\na_s2 = 20\np = &a_s2\n*p = 30\nq = &a\nreturn a");

        ++gCasesRun; // Case F: Uninitialized declarations
        auto f = compileToTac("int main() { int a; int *p; return 0; }");
        CHECK(f.tac.success());
        CHECK(f.tac.formatText() == "return 0");

        ++gCasesRun; // Case G: Signed integer boundaries
        auto g = compileToTac("int main() { int a = -2147483648; int b = 2147483647; return a; }");
        CHECK(g.tac.success());
        CHECK(g.tac.formatText() == "a = -2147483648\nb = 2147483647\nreturn a");

        ++gCasesRun; // Case I: Implicit return
        auto i = compileToTac("int main() { int a = 10; }");
        CHECK(i.tac.success());
        CHECK(i.tac.formatText() == "a = 10\nreturn 0");

        ++gCasesRun; // Case J: Post-return instructions preserved
        auto j = compileToTac("int main() { return 0; int a = 10; }");
        CHECK(j.tac.success());
        CHECK(j.tac.formatText() == "return 0\na = 10");
    }

    // TAC-E024..E030: Negative pipeline, determinism, and large instruction sequence
    {
        const char* badInputs[] = {
            "int main() { int *p = 20; return 0; }",
            "int main() { int a = 10; int b = *a; return 0; }",
            "int main() { int a = unknown; return 0; }",
            "int main() { int a = 10 return 0; }",
            "int main() { int a = 10 @; return 0; }"
        };
        for (const char* src : badInputs) {
            ++gCasesRun;
            auto bad = compileToTac(src);
            CHECK(!bad.tac.success());
            CHECK(bad.tac.lines.empty());
            CHECK(bad.diag.hasErrors());
        }

        // Independent runs stay deterministic & large 500-op sequence formats cleanly
        ++gCasesRun;
        std::string large = "int main() { int a = 1; int s = a";
        for (int k = 0; k < 500; ++k) {
            large += " + 1";
        }
        large += "; return s; }";
        auto r1 = compileToTac(large);
        auto r2 = compileToTac(large);
        CHECK(r1.tac.success() && r2.tac.success());
        CHECK(r1.tac.formatText() == r2.tac.formatText());
        CHECK(r1.tac.lines.size() == 503); // Assign(a), 500 BinaryOps, Copy(s), Return(s)
    }

    if (gFailures != 0) {
        std::cerr << "tac_integration_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "tac_integration_test: all checks passed (" << gCasesRun << " test groups)\n";
    return 0;
}
