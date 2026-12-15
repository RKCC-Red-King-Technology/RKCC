# Abstract Memory Model — RKCC Alias Analysis Engine

## 1. Abstract vs. Concrete Memory

Static pointer analysis runs at compile time without an operating system process, stack frame, or runtime memory allocator. Therefore, concrete hexadecimal addresses (e.g., `0x7ffd8a10`) do not exist during analysis. Instead, the **Abstract Memory Model** represents potential runtime storage regions using stable, deterministic compile-time identities (`MemoryLocationId`).

An abstract memory location models a logical storage container (such as a local `int` or `int*` variable slot), never a concrete hardware address.

---

## 2. Core Components (`src/memory/`)

### 2.1 `MemoryLocationId` and `ObjectKind` (`src/memory/memory_location.h`)

- `MemoryLocationId` (`std::uint32_t`) with `kInvalidMemoryLocationId = 0`; valid locations start at `1` (`L1`, `L2`, ...).
- `ObjectKind`:
  - `StackScalar` — local `int` variable storage.
  - `StackPointer` — local `int*` pointer variable slot.
  - `Unknown` — conservative sentinel summary location (`isSummary = true`).
  - `Null` — reserved sentinel kind for future `nullptr` language extensions.

### 2.2 `AbstractObject` (`src/memory/abstract_object.h`)

Captures metadata bound to each modeled storage location:
- `MemoryLocationId id`
- `SymbolId symbolId`
- `std::string name` (display only; never used as identity)
- `SemanticType type`
- `ScopeId scopeId`
- `std::string functionName`
- `SourceRange declarationRange`
- `ObjectKind kind`
- `bool isSummary` (`false` for unique Tier-1 local stack objects)
- `bool hasInitializer`

### 2.3 Symbol Identity vs. Memory Identity & Pointer Storage vs. Pointee

`SymbolId` identifies a lexical source declaration inside `SymbolTable` / `IRFunction::symbols`, whereas `MemoryLocationId` identifies abstract storage in `AbstractMemoryModel`. Keeping them distinct permits synthetic sentinel objects (`Unknown`) that have no source declaration (`kInvalidSymbolId`) and lays the groundwork for future heap allocation-site summary objects (`malloc` / `new`).

Likewise, a pointer variable `int* p = &a;` occupies its own `StackPointer` object (e.g., `L2: p`), which is distinct from its **pointee** target (`L1: a`). `PointsTo(p)` contains `{L1: a}`, **never** `p`'s own storage location `{L2}`.

### 2.4 `AbstractMemoryModel` & `MemoryModelBuilder`

- `MemoryModelBuilder::buildForFunction` scans `IRFunction::symbols` sorted deterministically by ascending `SymbolId` (`O(M log M)`).
- Compiler-generated scalar temporaries (`IRTempInfo`) are intentionally excluded from source-level addressable objects.
- Shadowed variables inside nested scopes (e.g., outer `a` with `SymbolId=1`, inner `a` with `SymbolId=3`) receive distinct `MemoryLocationId`s (`L1` vs `L3`) preserving independent `scopeId` and `declarationRange` metadata.
- Validation diagnostics emit `MEM-001` (unnamed function), `MEM-002` (invalid `SymbolId`), `MEM-003` (duplicate `SymbolId`), and `MEM-004` (invalid semantic type or `ScopeId`) under `CompilerPhase::PointsTo`.

---

## 3. Complexity

- **Construction (`MemoryModelBuilder`):** $O(M \log M)$ time to sort $M$ symbols and populate `AbstractMemoryModel` lookup indices.
- **Lookups (`findObject`, `findLocationBySymbol`):** $O(1)$ average hash lookup with deterministic `objects()` iteration order.
