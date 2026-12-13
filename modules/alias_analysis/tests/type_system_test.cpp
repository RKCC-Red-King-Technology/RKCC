#include "semantic/type.h"

#include <iostream>

namespace {

int gFailures = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

} // namespace

int main() {
    using namespace rkcc::alias;

    // TYPE-001, TYPE-002, TYPE-003: Representation & equality
    const SemanticType intT = SemanticType::makeInt();
    const SemanticType ptrT = SemanticType::makeIntPointer();
    const SemanticType errT = SemanticType::makeError();

    CHECK(intT.isInt() && !intT.isPointer() && intT.isValid());
    CHECK(ptrT.isPointer() && !ptrT.isInt() && ptrT.isValid());
    CHECK(errT.isError() && !errT.isValid());
    CHECK(intT == SemanticType::makeInt());
    CHECK(ptrT == SemanticType::makeIntPointer());
    CHECK(intT != ptrT);

    // TYPE-004..006: Compatibility (no implicit int <-> int* or error)
    CHECK(intT.isAssignableFrom(intT));
    CHECK(ptrT.isAssignableFrom(ptrT));
    CHECK(!intT.isAssignableFrom(ptrT));
    CHECK(!ptrT.isAssignableFrom(intT));
    CHECK(!intT.isAssignableFrom(errT));
    CHECK(!errT.isAssignableFrom(intT));
    CHECK(!errT.isAssignableFrom(errT));

    // TYPE-007..010: Pointee, address-of, unsupported depth, error propagation
    CHECK(ptrT.pointeeType() == intT);
    CHECK(intT.pointeeType() == errT);
    CHECK(errT.pointeeType() == errT);
    CHECK(intT.addressOfType() == ptrT);
    CHECK(ptrT.addressOfType() == errT);
    CHECK(errT.addressOfType() == errT);

    // TYPE-011, TYPE-012: Formatting & SyntacticType conversion
    CHECK(toString(intT) == "int");
    CHECK(toString(ptrT) == "int*");
    CHECK(toString(errT) == "<error>");
    CHECK(toString(ValueCategory::LValue) == "LValue");
    CHECK(toString(ValueCategory::RValue) == "RValue");

    const SyntacticType synInt{BaseType::Int, 0, SourceRange{}};
    const SyntacticType synPtr{BaseType::Int, 1, SourceRange{}};
    const SyntacticType synDeep{BaseType::Int, 2, SourceRange{}};
    CHECK(SemanticType::fromSyntacticType(synInt) == intT);
    CHECK(SemanticType::fromSyntacticType(synPtr) == ptrT);
    CHECK(SemanticType::fromSyntacticType(synDeep) == errT);

    if (gFailures != 0) {
        std::cerr << "type_system_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "type_system_test: all checks passed (12 cases)\n";
    return 0;
}
