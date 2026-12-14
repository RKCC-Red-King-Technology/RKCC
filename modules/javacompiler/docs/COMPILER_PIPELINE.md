# Compiler Pipeline Architecture — RKCC JavaCompiler

The unified compiler pipeline in [CompilerPipeline.java](../src/main/java/rkcc/compiler/integration/CompilerPipeline.java) wires all four team modules end to end, exposes intermediate outputs via [CompilationResult.java](../src/main/java/rkcc/compiler/integration/CompilationResult.java), and exports structured JSON via [CompilerStageJsonExporter.java](../src/main/java/rkcc/compiler/integration/CompilerStageJsonExporter.java) for future RKCC Studio integration.

## Module 1: Modular Phase Architecture

Compiler phases now implement the shared `CompilationPhase<I, O>` contract:

- `LexicalAnalysisPhase`
- `SyntaxAnalysisPhase`
- `SemanticAnalysisPhase`
- `CodeGenerationPhase`

`CompilationContext` carries a session-scoped `DiagnosticCollector` and immutable `CompilationRequest`.
`PhaseResult<T>` separates successful phase output from phase failure.
`CompilationResultFactory` standardizes successful and failed `CompilationResult` construction.
`CompilerPipeline` remains the orchestration entry point and preserves the existing public API,
CLI behavior, JSON format, and assembly-disabled semantic-only mode.

---

## 1. Complete Compiler Pipeline

```mermaid
flowchart LR
    SRC["Java Source Code"] --> LEX["Lexer (Krishna)"]
    LEX --> TS["ListTokenStream"]
    TS --> PAR["Parser (Jatin) + TypeRegistry"]
    PAR --> AST["CompilationUnit AST"]
    AST --> ADP["AstSemanticAdapter (Krishna)"]
    ADP --> SN["SemanticNode Tree"]
    SN --> SEM["SemanticAnalyzer (Janesh)"]
    SEM --> RES["SemanticAnalysisResult and TypedAst"]
    RES --> GEN["X86AssemblyGenerator (Riya)"]
    GEN --> ASM["Linux x86-64 NASM Assembly"]
```

---

## 2. Lexer and Parser Interaction

```mermaid
sequenceDiagram
    participant P as "CompilerPipeline"
    participant L as "Lexer"
    participant S as "ListTokenStream"
    participant R as "TypeRegistry"
    participant PR as "Parser"

    P->>L: "tokenize(sourceCode, diagnostics)"
    L-->>P: "List of Token (ending with EOF)"
    P->>PR: "parse(ListTokenStream, diagnostics)"
    loop "Until TokenType.EOF"
        PR->>R: "resolve(tokens.peek())"
        R-->>PR: "Type parser (numeric or boolean declaration)"
        PR->>S: "consume / match / advance"
    end
    PR-->>P: "CompilationUnit AST"
```

---

## 3. AST and Semantic Analyzer Interaction

```mermaid
flowchart TD
    CU["CompilationUnit (rkcc.compiler.ast)"] -->|"AstSemanticAdapter.adapt"| SN["SemanticNode (rkcc.compiler.semantic)"]
    SN --> SA["SemanticAnalyzer.analyze"]
    SA --> ST["SymbolTable (JLS 6.4 local scopes)"]
    SA --> TC["TypeChecker and RangeValidator"]
    SA --> TA["TypedAst (AstNode to TypeDescriptor and Constants)"]
    SA --> SR["SemanticAnalysisResult"]
```

---

## 4. Compilation Error Propagation

```mermaid
flowchart TD
    DC["DiagnosticCollector (Session-Scoped)"]
    LEX["Stage 1: Lexer"] -->|"LEX001-LEX006"| DC
    PAR["Stage 2: Parser"] -->|"SYN001-SYN004"| DC
    SEM["Stage 3: SemanticAnalyzer"] -->|"SEM001-SEM009"| DC
    CG["Stage 4: X86AssemblyGenerator"] -->|"GEN001-GEN003"| DC
    DC -->|"hasErrors == true"| HALT["Halt Pipeline (No Assembly Emitted)"]
    DC -->|"success == true"| EMIT["Emit Assembly + Warnings"]
```

---

## 5. Future RKCC Studio Integration Readiness

- `CompilerPipeline` and `CompilerStageJsonExporter` are **100% independent of JavaFX and RKCC Studio**.
- Calling `new CompilerStageJsonExporter().toJson(pipeline.compile(request))` returns a self-contained JSON payload with `success`, `tokens`, `ast` (annotated with `resolvedType` and `constantValue`), `semantic.symbols`, `diagnostics`, and `assembly`.
