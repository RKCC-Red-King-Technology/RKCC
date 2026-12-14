# Control Flow Graph Construction and Validation — RKCC Alias Analysis Engine

## 1. Purpose and Architectural Position

The Control Flow Graph (CFG) layer transforms validated linear Intermediate Representation (`IRProgram` / `IRFunction`) into a function-level basic-block graph suitable for reachability queries and future dataflow / points-to analysis passes (`FR-017`).

```mermaid
flowchart LR
    IR["Validated IRProgram"] --> TAC["TACFormatter"]
    IR --> CFGB["CFGBuilder"]
    CFGB --> CFG["ControlFlowGraph"]
    CFG --> CFGV["CFGValidator"]
    CFGV --> CFGP["CFGPrinter / DOT"]
    CFGV --> FUT["Future Points-To & Alias Passes"]
```

`CFGBuilder` consumes only structured `IRProgram` / `IRGenerationResult` objects. It never parses source text, AST printouts, structural IR text, or formatted TAC output.

---

## 2. Core Data Model (`src/cfg/`)

### 2.1 `BasicBlock` (`src/cfg/basic_block.h`)

- `BasicBlockId` (`std::uint32_t`) with `kInvalidBasicBlockId = 0`; valid IDs are allocated monotonically starting at `1` (`B1`, `B2`, ...).
- `BasicBlockKind`:
  - `Entry` — synthetic function entry node (`0` instructions, `0` predecessors).
  - `Normal` — maximal straight-line sequence of IR instructions containing at most one `Return` at the final position.
  - `Exit` — synthetic function exit node (`0` instructions, `0` successors).
- Instructions are referenced by `InstructionId` and `ProgramPoint` (never copied or raw-pointer-borrowed). Inspecting operand payloads requires pairing the CFG with its originating `const IRFunction&`.
- Each block stores `predecessors`, `successors`, `reachable`, and optional instruction `SourceRange`.

### 2.2 `CFGEdge` (`src/cfg/basic_block.h`)

- Directed edge `{from, to, kind}` where `CFGEdgeKind` is currently:
  - `EntryTransfer` (`Entry -> first Normal`, or `Entry -> Exit` for empty IR functions)
  - `Fallthrough` (`Normal -> next Normal`, or non-return final `Normal -> Exit`)
  - `ReturnToExit` (`Normal ending in Return -> Exit`)

### 2.3 `ControlFlowGraph` and `CFGBuildResult` (`src/cfg/control_flow_graph.h`, `src/cfg/cfg_result.h`)

- Value-owned per-function container storing deterministic vectors `blocks()` and `edges()` plus $O(1)$ lookup maps:
  - `findBlock(BasicBlockId)`
  - `findBlockForInstruction(InstructionId)`
  - `findBlockForProgramPoint(ProgramPoint)`
- `CFGBuildResult` collects per-function CFGs across an `IRProgram` with `findGraphForFunction(...)` and `mainGraph()`.

---

## 3. CFG Construction Algorithm (`CFGBuilder`)

For each `IRFunction`:
1. Validate input via `IRValidator` (rejects failed `IRGenerationResult` with `CFG-001` and invalid `IRProgram` with `CFG-002`).
2. Create synthetic `Entry` (`B1`).
3. Scan `function.instructions` linearly (`O(N)`): partition maximal straight-line slices, closing a block immediately after any `IROpcode::Return` or at `instructions.size()`.
4. Emit `Normal` blocks in original instruction order, populating `instructionIds`, `programPoints`, and lookup tables.
5. Create synthetic `Exit`.
6. Wire edges deterministically:
   - Empty instruction list: `Entry -> Exit` (`EntryTransfer`).
   - Otherwise: `Entry -> first Normal` (`EntryTransfer`); each `Normal` ending in `Return` gets `ReturnToExit` to `Exit`; non-return blocks fall through to the next `Normal` block (or `Exit` at the end of the function body).
7. Compute reachability via breadth-first search (`std::queue`) starting at `Entry` (`O(B + E)` time, `O(B)` space). Post-return instructions remain preserved inside reachable=`false` `Normal` blocks rather than being silently dropped.
8. Validate the finished `ControlFlowGraph` with `CFGValidator` before returning `ok = true`.

---

## 4. Invariants and Diagnostics (`CFGValidator`)

| Code | Phase | Meaning |
| --- | --- | --- |
| `CFG-001` | `CFG` | Cannot build CFG from failed `IRGenerationResult` |
| `CFG-002` | `CFG` | Input `IRProgram` failed `IRValidator` checks |
| `CFG-003` | `CFG` | Empty CFG function name or mismatch with `IRFunction::name` |
| `CFG-004` | `CFG` | Missing/duplicate `Entry` or `Exit` block, empty block list, or duplicate `BasicBlockId` |
| `CFG-005` | `CFG` | Invalid `BasicBlockId` (`0`), instructions inside synthetic `Entry`/`Exit`, or `instructionIds`/`programPoints` mismatch |
| `CFG-006` | `CFG` | Nonexistent edge endpoint, duplicate `(from, to)` edge, incoming edge to `Entry`, or outgoing edge from `Exit` |
| `CFG-007` | `CFG` | `predecessors`/`successors` duplicate entries or mismatch with `edges()` |
| `CFG-008` | `CFG` | Missing/duplicated IR instruction coverage, non-contiguous program points, or broken lookup map |
| `CFG-009` | `CFG` | `Return` before end of block, non-`Exit` edge out of `Return`, missing `ReturnToExit`, or invalid `EntryTransfer` source |
| `CFG-010` | `CFG` | Stale `BasicBlock::reachable` flag disagreeing with BFS from `Entry` |

---

## 5. Deterministic Formatting and DOT Export (`CFGPrinter`)

- `formatCfg` / `printCfg` / `formatCfgProgram`: emits deterministic block listings with predecessors, successors, reachability (`reachable` vs `UNREACHABLE`), `[#id @pp]` references, optional `TACFormattingResult` text, and edge table.
- `formatCfgDot` / `printCfgDot`: emits valid escaped Graphviz DOT (`Mdiamond` for `Entry`, `Msquare` for `Exit`, `box` for `Normal`, `style=dashed, color=gray` for unreachable blocks) with zero external Graphviz library dependencies.

---

## 6. Complexity and Tier-1 Limitations

- **Time Complexity:** `O(N + B + E)` for construction, BFS reachability, and validation, where $N$ is IR instruction count, $B$ is basic block count, and $E$ is edge count.
- **Space Complexity:** `O(N + B + E)` lightweight index/ID storage (no instruction duplication).
- **Tier-1 Scope Limitation:** Because the Tier-1 language and IR currently exclude `if`/`else`, `while`, `for`, `switch`, and call/jump opcodes, all reachable control flow is acyclic and straight-line except for post-return unreachable blocks. Adding `Branch` / `CondBranch` / loop edge kinds in future phases fits cleanly into `CFGEdgeKind`, `CFGBuilder`, and `CFGValidator` without replacing `ControlFlowGraph`.
