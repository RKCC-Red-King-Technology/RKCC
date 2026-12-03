package rkcc.studio.language;

import org.junit.jupiter.api.Test;
import rkcc.studio.editor.SearchEngine;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PerformanceMeasurementTest {

    @Test
    void measuresTokenizationFoldingBracketAndSearchLatenciesAcross100To10000Lines() {
        LanguageRegistry registry = new LanguageRegistry();
        LanguageDefinition java = registry.getOrPlainText("java");

        for (int targetLines : new int[]{100, 1_000, 10_000}) {
            String src = generateJavaSource(targetLines);

            long t0 = System.nanoTime();
            List<SyntaxTokenSpan> spans = java.tokenizer().tokenize(src);
            long t1 = System.nanoTime();

            List<FoldingEngine.FoldRegion> folds = FoldingEngine.computeFoldRegions(src, java, spans);
            long t2 = System.nanoTime();

            int openBrace = src.indexOf('{');
            BracketMatcher.MatchResult match = BracketMatcher.findMatchAtCaret(src, openBrace + 1, java, spans);
            long t3 = System.nanoTime();

            var searchHits = SearchEngine.findAll(src, "accumulator", true);
            long t4 = System.nanoTime();

            double tokMs = (t1 - t0) / 1_000_000.0;
            double foldMs = (t2 - t1) / 1_000_000.0;
            double bracketMs = (t3 - t2) / 1_000_000.0;
            double searchMs = (t4 - t3) / 1_000_000.0;

            System.out.printf(
                "BENCHMARK lines=%d chars=%d spans=%d folds=%d tokenize_ms=%.3f fold_ms=%.3f bracket_ms=%.3f search_ms=%.3f%n",
                targetLines, src.length(), spans.size(), folds.size(), tokMs, foldMs, bracketMs, searchMs
            );

            assertFalse(spans.isEmpty());
            assertFalse(folds.isEmpty());
            assertTrue(match.matched());
            assertFalse(searchHits.isEmpty());
        }
    }

    private static String generateJavaSource(int approximateLines) {
        StringBuilder sb = new StringBuilder(approximateLines * 36);
        sb.append("package rkcc.benchmark;\n\npublic final class BenchmarkSample {\n");
        int methods = Math.max(1, (approximateLines - 5) / 6);
        for (int i = 0; i < methods; i++) {
            sb.append("    // Method ").append(i).append(" comment with brace {}\n")
                .append("    public int compute").append(i).append("(int input) {\n")
                .append("        int accumulator = input + ").append(i).append(";\n")
                .append("        String label = \"stage_").append(i).append("\\n\";\n")
                .append("        return accumulator;\n")
                .append("    }\n");
        }
        sb.append("}\n");
        return sb.toString();
    }
}
