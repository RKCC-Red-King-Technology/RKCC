#include "semantic/symbol_table.h"

#include <iostream>
#include <string>

namespace {

int gFailures = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

rkcc::alias::SourceRange dummySpan(std::size_t line) {
    return rkcc::alias::SourceRange{
        {"sym.cpp", 0, line, 1},
        {"sym.cpp", 0, line, 5}
    };
}

} // namespace

int main() {
    using namespace rkcc::alias;

    SymbolTable table;

    // SYM-001, SYM-018: Initial empty state & safe underflow
    CHECK(table.scopeDepth() == 0);
    CHECK(table.currentScopeId() == kInvalidScopeId);
    CHECK(table.symbolCount() == 0);
    CHECK(!table.exitScope());
    CHECK(table.declare("x", SemanticType::makeInt(), dummySpan(1), false) == kInvalidSymbolId);

    // SYM-002..SYM-012: Enter outer scope, declare, lookup, duplicate rejection
    const ScopeId s1 = table.enterScope();
    CHECK(s1 == 1);
    CHECK(table.scopeDepth() == 1);
    CHECK(table.currentScopeId() == s1);

    const SymbolId idAOuter = table.declare("a", SemanticType::makeInt(), dummySpan(2), true);
    const SymbolId idP = table.declare("p", SemanticType::makeIntPointer(), dummySpan(3), true);
    CHECK(idAOuter == 1);
    CHECK(idP == 2);
    CHECK(table.symbolCount() == 2);

    // Duplicate in same scope rejected without allocating new ID or overwriting
    CHECK(table.declare("a", SemanticType::makeIntPointer(), dummySpan(4), false) == kInvalidSymbolId);
    CHECK(table.symbolCount() == 2);
    CHECK(table.lookupCurrentScope("a")->id == idAOuter);
    CHECK(table.lookupCurrentScope("a")->type == SemanticType::makeInt());
    CHECK(table.lookup("missing") == nullptr);

    // SYM-013..SYM-017: Nested scope shadowing, persistent metadata after exit, pointer stability
    const Symbol* outerAPtr = table.findById(idAOuter);
    {
        SymbolTable::ScopeGuard inner(table);
        CHECK(inner.scopeId() == 2);
        CHECK(table.scopeDepth() == 2);
        // Enclosing lookup sees p and outer a before inner a is declared
        CHECK(table.lookup("p")->id == idP);
        CHECK(table.lookup("a")->id == idAOuter);
        CHECK(table.lookupCurrentScope("p") == nullptr);

        const SymbolId idAInner = table.declare("a", SemanticType::makeInt(), dummySpan(6), true);
        const SymbolId idBInner = table.declare("b", SemanticType::makeInt(), dummySpan(7), false);
        CHECK(idAInner == 3);
        CHECK(idBInner == 4);
        CHECK(table.lookup("a")->id == idAInner);
        CHECK(table.lookup("b")->id == idBInner);
    }

    // Scope restored; inner 'b' invisible by name, yet persistent by SymbolId for IR
    CHECK(table.scopeDepth() == 1);
    CHECK(table.currentScopeId() == s1);
    CHECK(table.lookup("a")->id == idAOuter);
    CHECK(table.lookup("b") == nullptr);
    CHECK(table.findById(3) != nullptr && table.findById(3)->scopeId == 2);
    CHECK(table.findById(4) != nullptr && table.findById(4)->name == "b");
    CHECK(table.findById(idAOuter) == outerAPtr); // pointer-stable storage

    // SYM-019: Deterministic symbol enumeration in 1..N order
    CHECK(table.symbols().size() == 4);
    for (std::size_t i = 0; i < table.symbols().size(); ++i) {
        CHECK(table.symbols()[i]->id == i + 1);
    }

    // SYM-020: Clear resets state for isolated reuse
    table.clear();
    CHECK(table.symbolCount() == 0);
    CHECK(table.scopeDepth() == 0);
    CHECK(table.enterScope() == 1);
    CHECK(table.declare("z", SemanticType::makeInt(), dummySpan(1), false) == 1);

    if (gFailures != 0) {
        std::cerr << "symbol_table_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "symbol_table_test: all checks passed (20 cases)\n";
    return 0;
}
