#include "cfg/cfg_builder.h"
#include "cfg/cfg_printer.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"
#include "tac/tac_formatter.h"

#include <iostream>
#include <string>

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

struct FullCfgPipeline {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRGenerationResult ir;
    rkcc::alias::TACFormattingResult tac;
    rkcc::alias::CFGBuildResult cfg;
};

FullCfgPipeline runPipeline(const std::string& source, const std::string& filename = "cfg.cpp") {
    using namespace rkcc::alias;
    FullCfgPipeline out;
    const SourceBuffer& buf = out.sm.loadFromString(source, filename);
    Lexer lexer(buf, out.diag);
    const auto tokens = lexer.tokenize();
    Parser parser(tokens, out.diag);
    const auto parsed = parser.parse();
    SemanticAnalyzer sem(out.diag);
    const auto semantic = sem.analyze(parsed);
    IRGenerator irGen(out.diag);
    out.ir = irGen.generate(parsed, semantic);
    TACFormatter tacFmt(out.diag);
    out.tac = tacFmt.format(out.ir);
    CFGBuilder cfgBuilder(out.diag);
    out.cfg = cfgBuilder.build(out.ir);
    return out;
}

void testRepresentativePointerProgram() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const std::string source =
        "int main() {\n"
        "    int a = 10;\n"
        "    int b = 20;\n"
        "    int* p = &a;\n"
        "    int* q = p;\n"
        "    *q = b + 5;\n"
        "    int c = *p;\n"
        "    return c;\n"
        "}\n";

    const FullCfgPipeline pipe = runPipeline(source, "rep.cpp");
    CHECK(pipe.ir.success());
    CHECK(pipe.tac.success());
    CHECK(pipe.cfg.success());
    CHECK(!pipe.diag.hasErrors());

    const IRFunction* irMain = pipe.ir.program->mainFunction();
    const ControlFlowGraph* cfgMain = pipe.cfg.mainGraph();
    CHECK(irMain != nullptr);
    CHECK(cfgMain != nullptr);
    CHECK(cfgMain->blockCount() == 3);
    CHECK(cfgMain->normalBlockCount() == 1);
    CHECK(cfgMain->edgeCount() == 2);
    CHECK(cfgMain->reachableBlockCount() == 3);

    const BasicBlock* normal = cfgMain->findBlock(cfgMain->entryBlock()->successors.front());
    CHECK(normal != nullptr);
    CHECK(normal->instructionCount() == irMain->instructions.size());
    for (std::size_t i = 0; i < irMain->instructions.size(); ++i) {
        CHECK(cfgMain->findBlockForProgramPoint(i) == normal->id);
        CHECK(cfgMain->findBlockForInstruction(irMain->instructions[i].id) == normal->id);
    }

    const std::string text = formatCfgProgram(pipe.cfg, pipe.ir.program.get(), &pipe.tac);
    const std::string dot = formatCfgDot(*cfgMain, irMain, &pipe.tac);
    CHECK(text.find("CFG function main") != std::string::npos);
    CHECK(text.find("EntryTransfer") != std::string::npos);
    CHECK(text.find("ReturnToExit") != std::string::npos);
    CHECK(text.find("p = &a") != std::string::npos);
    CHECK(dot.find("digraph \"cfg_main\"") != std::string::npos);
    CHECK(dot.find("shape=Mdiamond") != std::string::npos);
    CHECK(dot.find("shape=Msquare") != std::string::npos);

    std::cout << "--- Representative CFG ---\n" << text << '\n';
}

void testNestedScopesAndImplicitReturn() {
    ++gCasesRun;
    const std::string source =
        "int main() {\n"
        "    int x = 1;\n"
        "    {\n"
        "        int x = 2;\n"
        "        int* p = &x;\n"
        "        *p = x + 3;\n"
        "    }\n"
        "}\n";

    const FullCfgPipeline pipe = runPipeline(source, "scopes.cpp");
    CHECK(pipe.cfg.success());
    const auto* cfgMain = pipe.cfg.mainGraph();
    CHECK(cfgMain != nullptr);
    CHECK(cfgMain->blockCount() == 3);
    CHECK(cfgMain->unreachableBlockCount() == 0);
}

void testPostReturnUnreachableBlockEndToEnd() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const std::string source =
        "int main() {\n"
        "    int a = 10;\n"
        "    return a;\n"
        "    a = 20;\n"
        "}\n";

    const FullCfgPipeline pipe = runPipeline(source, "dead.cpp");
    CHECK(pipe.ir.success());
    CHECK(pipe.cfg.success());
    const IRFunction* irMain = pipe.ir.program->mainFunction();
    const ControlFlowGraph* cfgMain = pipe.cfg.mainGraph();
    CHECK(irMain != nullptr);
    CHECK(cfgMain != nullptr);
    CHECK(irMain->instructions.size() == 3);
    CHECK(cfgMain->blockCount() == 4);
    CHECK(cfgMain->normalBlockCount() == 2);
    CHECK(cfgMain->reachableBlockCount() == 3);
    CHECK(cfgMain->unreachableBlockCount() == 1);

    const BasicBlockId liveBlock = cfgMain->findBlockForProgramPoint(0);
    const BasicBlockId deadBlock = cfgMain->findBlockForProgramPoint(2);
    CHECK(liveBlock != deadBlock);
    CHECK(cfgMain->isReachable(liveBlock));
    CHECK(!cfgMain->isReachable(deadBlock));

    const std::string text = formatCfg(*cfgMain, irMain, &pipe.tac);
    const std::string dot = formatCfgDot(*cfgMain, irMain, &pipe.tac);
    CHECK(text.find("UNREACHABLE") != std::string::npos);
    CHECK(text.find("a = 20") != std::string::npos);
    CHECK(dot.find("style=dashed, color=gray") != std::string::npos);

    std::cout << "--- Post-Return Unreachable DOT ---\n" << dot << '\n';
}

void testDeterminismAndFrontendFailurePropagation() {
    ++gCasesRun;
    using namespace rkcc::alias;

    const std::string validSource =
        "int main() {\n"
        "    int x = 5;\n"
        "    return x;\n"
        "    x = 9;\n"
        "}\n";
    const FullCfgPipeline run1 = runPipeline(validSource, "det.cpp");
    const FullCfgPipeline run2 = runPipeline(validSource, "det.cpp");
    CHECK(formatCfgProgram(run1.cfg, run1.ir.program.get(), &run1.tac) ==
          formatCfgProgram(run2.cfg, run2.ir.program.get(), &run2.tac));
    CHECK(formatCfgDot(*run1.cfg.mainGraph(), run1.ir.program->mainFunction(), &run1.tac) ==
          formatCfgDot(*run2.cfg.mainGraph(), run2.ir.program->mainFunction(), &run2.tac));

    const FullCfgPipeline invalid = runPipeline("int main() { int* p = 5; return 0; }\n", "bad.cpp");
    CHECK(!invalid.ir.success());
    CHECK(!invalid.cfg.success());
    CHECK(invalid.cfg.graphs.empty());
    bool sawCfg001 = false;
    for (const Diagnostic& d : invalid.diag.diagnostics()) {
        if (d.code == "CFG-001" && d.phase == CompilerPhase::CFG) {
            sawCfg001 = true;
        }
    }
    CHECK(sawCfg001);
}

} // namespace

int main() {
    testRepresentativePointerProgram();
    testNestedScopesAndImplicitReturn();
    testPostReturnUnreachableBlockEndToEnd();
    testDeterminismAndFrontendFailurePropagation();

    if (gFailures != 0) {
        std::cerr << "cfg_integration_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "cfg_integration_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
