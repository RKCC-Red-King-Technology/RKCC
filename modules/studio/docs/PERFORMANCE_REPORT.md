# RKCC Studio — Performance Report (Milestone 04)

## 1. Measurement Environment

- **Build & Harness**: `mvn -o -f modules/studio/pom.xml clean verify` (`PerformanceMeasurementTest`, JUnit 5, Java 21.0.10 LTS)
- **Measured Date**: `2026-11-30` (`task-1016` full clean verify pass)
- **Source Generator**: Representative multi-method Java source files at `100`, `1,000`, and `10,000` lines containing comments, escape sequences, braces, strings, numeric literals, and nested blocks.

## 2. Real Measured Benchmarks

| File Size | Characters | Syntax Spans | Fold Regions | Tokenize (`HighlightingService`) | Fold Analysis (`FoldingEngine`) | Bracket Match (`BracketMatcher`) | Document Search (`SearchEngine`) |
|---|---|---|---|---|---|---|---|
| **100 lines** | 2,814 | 230 | 16 | **0.913 ms** | **0.379 ms** | **1.233 ms** | **0.160 ms** |
| **1,000 lines** | 30,974 | 2,480 | 166 | **4.637 ms** | **2.460 ms** | **2.783 ms** | **1.269 ms** |
| **10,000 lines** | 318,634 | 24,980 | 1,666 | **23.375 ms** | **8.784 ms** | **14.944 ms** | **6.453 ms** |

## 3. Responsiveness Architecture & Bounds

- **Background Offloading & Version Cancellation**: Documents larger than `60,000` characters automatically dispatch lexical tokenization to the `rkcc-syntax-highlighter` daemon thread pool (`HighlightingService.highlightAsync`) with monotonic `AtomicLong` version cancellation so stale tasks never overwrite newer edits on the JavaFX Application Thread.
- **Viewport-Only Visual Guides (`EditorGuideCanvas`)**: Indentation guides, column ruler, and whitespace glyphs iterate **only visible viewport paragraphs** (`codeArea.getVisibleParagraphs()`) on a single mouse-transparent `Canvas`, preventing per-line node allocations across large documents.
- **Strided Canvas Minimap (`CodeMinimap`)**: Uses a single `Canvas` with strided vertical sampling (`stride = ceil(totalLines / maxDrawableRows)`) rather than creating thousands of JavaFX nodes, keeping minimap memory constant regardless of file length.
- **Bounded Bracket Colorization**: Bracket pair colorization runs over a bounded window (`±4,000` chars around caret), while full class-scale bracket matching up to `500,000` chars runs in ~`15 ms` for 10k-line files.
- **Resource Disposal**: Closing an editor tab or split group calls `RichTextEditorSurface.dispose()` to detach shared `DocumentModel` text-sync listeners and cancel outstanding highlight versions cleanly.

## 4. Scope Notes

- Live interactive scroll FPS and OS disk-read cold-start times vary by host hardware and were evaluated subjectively via live `mvn javafx:run` inspection rather than synthetic frame-counter claims.
