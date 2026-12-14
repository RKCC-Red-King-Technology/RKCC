#include "cfg/basic_block.h"
#include "cfg/cfg_result.h"
#include "cfg/control_flow_graph.h"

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

void testEnumStringsAndDefaults() {
    ++gCasesRun;
    using namespace rkcc::alias;

    CHECK(std::string(toString(BasicBlockKind::Entry)) == "Entry");
    CHECK(std::string(toString(BasicBlockKind::Normal)) == "Normal");
    CHECK(std::string(toString(BasicBlockKind::Exit)) == "Exit");

    CHECK(std::string(toString(CFGEdgeKind::EntryTransfer)) == "EntryTransfer");
    CHECK(std::string(toString(CFGEdgeKind::Fallthrough)) == "Fallthrough");
    CHECK(std::string(toString(CFGEdgeKind::ReturnToExit)) == "ReturnToExit");

    BasicBlock entry;
    entry.kind = BasicBlockKind::Entry;
    CHECK(entry.isSynthetic());
    CHECK(entry.empty());
    CHECK(entry.instructionCount() == 0);

    BasicBlock normal;
    normal.kind = BasicBlockKind::Normal;
    normal.instructionIds.push_back(1);
    CHECK(!normal.isSynthetic());
    CHECK(!normal.empty());
    CHECK(normal.instructionCount() == 1);

    CFGEdge e1{1, 2, CFGEdgeKind::EntryTransfer};
    CFGEdge e2{1, 2, CFGEdgeKind::EntryTransfer};
    CFGEdge e3{2, 3, CFGEdgeKind::ReturnToExit};
    CHECK(e1 == e2);
    CHECK(e1 != e3);
}

void testGraphBlockAndEdgeOperations() {
    ++gCasesRun;
    using namespace rkcc::alias;

    ControlFlowGraph cfg("main");
    CHECK(cfg.functionName() == "main");

    const BasicBlockId bEntry = cfg.addBlock(BasicBlockKind::Entry);
    const BasicBlockId bBody = cfg.addBlock(BasicBlockKind::Normal);
    const BasicBlockId bExit = cfg.addBlock(BasicBlockKind::Exit);

    CHECK(bEntry == 1);
    CHECK(bBody == 2);
    CHECK(bExit == 3);
    CHECK(cfg.entryBlockId() == bEntry);
    CHECK(cfg.exitBlockId() == bExit);
    CHECK(cfg.entryBlock() != nullptr);
    CHECK(cfg.exitBlock() != nullptr);
    CHECK(cfg.blockCount() == 3);
    CHECK(cfg.normalBlockCount() == 1);

    CHECK(cfg.addEdge(bEntry, bBody, CFGEdgeKind::EntryTransfer));
    CHECK(cfg.addEdge(bBody, bExit, CFGEdgeKind::ReturnToExit));
    CHECK(!cfg.addEdge(bEntry, bBody, CFGEdgeKind::Fallthrough)); // duplicate pair
    CHECK(!cfg.addEdge(bEntry, 999, CFGEdgeKind::Fallthrough));   // nonexistent target
    CHECK(!cfg.addEdge(kInvalidBasicBlockId, bBody, CFGEdgeKind::Fallthrough));
    CHECK(cfg.edgeCount() == 2);

    CHECK(cfg.predecessors(bEntry).empty());
    CHECK(cfg.successors(bEntry).size() == 1);
    CHECK(cfg.successors(bEntry).front() == bBody);
    CHECK(cfg.predecessors(bBody).size() == 1);
    CHECK(cfg.predecessors(bBody).front() == bEntry);
    CHECK(cfg.predecessors(bExit).size() == 1);
    CHECK(cfg.predecessors(bExit).front() == bBody);
    CHECK(cfg.successors(bExit).empty());
    CHECK(cfg.predecessors(999).empty());
}

void testMappingsReachabilityAndExplicitBlocks() {
    ++gCasesRun;
    using namespace rkcc::alias;

    ControlFlowGraph cfg("helper");
    const BasicBlockId entryId = cfg.addBlock(BasicBlockKind::Entry);
    const BasicBlockId normalId = cfg.addBlock(BasicBlockKind::Normal);
    const BasicBlockId exitId = cfg.addBlock(BasicBlockKind::Exit);

    BasicBlock* normal = cfg.findBlock(normalId);
    CHECK(normal != nullptr);
    normal->instructionIds = {10, 11};
    normal->programPoints = {0, 1};
    cfg.mapInstruction(10, 0, normalId);
    cfg.mapInstruction(11, 1, normalId);

    CHECK(cfg.findBlockForInstruction(10) == normalId);
    CHECK(cfg.findBlockForInstruction(11) == normalId);
    CHECK(cfg.findBlockForInstruction(999) == kInvalidBasicBlockId);
    CHECK(cfg.findBlockForProgramPoint(0) == normalId);
    CHECK(cfg.findBlockForProgramPoint(1) == normalId);
    CHECK(cfg.findBlockForProgramPoint(5) == kInvalidBasicBlockId);

    cfg.findBlock(entryId)->reachable = true;
    normal->reachable = true;
    cfg.findBlock(exitId)->reachable = false;

    CHECK(cfg.isReachable(entryId));
    CHECK(cfg.isReachable(normalId));
    CHECK(!cfg.isReachable(exitId));
    CHECK(!cfg.isReachable(999));
    CHECK(cfg.reachableBlockCount() == 2);
    CHECK(cfg.unreachableBlockCount() == 1);
    CHECK(cfg.reachableBlockIds().size() == 2);
    CHECK(cfg.unreachableBlockIds().size() == 1);

    BasicBlock dead;
    dead.id = 10;
    dead.kind = BasicBlockKind::Normal;
    dead.instructionIds = {12};
    dead.programPoints = {2};
    CHECK(cfg.addExplicitBlock(dead));
    CHECK(!cfg.addExplicitBlock(dead)); // duplicate ID rejected
    cfg.rebuildIndexMaps();
    CHECK(cfg.findBlockForInstruction(12) == 10);
    CHECK(cfg.findBlockForProgramPoint(2) == 10);
    CHECK(cfg.addBlock(BasicBlockKind::Normal) == 11);
}

void testBuildResultQueries() {
    ++gCasesRun;
    using namespace rkcc::alias;

    CFGBuildResult res;
    CHECK(!res.success());
    CHECK(res.mainGraph() == nullptr);

    res.graphs.emplace_back("helper");
    res.graphs.emplace_back("main");
    res.ok = true;

    CHECK(res.success());
    CHECK(res.findGraphForFunction("helper") != nullptr);
    CHECK(res.mainGraph() != nullptr);
    CHECK(res.mainGraph()->functionName() == "main");
    CHECK(res.findGraphForFunction("missing") == nullptr);
}

} // namespace

int main() {
    testEnumStringsAndDefaults();
    testGraphBlockAndEdgeOperations();
    testMappingsReachabilityAndExplicitBlocks();
    testBuildResultQueries();

    if (gFailures != 0) {
        std::cerr << "cfg_model_test FAILED (" << gFailures << " failures)\n";
        return 1;
    }
    std::cout << "cfg_model_test PASSED (" << gCasesRun << " cases)\n";
    return 0;
}
