#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_builder.h"
#include "tac/tac_formatter.h"

#include <iostream>
#include <limits>
#include <string>
#include <utility>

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

rkcc::alias::SourceRange span(std::size_t line) {
    return rkcc::alias::SourceRange{
        {"tac_u.cpp", 0, line, 1},
        {"tac_u.cpp", 0, line, 10}
    };
}

} // namespace

int main() {
    using namespace rkcc::alias;

    // 1. Naming collisions & shadowed symbols (TAC-U009..U016)
    {
        ++gCasesRun;
        IRFunction fn;
        fn.name = "main";
        fn.returnType = SemanticType::makeInt();
        fn.symbols = {
            IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, span(1), true},
            IRSymbolInfo{2, "a_s2", SemanticType::makeInt(), 1, span(2), true},
            IRSymbolInfo{3, "a", SemanticType::makeInt(), 2, span(3), true},   // collides with a_s2!
            IRSymbolInfo{4, "t1", SemanticType::makeInt(), 1, span(4), true},
            IRSymbolInfo{5, "_t1", SemanticType::makeInt(), 1, span(5), true}
        };
        fn.temporaries = {
            IRTempInfo{1, SemanticType::makeInt(), span(6)},
            IRTempInfo{2, SemanticType::makeInt(), span(7)}
        };

        DiagnosticEngine diag;
        TACNamingTable naming;
        CHECK(TACNamingResolver::build(fn, diag, naming));
        CHECK(!diag.hasErrors());
        CHECK(*naming.findSymbolName(1) == "a");
        CHECK(*naming.findSymbolName(2) == "a_s2");
        CHECK(*naming.findSymbolName(3) == "a_s2_1"); // no collision with explicit a_s2!
        CHECK(*naming.findSymbolName(4) == "t1");
        CHECK(*naming.findSymbolName(5) == "_t1");
        CHECK(*naming.findTempName(1) == "_t1_1"); // avoids both t1 and _t1!
        CHECK(*naming.findTempName(2) == "t2");
    }

    // 2. All 8 instruction kinds, constants (0, -10, INT32_MIN, INT32_MAX), unary neg constant (TAC-U001..U049)
    {
        ++gCasesRun;
        IRBuilder b("main", SemanticType::makeInt());
        b.setSymbols({
            IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, span(1), true},
            IRSymbolInfo{2, "p", SemanticType::makeIntPointer(), 1, span(2), true},
            IRSymbolInfo{3, "q", SemanticType::makeIntPointer(), 1, span(3), true},
            IRSymbolInfo{4, "uninit", SemanticType::makeInt(), 1, span(4), false}
        });
        b.setCurrentScope(1);
        b.recordScopeEnter(1, span(1));
        b.recordVariableDeclared(1, 1, span(1));
        b.recordVariableDeclared(4, 1, span(4));

        const IROperand symA = IROperand::makeSymbol(1, SemanticType::makeInt());
        const IROperand symP = IROperand::makeSymbol(2, SemanticType::makeIntPointer());
        const IROperand symQ = IROperand::makeSymbol(3, SemanticType::makeIntPointer());

        b.emitAssign(symA, std::numeric_limits<std::int32_t>::min(), span(1));
        b.emitAssign(symA, std::numeric_limits<std::int32_t>::max(), span(2));
        b.emitAddressOf(symP, IRSymbolRef{1, SemanticType::makeInt()}, span(3));
        b.emitCopy(symQ, symP, span(4));
        const IROperand t1 = b.createTemporary(SemanticType::makeInt(), span(5));
        b.emitLoad(t1, symQ, span(5));
        b.emitStore(symP, IROperand::makeConstant(0), span(6));
        b.emitStore(symP, symA, span(7));
        b.emitStore(symP, t1, span(8));
        const IROperand t2 = b.createTemporary(SemanticType::makeInt(), span(9));
        b.emitUnaryOp(t2, IRUnaryOperator::Plus, symA, span(9));
        const IROperand t3 = b.createTemporary(SemanticType::makeInt(), span(10));
        b.emitUnaryOp(t3, IRUnaryOperator::Minus, IROperand::makeConstant(-5), span(10));
        const IROperand t4 = b.createTemporary(SemanticType::makeInt(), span(11));
        b.emitBinaryOp(t4, IRBinaryOperator::Sub, t2, t3, span(11));
        const IROperand t5 = b.createTemporary(SemanticType::makeInt(), span(12));
        b.emitBinaryOp(t5, IRBinaryOperator::Mul, t4, IROperand::makeConstant(2), span(12));
        const IROperand t6 = b.createTemporary(SemanticType::makeInt(), span(13));
        b.emitBinaryOp(t6, IRBinaryOperator::Div, t5, IROperand::makeConstant(3), span(13));
        const IROperand t7 = b.createTemporary(SemanticType::makeInt(), span(14));
        b.emitBinaryOp(t7, IRBinaryOperator::Mod, t6, IROperand::makeConstant(4), span(14));
        b.emitReturn(t7, span(15));
        b.recordScopeExit(1, span(16));

        IRProgram prog;
        prog.functions.push_back(std::move(b).build());

        DiagnosticEngine diag;
        TACFormatter formatter(diag);
        const TACFormattingResult res1 = formatter.format(prog);
        const TACFormattingResult res2 = formatter.format(prog);
        CHECK(res1.success());
        CHECK(!diag.hasErrors());
        CHECK(res1.formatText() == res2.formatText());
        CHECK(res1.lines.size() == 15); // scope events & uninitialized decls excluded from TAC lines
        CHECK(res1.lines[0].text == "a = -2147483648");
        CHECK(res1.lines[1].text == "a = 2147483647");
        CHECK(res1.lines[2].text == "p = &a");
        CHECK(res1.lines[3].text == "q = p");
        CHECK(res1.lines[4].text == "t1 = *q");
        CHECK(res1.lines[5].text == "*p = 0");
        CHECK(res1.lines[6].text == "*p = a");
        CHECK(res1.lines[7].text == "*p = t1");
        CHECK(res1.lines[8].text == "t2 = +a");
        CHECK(res1.lines[9].text == "t3 = -(-5)");
        CHECK(res1.lines[10].text == "t4 = t2 - t3");
        CHECK(res1.lines[11].text == "t5 = t4 * 2");
        CHECK(res1.lines[12].text == "t6 = t5 / 3");
        CHECK(res1.lines[13].text == "t7 = t6 % 4");
        CHECK(res1.lines[14].text == "return t7");

        // Metadata mapping preserved
        const TACLine* line5 = res1.findLineForInstruction(5);
        CHECK(line5 != nullptr && line5->instructionId == 5 && line5->programPoint == 4);
        CHECK(line5->sourceRange.begin.line == 5 && line5->scopeId == 1);
    }

    // 3. Invalid IR & missing metadata rejected cleanly (TAC-U050..U052)
    {
        ++gCasesRun;
        DiagnosticEngine diag;
        TACFormatter formatter(diag);

        IRProgram emptyProg;
        const TACFormattingResult emptyRes = formatter.format(emptyProg);
        CHECK(!emptyRes.success());
        CHECK(emptyRes.lines.empty());
        CHECK(diag.hasErrors());

        ++gCasesRun;
        DiagnosticEngine diag2;
        TACFormatter formatter2(diag2);
        IRGenerationResult failedIr{nullptr, false};
        const TACFormattingResult failedRes = formatter2.format(failedIr);
        CHECK(!failedRes.success());
        CHECK(diag2.hasErrors());
    }

    if (gFailures != 0) {
        std::cerr << "tac_formatter_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "tac_formatter_test: all checks passed (" << gCasesRun << " test groups)\n";
    return 0;
}
