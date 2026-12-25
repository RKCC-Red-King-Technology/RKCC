# Typed TAC, Graph Generation, and IR Optimization Architecture

## 1. Pipeline Architecture

```text
Java Source
  -> Lexer -> ListTokenStream
  -> Parser (TypeRegistry) -> CompilationUnit AST
  -> AstSemanticAdapter -> SemanticNode -> SemanticAnalyzer (TypedAst)
  -> AstToTacGenerator -> TacProgram (unoptimized, validated by TacValidator)
  -> ControlFlowGraphBuilder + DependencyGraphBuilder + CallGraphBuilder
  -> [Optional -O1] TacOptimizer (folding, prop, copy, CSE, strength reduction, DCE)
  -> Assembly Generation:
       - Default (-O0): legacy X86AssemblyGenerator (AST-to-NASM)
       - --tac-codegen or -O1: TacAssemblyGenerator (+ PeepholeOptimizer at -O1)
```

## 2. Typed TAC Representation (`rkcc.compiler.ir`)

- **Immutable IR Models:** `TacProgram`, `TacBasicBlock`, `TacInstruction`, `TacOperand` (`ConstantOperand`, `TempOperand`, `VariableOperand`, `LabelOperand`), `TacOpcode`, `TacMetadata`.
- **Compilation-Local State:** `AstToTacGenerator` allocates deterministic temporaries (`t0`, `t1`, ...) per `Session` with zero static mutable state across compilations.
- **Validation & Formatting:** `TacValidator` checks undefined temporaries (`IR002`), type/opcode mismatches (`IR003`), duplicate labels and bad branch targets (`IR004`), and malformed destinations/operands (`IR001`). `TacFormatter` formats readable TAC dumps (`--tac`).

## 3. Graph Infrastructure (`rkcc.compiler.graph`)

- **Dependency Graph (`DependencyGraphBuilder`):** Tracks reaching definitions and active readers in `O(N)` time for straight-line programs (and iterative reaching definitions for multi-block IR), emitting `RAW`, `WAR`, and `WAW` edges across reassignments and temporaries.
- **Control Flow Graph (`ControlFlowGraphBuilder`):** Emits `ENTRY`, basic blocks (`B0`, ...), and `EXIT` with `FALLTHROUGH`, `UNCONDITIONAL`, `CONDITIONAL_TRUE`, `CONDITIONAL_FALSE`, and `BACK_EDGE` tracking. Marks unsupported Java control-flow constructs (`if/else`, `while/do-while`, `for`, `switch`, `try/catch`) explicitly without fabricating fake branches.
- **Call Graph (`CallGraphBuilder`):** Provides `MethodNode`, `CallEdge` (`DIRECT`, `RECURSIVE`), entry points, and reachability. Because `Parser`/`AstNode` do not yet support method declarations or call expressions, `buildForProgram(...)` sets `supported = false` with an explicit `blockedReason` while `fromMethodSpecs(...)` supports unit testing and future method lowering.

## 4. Post-TAC Optimizations (`-O1`)

`TacOptimizer` implements composable passes after unoptimized TAC and graph generation:
1. Constant folding & propagation (preserving two's-complement wraparound, shift masking, IEEE 754 `NaN`/`±Infinity`/`-0.0`, and runtime `/ 0` traps).
2. Copy propagation.
3. Common subexpression elimination (CSE).
4. Algebraic simplification & strength reduction (`x * 2^k -> x << k`, identities).
5. Safe dead-code & dead-store elimination (preserving `rootVariables` observable at exit and `mayTrap` instructions).

## 5. Benchmarking Contract (`CompilerMetrics` & JSON)

`CompilationResult.metrics()` exposes `System.nanoTime()` durations (plus `*Millis()` helpers) and structural counts (`tacInstructionCountBeforeOpt`, `tacInstructionCountAfterOpt`, `temporaryVariableCount`, `dependencyGraphNodeCount`, `dependencyGraphEdgeCount`, `cfgNodeCount`, `cfgEdgeCount`, `basicBlockCount`, `callGraphNodeCount`, `callGraphEdgeCount`). Missing, disabled (`-O0` optimization), or unsupported (`callGraph`) fields return `null` rather than `0`. `CompilerStageJsonExporter` exports `tac`, `optimizedTac`, `dependencyGraph`, `controlFlowGraph`, `callGraph`, `metrics`, and `capabilities` alongside all existing keys.
