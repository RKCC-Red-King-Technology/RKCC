# Testing Strategy and End-to-End Acceptance Cases

## 1. Testing Methodology (CTest + TDD)

- **Framework:** Standard C++17 test executables registered via CMake `add_test(...)` and executed via `ctest --test-dir modules/alias_analysis/build --output-on-failure`. (No external test framework introduced unless approved later.)
- **Development Workflow:** Test-Driven Development (`RED -> GREEN -> REFACTOR`) for each compiler phase.
- **Test Categories:**
  1. **Unit Tests:** Isolated tests per stage (`SourceManager`, `Lexer`, `Parser`, `AST`, `SymbolTable`, `SemanticAnalyzer`, `IR`, `TACFormatter`, `CFG`, `PointsToAnalysis`, `AliasAnalysis`, `Diagnostics`).
  2. **Integration Tests:** Multi-stage pipelines (`Source -> Tokens -> AST -> Semantic -> IR -> TAC` and `IR -> PointsTo -> Alias`).
  3. **Negative & Soundness Tests:** Invalid characters, syntax errors, semantic type errors, unsupported C++ constructs, uninitialized pointers, and unknown targets (verifying no unsound `NoAlias` or `MustAlias`).
  4. **Determinism Tests:** Assert exact line-for-line TAC and deterministic sorted points-to/alias output across repeated runs.
  5. **Regression Tests:** Permanent test case added for every discovered bug.
  6. **Cross-Platform & Performance:** Verified on Windows (MinGW/GCC) and Linux (GCC/Clang); scalability timing/memory harness added in Phase 19.

---

## 2. Core Milestone End-to-End Acceptance Cases

*(These cases define acceptance targets for Phase 9 and are **not** yet implemented.)*

### Case 1 (`TC-E2E-001`) — Basic Address Assignment
```cpp
int main() {
    int a = 10;
    int *p = &a;
    return 0;
}
```
- **Expected Result:** `success() == true` (Phases 2–9).
- **Expected TAC:** `a = 10` / `p = &a` / `return 0`
- **Expected Points-to:** `p -> {a}`

### Case 2 (`TC-E2E-002`) — Pointer Copy and `MustAlias`
```cpp
int main() {
    int a = 10;
    int *p = &a;
    int *q = p;
    return 0;
}
```
- **Expected Result:** `success() == true`.
- **Expected TAC:** `a = 10` / `p = &a` / `q = p` / `return 0`
- **Expected Points-to & Alias:** `p -> {a}`, `q -> {a}`; `queryAlias("p", "q") == MustAlias`.

### Case 3 (`TC-E2E-003`) — Independent Pointer Targets (`NoAlias`)
```cpp
int main() {
    int a = 10;
    int b = 20;
    int *p = &a;
    int *q = &b;
    return 0;
}
```
- **Expected Result:** `success() == true`.
- **Expected TAC:** `a = 10` / `b = 20` / `p = &a` / `q = &b` / `return 0`
- **Expected Points-to & Alias:** `p -> {a}`, `q -> {b}`; `queryAlias("p", "q") == NoAlias`.

### Case 4 (`TC-E2E-004`) — Pointer Reassignment (Flow-Sensitive Strong Update)
```cpp
int main() {
    int a = 10;
    int b = 20;
    int *p = &a;
    int *q = p;
    p = &b;
    return 0;
}
```
- **Expected Result:** `success() == true`.
- **Expected TAC:** `a = 10` / `b = 20` / `p = &a` / `q = p` / `p = &b` / `return 0`
- **Expected Points-to & Alias:**
  - Before reassignment (program point `3`, after `q = p`): `p -> {a}`, `q -> {a}`, `(p, q) == MustAlias`.
  - After reassignment (program point `4` / exit, after `p = &b`): `p -> {b}`, `q -> {a}`, `(p, q) == NoAlias`.

### Case 5 (`TC-E2E-005`) — Memory Load and Store
```cpp
int main() {
    int a = 10;
    int *p = &a;
    *p = 50;
    int x = *p;
    return 0;
}
```
- **Expected Result:** `success() == true`.
- **Expected TAC:** `a = 10` / `p = &a` / `*p = 50` / `t1 = *p` / `x = t1` / `return 0`
- **Expected Points-to:** `p -> {a}` unchanged by `*p = 50`.

### Case 6 (`TC-E2E-006`) — Arithmetic TAC with Multiple Dereferences
```cpp
int main() {
    int a = 10;
    int b = 20;
    int *p = &a;
    int *q = &b;
    int c = *p + *q;
    return 0;
}
```
- **Expected Result:** `success() == true`.
- **Expected TAC:** `a = 10` / `b = 20` / `p = &a` / `q = &b` / `t1 = *p` / `t2 = *q` / `t3 = t1 + t2` / `c = t3` / `return 0`
- **Expected Points-to & Alias:** `p -> {a}`, `q -> {b}`, `(p, q) == NoAlias`.

### Case 7 (`TC-NEG-001..005`) — Invalid, Uninitialized, and Unsupported Inputs
| Subcase | Input Snippet | Expected Outcome | Expected Diagnostic |
| --- | --- | --- | --- |
| `TC-NEG-001` | `int main() { int a = 10 return 0; }` | `success() == false`, no TAC | `SYN-*` (missing `;`) |
| `TC-NEG-002` | `int main() { p = &a; return 0; }` | `success() == false`, no TAC | `SEM-*` (undeclared `p`, `a`) |
| `TC-NEG-003` | `int main() { int a = 1; int x = *a; return 0; }` | `success() == false`, no TAC | `SEM-*` (dereference of non-pointer `int`) |
| `TC-NEG-004` | `int main() { class Foo {}; return 0; }` | `success() == false`, no TAC | `LEX/SYN-*` (unsupported construct) |
| `TC-NEG-005` | `int main() { int a = 1; int *p = &a; int *q; return 0; }` | `success() == true` + `AA-*` warning; `queryAlias("p", "q") == MayAlias` | Conservative warning for uninitialized `q` |

---

## 3. Requirement-to-Test Traceability

| Requirement IDs | Test Suite / Case |
| --- | --- |
| `FR-001` – `FR-003` | SourceManager unit tests (file, string, line/col) |
| `FR-004` – `FR-006` | Lexer unit tests (`*` / `&` tokens, comments, `TC-NEG-*`) |
| `FR-007` – `FR-010` | Parser & AST unit tests (`TC-NEG-001`, precedence tests) |
| `FR-011` – `FR-013` | SymbolTable & Semantic tests (`TC-NEG-002`, `TC-NEG-003`) |
| `FR-014` – `FR-016` | IR & TAC tests (`TC-E2E-005`, `TC-E2E-006`) |
| `FR-017` – `FR-022` | CFG, Points-to, Alias, and Public API tests (`TC-E2E-001`–`006`, `TC-NEG-005`) |
| `NFR-001` – `NFR-006` | Soundness, determinism, strict-warning CTest builds |
