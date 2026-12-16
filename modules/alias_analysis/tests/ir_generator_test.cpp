#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "ir/ir_printer.h"
#include "ir/ir_validator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"

#include <filesystem>
#include <fstream>
#include <iostream>
#include <limits>
#include <memory>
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

struct IrPipelineOutput {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::ParseResult parseResult;
    rkcc::alias::SemanticResult semResult;
    rkcc::alias::IRGenerationResult irResult;
};

IrPipelineOutput lowerSource(const std::string& code, const std::string& file = "ir.cpp") {
    using namespace rkcc::alias;
    IrPipelineOutput out;
    const SourceBuffer& buf = out.sm.loadFromString(code, file);
    Lexer lexer(buf, out.diag);
    const auto tokens = lexer.tokenize();
    Parser parser(tokens, out.diag);
    out.parseResult = parser.parse();
    SemanticAnalyzer sem(out.diag);
    out.semResult = sem.analyze(out.parseResult);
    IRGenerator irGen(out.diag);
    out.irResult = irGen.generate(out.parseResult, out.semResult);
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

    // 1. Representative complete program via SourceManager::loadFromFile (Task 28, IR-G052..G053)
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

        const TempDirGuard tmp(std::filesystem::temp_directory_path() / "rkcc_aa_ir_e2e");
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
        SemanticAnalyzer sem(diag);
        auto semantic = sem.analyze(parsed);
        IRGenerator irGen(diag);
        auto ir = irGen.generate(parsed, semantic);

        CHECK(ir.success());
        CHECK(!diag.hasErrors());
        const IRFunction* fn = ir.program->mainFunction();
        CHECK(fn != nullptr && fn->instructions.size() == 11);
        if (fn != nullptr && fn->instructions.size() == 11) {
            const auto& ins = fn->instructions;
            CHECK(ins[0].opcode() == IROpcode::Assign && ins[0].asAssign()->value.value == 10);
            CHECK(ins[1].opcode() == IROpcode::Assign && ins[1].asAssign()->value.value == 20);
            CHECK(ins[2].opcode() == IROpcode::AddressOf &&
                  ins[2].asAddressOf()->destination.asSymbol()->id == 3 &&
                  ins[2].asAddressOf()->object.id == 1);
            CHECK(ins[3].opcode() == IROpcode::Copy &&
                  ins[3].asCopy()->destination.asSymbol()->id == 4 &&
                  ins[3].asCopy()->source.asSymbol()->id == 3);
            CHECK(ins[4].opcode() == IROpcode::AddressOf &&
                  ins[4].asAddressOf()->destination.asSymbol()->id == 5 &&
                  ins[4].asAddressOf()->object.id == 2);
            CHECK(ins[5].opcode() == IROpcode::Store &&
                  ins[5].asStore()->pointer.asSymbol()->id == 3 &&
                  ins[5].asStore()->value.asConstant()->value == 50);
            CHECK(ins[6].opcode() == IROpcode::Load &&
                  ins[6].asLoad()->destination.asTemporary()->id == 1 &&
                  ins[6].asLoad()->pointer.asSymbol()->id == 4);
            CHECK(ins[7].opcode() == IROpcode::Load &&
                  ins[7].asLoad()->destination.asTemporary()->id == 2 &&
                  ins[7].asLoad()->pointer.asSymbol()->id == 5);
            CHECK(ins[8].opcode() == IROpcode::BinaryOp &&
                  ins[8].asBinaryOp()->op == IRBinaryOperator::Add &&
                  ins[8].asBinaryOp()->destination.asTemporary()->id == 3);
            CHECK(ins[9].opcode() == IROpcode::Copy &&
                  ins[9].asCopy()->destination.asSymbol()->id == 6 &&
                  ins[9].asCopy()->source.asTemporary()->id == 3);
            CHECK(ins[10].opcode() == IROpcode::Return &&
                  ins[10].asReturn()->value.asConstant()->value == 0);
        }
        std::cout << "--- Representative Structural IR ---\n" << formatIrProgram(*ir.program);
    }

    // 2. Arithmetic precedence & parenthesization (IR-G023..G033, G038..G039)
    {
        ++gGroupsRun;
        auto prec = lowerSource(
            "int main() {\n"
            "  int a = 10;\n"
            "  int b = 20;\n"
            "  int c = a + b * 2;\n"
            "  int d = (a + b) * 2;\n"
            "  return c;\n"
            "}\n");
        CHECK(prec.irResult.success());
        const auto& ins = prec.irResult.program->mainFunction()->instructions;
        // c = a + b * 2 -> Mul(t1, b, 2), Add(t2, a, t1), Copy(c, t2)
        CHECK(ins[2].opcode() == IROpcode::BinaryOp && ins[2].asBinaryOp()->op == IRBinaryOperator::Mul);
        CHECK(ins[3].opcode() == IROpcode::BinaryOp && ins[3].asBinaryOp()->op == IRBinaryOperator::Add);
        CHECK(ins[4].opcode() == IROpcode::Copy && ins[4].asCopy()->destination.asSymbol()->id == 3);
        // d = (a + b) * 2 -> Add(t3, a, b), Mul(t4, t3, 2), Copy(d, t4)
        CHECK(ins[5].opcode() == IROpcode::BinaryOp && ins[5].asBinaryOp()->op == IRBinaryOperator::Add);
        CHECK(ins[6].opcode() == IROpcode::BinaryOp && ins[6].asBinaryOp()->op == IRBinaryOperator::Mul);
        CHECK(ins[7].opcode() == IROpcode::Copy && ins[7].asCopy()->destination.asSymbol()->id == 4);
    }

    // 3. Pointer reassignment & memory load/store ordering (IR-G008..G022)
    {
        ++gGroupsRun;
        auto reassign = lowerSource(
            "int main() {\n"
            "  int a = 10;\n"
            "  int b = 20;\n"
            "  int *p = &a;\n"
            "  p = &b;\n"
            "  return *p;\n"
            "}\n");
        CHECK(reassign.irResult.success());
        const auto& ins = reassign.irResult.program->mainFunction()->instructions;
        CHECK(ins.size() == 6);
        CHECK(ins[2].asAddressOf()->destination.asSymbol()->id == 3);
        CHECK(ins[3].asAddressOf()->destination.asSymbol()->id == 3);
        CHECK(ins[3].asAddressOf()->object.id == 2); // stable SymbolId 3 reassigned to SymbolId 2
        CHECK(ins[4].opcode() == IROpcode::Load && ins[4].asLoad()->pointer.asSymbol()->id == 3);
        CHECK(ins[5].opcode() == IROpcode::Return && ins[5].asReturn()->value.isTemporary());

        ++gGroupsRun;
        auto storeExpr = lowerSource(
            "int main() {\n"
            "  int a = 10;\n"
            "  int b = 20;\n"
            "  int *p = &a;\n"
            "  int *q = &b;\n"
            "  *p = *q + 5;\n"
            "  *p = *p + 1;\n"
            "  return *p;\n"
            "}\n");
        CHECK(storeExpr.irResult.success());
        const auto& sIns = storeExpr.irResult.program->mainFunction()->instructions;
        // *p = *q + 5 => Load(t1, q), BinaryOp(t2, Add, t1, 5), Store(p, t2)
        CHECK(sIns[4].opcode() == IROpcode::Load);
        CHECK(sIns[5].opcode() == IROpcode::BinaryOp);
        CHECK(sIns[6].opcode() == IROpcode::Store && sIns[6].asStore()->pointer.asSymbol()->id == 3);
        // *p = *p + 1 => Load(t3, p), BinaryOp(t4, Add, t3, 1), Store(p, t4)
        CHECK(sIns[7].opcode() == IROpcode::Load && sIns[7].asLoad()->pointer.asSymbol()->id == 3);
        CHECK(sIns[8].opcode() == IROpcode::BinaryOp);
        CHECK(sIns[9].opcode() == IROpcode::Store);
    }

    // 4. Uninitialized declarations, temp collision, unary ops, INT32_MIN, implicit return (IR-G002, G011, G028..G044)
    {
        ++gGroupsRun;
        auto uninit = lowerSource("int main() { int a; int *p; return 0; }");
        CHECK(uninit.irResult.success());
        const auto* fn = uninit.irResult.program->mainFunction();
        CHECK(fn->symbols.size() == 2);
        CHECK(fn->instructions.size() == 1); // only Return(0); no fabricated initializations
        CHECK(fn->scopeEvents.size() == 4); // ScopeEnter, VarDecl a, VarDecl p, ScopeExit

        ++gGroupsRun;
        auto collision = lowerSource("int main() { int t1 = 10; int t2 = 20; int c = t1 + t2; return c; }");
        CHECK(collision.irResult.success());
        const auto* cFn = collision.irResult.program->mainFunction();
        CHECK(cFn->findSymbol(1)->name == "t1");
        CHECK(cFn->instructions[2].asBinaryOp()->lhs.isSymbol()); // SymbolId(1), not TempId(1)
        CHECK(cFn->instructions[2].asBinaryOp()->destination.isTemporary()); // TempId(1)

        ++gGroupsRun;
        auto intMin = lowerSource(
            "int main() {\n"
            "  int a = -2147483648;\n"
            "  int b = -10;\n"
            "  int c = +a;\n"
            "  return a;\n"
            "}\n");
        CHECK(intMin.irResult.success());
        const auto& mIns = intMin.irResult.program->mainFunction()->instructions;
        CHECK(mIns[0].opcode() == IROpcode::Assign &&
              mIns[0].asAssign()->value.value == std::numeric_limits<std::int32_t>::min());
        CHECK(mIns[1].opcode() == IROpcode::UnaryOp && mIns[1].asUnaryOp()->op == IRUnaryOperator::Minus);
        CHECK(mIns[3].opcode() == IROpcode::UnaryOp && mIns[3].asUnaryOp()->op == IRUnaryOperator::Plus);

        // Implicit return 0 & statements after explicit return preserved
        ++gGroupsRun;
        auto implicitRet = lowerSource("int main() { int a = 5; }");
        CHECK(implicitRet.irResult.success());
        CHECK(implicitRet.irResult.program->mainFunction()->instructions.back().opcode() == IROpcode::Return);

        ++gGroupsRun;
        auto afterRet = lowerSource("int main() { return 0; int a = 1; }");
        CHECK(afterRet.irResult.success());
        CHECK(afterRet.irResult.program->mainFunction()->instructions.size() == 2);
    }

    // 5. Shadowing & nested-block lifetime boundaries (IR-G045..G050)
    {
        ++gGroupsRun;
        auto lifetime = lowerSource(
            "int main() {\n"
            "  int *p;\n"
            "  {\n"
            "    int a = 10;\n"
            "    p = &a;\n"
            "  }\n"
            "  int x = *p;\n"
            "  return x;\n"
            "}\n");
        CHECK(lifetime.irResult.success());
        const auto* fn = lifetime.irResult.program->mainFunction();
        CHECK(fn->symbols.size() == 3);
        CHECK(fn->findSymbol(2)->scopeId == 2);
        // ScopeEnter(1)@0, VarDecl(1)@0, ScopeEnter(2)@0, VarDecl(2)@0, ScopeExit(2)@2, VarDecl(3)@2, ScopeExit(1)@5
        bool sawInnerExitBeforeLoad = false;
        for (const auto& ev : fn->scopeEvents) {
            if (ev.kind == IRScopeEventKind::ScopeExit && ev.scopeId == 2 && ev.instructionIndex == 2) {
                sawInnerExitBeforeLoad = true;
            }
        }
        CHECK(sawInnerExitBeforeLoad);
    }

    // 6. Negative pipeline tests, determinism, self-contained lifetime, deep chain (IR-G054..G063)
    {
        const char* invalidInputs[] = {
            "int main() { int *p = 20; return 0; }",
            "int main() { int a = 10; int b = *a; return 0; }",
            "int main() { int a = unknown; return 0; }",
            "int main() { int a = 10 return 0; }",
            "int main() { int a = 10 @; return 0; }"
        };
        for (const char* src : invalidInputs) {
            ++gGroupsRun;
            auto bad = lowerSource(src);
            CHECK(!bad.irResult.success());
            CHECK(bad.irResult.program == nullptr);
            CHECK(bad.diag.hasErrors());
        }

        // Self-contained lifetime: destroy AST & SemanticResult, IRProgram remains completely usable
        ++gGroupsRun;
        std::unique_ptr<IRProgram> detached;
        std::string firstPrint;
        {
            auto tmp = lowerSource("int main() { int a = 1; int *p = &a; *p = 2; return *p; }");
            CHECK(tmp.irResult.success());
            firstPrint = formatIrProgram(*tmp.irResult.program);
            detached = std::move(tmp.irResult.program);
        }
        CHECK(detached != nullptr);
        CHECK(formatIrProgram(*detached) == firstPrint);

        // Deep left-associative binary chain (500 additions)
        ++gGroupsRun;
        std::string deep = "int main() { int a = 1; int s = a";
        for (int i = 0; i < 500; ++i) {
            deep += " + 1";
        }
        deep += "; return s; }";
        auto deepOut = lowerSource(deep);
        CHECK(deepOut.irResult.success());
    }

    if (gFailures != 0) {
        std::cerr << "ir_generator_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "ir_generator_test: all checks passed (" << gGroupsRun << " test groups)\n";
    return 0;
}
