# Alias Analysis Research & Integration Notes (Phase G)

## 1. Repository Audit Finding

During inspection of `modules/`, only `boolean`, `javacompiler`, `studio`, and `string` are present in this workspace; `modules/alias_analysis` does not exist in this repository snapshot. Accordingly, no unverified C++ bindings or claims are introduced.

## 2. Applicability to Current JavaCompiler Subset

The currently integrated JavaCompiler language subset supports only scalar primitive local/root variables (`byte`, `short`, `char`, `int`, `long`, `float`, `double`) with lexical block scoping and no:
- Object references or heap allocations
- Arrays or indexed memory reads/writes
- Pass-by-reference parameters or pointers
- Cross-method calls

Because scalar variables in Java cannot have their addresses taken (`&x` does not exist) and JLS 6.4 forbids shadowing, distinct `VariableOperand.scopedId()` entries in TAC are **strictly non-aliasing (`must-not-alias`)** by construction. This makes intra-block constant propagation, copy propagation, CSE, and dead-store elimination on `VariableOperand`s sound without a pointer/points-to solver.

## 3. Future Requirements (Arrays, Objects, Methods)

Once arrays, references, or methods are added to `Parser`/`AstNode`/`SemanticAnalyzer`:
1. **May-Alias vs. Must-Alias:** Two array accesses `a[i]` and `b[j]` or field accesses `p.f` and `q.f` may alias unless points-to analysis proves `pts(a) ∩ pts(b) = ∅` or index/field disjointness.
2. **Memory Dependencies in `DependencyGraph`:** Load/store TAC instructions will require conservative `RAW`/`WAR`/`WAW` edges between any two memory accesses that `may-alias`.
3. **Optimization Safety Constraints:** CSE, store elimination, and load hoisting across calls or unknown array/field writes must be blocked unless alias analysis proves no intervening aliasing write (`mod-ref` summary for calls).
4. **Integration Path:** Implement a pure-Java intraprocedural Steensgaard/Andersen-style points-to pass in `rkcc.compiler.graph` / `rkcc.compiler.ir` over memory-capable TAC opcodes rather than coupling native C++ code into the JVM compiler pipeline via JNI.
