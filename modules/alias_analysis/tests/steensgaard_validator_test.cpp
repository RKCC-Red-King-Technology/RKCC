#include "cfg/cfg_builder.h"
#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_generator.h"
#include "lexer/lexer.h"
#include "parser/parser.h"
#include "semantic/semantic_analyzer.h"
#include "source/source_manager.h"
#include "steensgaard/steensgaard_analysis.h"
#include "steensgaard/steensgaard_validator.h"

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

struct ValidPipeline {
    rkcc::alias::SourceManager sm;
    rkcc::alias::DiagnosticEngine diag;
    rkcc::alias::IRGenerationResult ir;
    rkcc::alias::CFGBuildResult cfg;
    rkcc::alias::SteensgaardAnalysisResult steensgaard;
};

ValidPipeline buildValid(const std::string& code) {
    ValidPipeline p;
    const rkcc::alias::SourceBuffer& buf = p.sm.loadFromString(code, "validator.cpp");
    rkcc::alias::Lexer lexer(buf, p.diag);
    const auto tokens = lexer.tokenize();
    rkcc::alias::Parser parser(tokens, p.diag);
    const auto parsed = parser.parse();
    rkcc::alias::SemanticAnalyzer sema(p.diag);
    const auto sem = sema.analyze(parsed);
    rkcc::alias::IRGenerator irGen(p.diag);
    p.ir = irGen.generate(parsed, sem);
    rkcc::alias::CFGBuilder cfgBuilder(p.diag);
    p.cfg = cfgBuilder.build(p.ir);
    rkcc::alias::SteensgaardAnalysis st(p.diag);
    p.steensgaard = st.analyze(*p.ir.program, p.cfg);
    return p;
}

bool hasCode(const rkcc::alias::DiagnosticEngine& diag, const std::string& code) {
    for (const auto& d : diag.diagnostics()) {
        if (d.code == code) {
            return true;
        }
    }
    return false;
}

void testValidFixturePasses() {
    ++gCasesRun;
    const auto p = buildValid(
        "int main() {\n"
        "    int a = 1; int b = 2;\n"
        "    int *p = &a; int *q = &b;\n"
        "    int *r = p; r = q;\n"
        "    return 0;\n"
        "}\n");
    CHECK(p.steensgaard.success());

    rkcc::alias::DiagnosticEngine vDiag;
    rkcc::alias::SteensgaardValidator validator(vDiag);
    CHECK(validator.validate(p.steensgaard, *p.ir.program, p.cfg));
    CHECK(!vDiag.hasErrors());
}

void testCorruptedStructuralAndNumberingErrors() {
    ++gCasesRun;
    // 1. Wrong function count -> STE-007
    {
        const auto p = buildValid("int main() { int a = 1; int *p = &a; return 0; }\n");
        auto bad = p.steensgaard;
        bad.functions.clear();
        rkcc::alias::DiagnosticEngine vDiag;
        rkcc::alias::SteensgaardValidator validator(vDiag);
        CHECK(!validator.validate(bad, *p.ir.program, p.cfg));
        CHECK(hasCode(vDiag, "STE-007"));
    }

    // 2. Non-canonical classId numbering -> STE-008
    {
        const auto p = buildValid("int main() { int a = 1; int *p = &a; return 0; }\n");
        auto bad = p.steensgaard;
        bad.functions[0].equivalenceClasses[0].classId = 99;
        rkcc::alias::DiagnosticEngine vDiag;
        rkcc::alias::SteensgaardValidator validator(vDiag);
        CHECK(!validator.validate(bad, *p.ir.program, p.cfg));
        CHECK(hasCode(vDiag, "STE-008"));
    }

    // 3. Duplicate concrete target across two classes -> STE-008
    {
        const auto p = buildValid(
            "int main() { int a = 1; int b = 2; int *p = &a; int *q = &b; return 0; }\n");
        auto bad = p.steensgaard;
        const auto targetFromClass1 = bad.functions[0].equivalenceClasses[0].concreteTargets[0];
        bad.functions[0].equivalenceClasses[1].concreteTargets.push_back(targetFromClass1);
        rkcc::alias::DiagnosticEngine vDiag;
        rkcc::alias::SteensgaardValidator validator(vDiag);
        CHECK(!validator.validate(bad, *p.ir.program, p.cfg));
        CHECK(hasCode(vDiag, "STE-008"));
    }
}

void testCorruptedReachabilityAndUnificationInvariants() {
    ++gCasesRun;
    // 1. Unreachable constraint -> STE-009
    {
        const auto p = buildValid("int main() { int a = 1; int *p = &a; return 0; int *q = &a; }\n");
        auto bad = p.steensgaard;
        auto& c = bad.functions[0].constraints[0];
        c.programPoint = 9999; // non-existent / unreachable program point
        rkcc::alias::DiagnosticEngine vDiag;
        rkcc::alias::SteensgaardValidator validator(vDiag);
        CHECK(!validator.validate(bad, *p.ir.program, p.cfg));
        CHECK(hasCode(vDiag, "STE-009"));
    }

    // 2. Expanded set mismatch against equivalence class concreteTargets -> STE-010
    {
        const auto p = buildValid(
            "int main() { int a = 1; int b = 2; int *p = &a; int *q = p; p = &b; return 0; }\n");
        auto bad = p.steensgaard;
        const auto firstPtr = bad.functions[0].equivalenceClasses[0].pointers[0];
        auto altered = bad.functions[0].functionWideState.pointerStateOrUndeclared(firstPtr);
        altered.locations.clear();
        bad.functions[0].functionWideState.assignState(firstPtr, altered);
        rkcc::alias::DiagnosticEngine vDiag;
        rkcc::alias::SteensgaardValidator validator(vDiag);
        CHECK(!validator.validate(bad, *p.ir.program, p.cfg));
        CHECK(hasCode(vDiag, "STE-010"));
    }

    // 3. Copy constraint endpoints placed in distinct classes -> STE-010
    {
        const auto p = buildValid(
            "int main() { int a = 1; int *p = &a; int *q = p; return 0; }\n");
        auto bad = p.steensgaard;
        const auto ptrP = bad.functions[0].equivalenceClasses[0].pointers[0];
        const auto ptrQ = bad.functions[0].equivalenceClasses[0].pointers[1];
        bad.functions[0].equivalenceClasses[0].pointers = {ptrP};
        rkcc::alias::EquivalenceClassInfo split;
        split.classId = 2;
        split.pointers = {ptrQ};
        bad.functions[0].equivalenceClasses.push_back(split);
        bad.functions[0].pointerToClassId[ptrQ] = 2;
        rkcc::alias::DiagnosticEngine vDiag;
        rkcc::alias::SteensgaardValidator validator(vDiag);
        CHECK(!validator.validate(bad, *p.ir.program, p.cfg));
        CHECK(hasCode(vDiag, "STE-010"));
    }
}

} // namespace

int main() {
    testValidFixturePasses();
    testCorruptedStructuralAndNumberingErrors();
    testCorruptedReachabilityAndUnificationInvariants();

    if (gFailures != 0) {
        std::cerr << "steensgaard_validator_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "steensgaard_validator_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
