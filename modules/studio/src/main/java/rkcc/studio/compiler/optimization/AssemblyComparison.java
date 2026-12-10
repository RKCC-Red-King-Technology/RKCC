package rkcc.studio.compiler.optimization;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Compares baseline and optimized assembly text from equivalent compiler inputs honestly.
 * Fewer assembly instructions are reported strictly as static size/instruction metrics without
 * claiming guaranteed runtime speedup.
 */
public record AssemblyComparison(
    long baselineBytes,
    long optimizedBytes,
    int baselineTotalLines,
    int optimizedTotalLines,
    int baselineInstructionCount,
    int optimizedInstructionCount,
    int addedLines,
    int removedLines,
    int changedLines,
    List<String> diffSummaryLines
) {

    public static AssemblyComparison compare(String baselineAssembly, String optimizedAssembly) {
        String base = baselineAssembly == null ? "" : baselineAssembly;
        String opt = optimizedAssembly == null ? "" : optimizedAssembly;

        List<String> baseLines = splitLines(base);
        List<String> optLines = splitLines(opt);

        int baseInst = countInstructions(baseLines);
        int optInst = countInstructions(optLines);

        // Simple LCS line diff for concise readable comparison without fabricating metrics
        int m = baseLines.size();
        int n = optLines.size();
        int[][] dp = new int[m + 1][n + 1];
        for (int i = m - 1; i >= 0; i--) {
            for (int j = n - 1; j >= 0; j--) {
                if (baseLines.get(i).equals(optLines.get(j))) {
                    dp[i][j] = 1 + dp[i + 1][j + 1];
                } else {
                    dp[i][j] = Math.max(dp[i + 1][j], dp[i][j + 1]);
                }
            }
        }

        List<String> diff = new ArrayList<>();
        int added = 0;
        int removed = 0;
        int i = 0;
        int j = 0;
        while (i < m && j < n) {
            if (baseLines.get(i).equals(optLines.get(j))) {
                i++;
                j++;
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                removed++;
                if (diff.size() < 400) {
                    diff.add("- " + baseLines.get(i));
                }
                i++;
            } else {
                added++;
                if (diff.size() < 400) {
                    diff.add("+ " + optLines.get(j));
                }
                j++;
            }
        }
        while (i < m) {
            removed++;
            if (diff.size() < 400) {
                diff.add("- " + baseLines.get(i));
            }
            i++;
        }
        while (j < n) {
            added++;
            if (diff.size() < 400) {
                diff.add("+ " + optLines.get(j));
            }
            j++;
        }
        int changed = Math.min(added, removed);

        return new AssemblyComparison(
            base.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
            opt.getBytes(java.nio.charset.StandardCharsets.UTF_8).length,
            baseLines.size(),
            optLines.size(),
            baseInst,
            optInst,
            added,
            removed,
            changed,
            diff
        );
    }

    private static List<String> splitLines(String text) {
        if (text.isEmpty()) {
            return List.of();
        }
        return Arrays.asList(text.replace("\r\n", "\n").split("\n", -1));
    }

    private static int countInstructions(List<String> lines) {
        int count = 0;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith(";")) {
                continue;
            }
            int semi = trimmed.indexOf(';');
            if (semi >= 0) {
                trimmed = trimmed.substring(0, semi).trim();
            }
            if (trimmed.isEmpty() || trimmed.endsWith(":")) {
                continue;
            }
            String lower = trimmed.toLowerCase(Locale.ROOT);
            if (lower.startsWith("section ")
                || lower.startsWith("global ")
                || lower.startsWith("extern ")
                || lower.startsWith("bits ")
                || lower.startsWith("default ")
                || lower.startsWith("%")) {
                continue;
            }
            count++;
        }
        return count;
    }
}
