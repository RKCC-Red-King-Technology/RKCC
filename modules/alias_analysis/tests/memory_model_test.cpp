#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"
#include "memory/abstract_memory_model.h"
#include "memory/abstract_object.h"
#include "memory/memory_location.h"
#include "memory/memory_model_builder.h"

#include <iostream>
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

void testObjectKindsAndManualModel() {
    ++gCasesRun;
    using namespace rkcc::alias;

    CHECK(kInvalidMemoryLocationId == 0);
    CHECK(std::string(toString(ObjectKind::StackScalar)) == "StackScalar");
    CHECK(std::string(toString(ObjectKind::StackPointer)) == "StackPointer");
    CHECK(std::string(toString(ObjectKind::Unknown)) == "Unknown");
    CHECK(std::string(toString(ObjectKind::Null)) == "Null");

    AbstractMemoryModel model;
    CHECK(model.empty());
    CHECK(!model.isValidLocation(kInvalidMemoryLocationId));

    const MemoryLocationId locA = model.registerObject(1,
                                                       "a",
                                                       SemanticType::makeInt(),
                                                       1,
                                                       "main",
                                                       SourceRange{},
                                                       ObjectKind::StackScalar,
                                                       false,
                                                       true);
    const MemoryLocationId locP = model.registerObject(2,
                                                       "p",
                                                       SemanticType::makeIntPointer(),
                                                       1,
                                                       "main",
                                                       SourceRange{},
                                                       ObjectKind::StackPointer,
                                                       false,
                                                       true);
    CHECK(locA == 1);
    CHECK(locP == 2);
    CHECK(model.registerObject(1, "a", SemanticType::makeInt(), 1, "main", SourceRange{}, ObjectKind::StackScalar) == locA);
    CHECK(model.size() == 2);
    CHECK(model.findLocationBySymbol(1) == locA);
    CHECK(model.findLocationBySymbol(2) == locP);
    CHECK(model.findLocationBySymbol(99) == kInvalidMemoryLocationId);
    CHECK(model.findLocationBySymbol(kInvalidSymbolId) == kInvalidMemoryLocationId);
    CHECK(model.findObject(locA) != nullptr);
    CHECK(!model.findObject(locA)->isPointerStorage());
    CHECK(model.findObject(locP) != nullptr);
    CHECK(model.findObject(locP)->isPointerStorage());
    CHECK(model.findObject(999) == nullptr);

    const MemoryLocationId unk = model.ensureUnknownObject("main");
    CHECK(unk == 3);
    CHECK(model.unknownLocationId() == unk);
    CHECK(model.findObject(unk)->isSentinel());
    CHECK(model.findObject(unk)->isSummary);
    CHECK(model.ensureUnknownObject("main") == unk);

    AbstractMemoryModel copied = model;
    AbstractMemoryModel moved = std::move(copied);
    CHECK(moved.size() == 3);
    CHECK(moved.findLocationBySymbol(1) == locA);
    CHECK(moved.findObject(locP)->name == "p");
}

void testExplicitAdditionAndBuilderDeterminism() {
    ++gCasesRun;
    using namespace rkcc::alias;

    AbstractMemoryModel m;
    AbstractObject invalid;
    CHECK(!m.addExplicitObject(invalid));

    AbstractObject custom;
    custom.id = 5;
    custom.symbolId = 42;
    custom.name = "z";
    custom.type = SemanticType::makeInt();
    custom.scopeId = 1;
    custom.functionName = "main";
    CHECK(m.addExplicitObject(custom));
    CHECK(!m.addExplicitObject(custom)); // duplicate id/symbol rejected
    m.rebuildIndexMaps();
    CHECK(m.findLocationBySymbol(42) == 5);
    CHECK(m.registerObject(43, "w", SemanticType::makeInt(), 1, "main", SourceRange{}, ObjectKind::StackScalar) == 6);

    IRFunction fn;
    fn.name = "main";
    fn.returnType = SemanticType::makeInt();
    // Insert out of SymbolId order to verify builder deterministic sorting.
    fn.symbols.push_back(IRSymbolInfo{3, "a", SemanticType::makeInt(), 2, SourceRange{}, true});
    fn.symbols.push_back(IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, SourceRange{}, true});
    fn.symbols.push_back(IRSymbolInfo{2, "p", SemanticType::makeIntPointer(), 1, SourceRange{}, false});

    DiagnosticEngine diag;
    MemoryModelBuilder builder(diag);
    AbstractMemoryModel built;
    CHECK(builder.buildForFunction(fn, built));
    CHECK(!diag.hasErrors());
    CHECK(built.size() == 3);
    // SymbolId=1 -> L1, SymbolId=2 -> L2, SymbolId=3 (shadowed inner 'a') -> L3
    CHECK(built.findLocationBySymbol(1) == 1);
    CHECK(built.findLocationBySymbol(2) == 2);
    CHECK(built.findLocationBySymbol(3) == 3);
    CHECK(built.findObjectBySymbol(1)->scopeId == 1);
    CHECK(built.findObjectBySymbol(3)->scopeId == 2);
}

void testBuilderErrorDiagnostics() {
    ++gCasesRun;
    using namespace rkcc::alias;

    {
        IRFunction fn;
        DiagnosticEngine diag;
        MemoryModelBuilder builder(diag);
        AbstractMemoryModel out;
        CHECK(!builder.buildForFunction(fn, out));
        CHECK(diag.diagnostics().back().code == "MEM-001");
    }

    {
        IRFunction fn;
        fn.name = "main";
        fn.symbols.push_back(IRSymbolInfo{kInvalidSymbolId, "bad", SemanticType::makeInt(), 1, SourceRange{}, false});
        DiagnosticEngine diag;
        MemoryModelBuilder builder(diag);
        AbstractMemoryModel out;
        CHECK(!builder.buildForFunction(fn, out));
        CHECK(diag.diagnostics().back().code == "MEM-002");
    }

    {
        IRFunction fn;
        fn.name = "main";
        fn.symbols.push_back(IRSymbolInfo{1, "a", SemanticType::makeInt(), 1, SourceRange{}, false});
        fn.symbols.push_back(IRSymbolInfo{1, "b", SemanticType::makeInt(), 1, SourceRange{}, false});
        DiagnosticEngine diag;
        MemoryModelBuilder builder(diag);
        AbstractMemoryModel out;
        CHECK(!builder.buildForFunction(fn, out));
        CHECK(diag.diagnostics().back().code == "MEM-003");
    }

    {
        IRFunction fn;
        fn.name = "main";
        fn.symbols.push_back(IRSymbolInfo{1, "a", SemanticType::makeError(), 1, SourceRange{}, false});
        DiagnosticEngine diag;
        MemoryModelBuilder builder(diag);
        AbstractMemoryModel out;
        CHECK(!builder.buildForFunction(fn, out));
        CHECK(diag.diagnostics().back().code == "MEM-004");
    }
}

} // namespace

int main() {
    testObjectKindsAndManualModel();
    testExplicitAdditionAndBuilderDeterminism();
    testBuilderErrorDiagnostics();

    if (gFailures != 0) {
        std::cerr << "memory_model_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "memory_model_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
