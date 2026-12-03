# RKCC Studio — Lexical Syntax Highlighting (Milestone 04)

## 1. Design Approach

RKCC Studio uses reusable, single-pass `O(N)` lexical scanners in `rkcc.studio.language.LexicalHighlighters` rather than fragile monolithic regular expressions:

- **Single-Pass Finite Scanners**: Dedicated scanners for C-style/scripting languages, HTML/XML markup, JSON, Markdown, and YAML/Properties.
- **No False Semantic Claims**: Highlighting is strictly lexical (`O(N)` character & identifier scanning), not compiler AST semantic resolution. Language-server semantics (`LSP4J`) and `JavaCompiler` diagnostics remain planned for later milestones.
- **Comment & String Protection**: Keywords, annotations, and brackets inside comments (`//`, `/* ... */`, `#`, `--`, `<!-- -->`) or quoted strings/char literals/triple-quoted strings remain `COMMENT`/`STRING`/`CHAR` and never falsely trigger keyword or bracket matching.
- **Tolerant Typing**: Incomplete/unclosed strings and multiline comments degrade safely to end-of-line or EOF without exceptions while typing.

## 2. Background Execution & Stale-Result Cancellation

`HighlightingService` dispatches tokenization for large documents (`> 60,000` chars) on a background daemon pool (`rkcc-syntax-highlighter`) tagged with a monotonic per-surface `AtomicLong` version counter. Results are discarded if a newer edit occurred before completion or before `Platform.runLater` applies styles.

`StyleSpanMerger` layers active overlays on top of base syntax tokens so syntax colors remain intact underneath:
1. Base `SyntaxStyleToken` classes (`syn-*`)
2. Optional bracket pair depth colorization (`bracket-depth-0`..`3`)
3. Active bracket match / unmatched highlight (`bracket-match`, `bracket-unmatched`)
4. Trailing whitespace indicator (`ws-trailing`)
5. Inline Find & Replace highlights (`search-match`, `search-match-active`)

## 3. Midnight Violet Syntax Palette

Defined in `modules/studio/src/main/resources/rkcc/studio/theme/midnight-violet.css`:

| Token Class | Color | Meaning |
|---|---|---|
| `.syn-keyword`, `.syn-tag`, `.syn-heading` | `#C4B5FD` (bold) | Language keywords, markup tags, Markdown headings |
| `.syn-type`, `.syn-class` | `#67D4D1` | Built-in types & class/interface/struct declarations |
| `.syn-function`, `.syn-attribute`, `.syn-json-key` | `#82AAFF` | Function calls/defs, markup attributes, JSON keys |
| `.syn-string`, `.syn-char` | `#7DD3A5` | Quoted strings, chars, triple-quoted strings, inline code |
| `.syn-number`, `.syn-boolean` | `#F6C177` | Numeric & boolean literals |
| `.syn-annotation`, `.syn-escape` | `#FBBF24` | Annotations/decorators/preprocessor, escape sequences |
| `.syn-comment` | `#858B9C` (italic) | Line and block comments |
| `.syn-operator` | `#D8DEE9` | Operators & delimiters |
| `.syn-error` | `#F87171` | Invalid tokens (e.g. invalid bare words in JSON) |
| `.syn-plain` | `#E4E4E7` | Default source text |
