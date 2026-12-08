package rkcc.studio.compiler.benchmark;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Computes statistical summaries and honest speedup / regression ratios over valid duration
 * samples without hiding negative improvements or dividing by zero.
 */
public record BenchmarkStatistics(
    int validSampleCount,
    double minMs,
    double maxMs,
    double meanMs,
    double medianMs,
    double standardDeviationMs
) {

    public static BenchmarkStatistics compute(List<Double> rawSamplesMs) {
        if (rawSamplesMs == null || rawSamplesMs.isEmpty()) {
            return new BenchmarkStatistics(0, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        }
        List<Double> valid = new ArrayList<>();
        for (Double val : rawSamplesMs) {
            if (val != null && Double.isFinite(val) && val >= 0.0) {
                valid.add(val);
            }
        }
        if (valid.isEmpty()) {
            return new BenchmarkStatistics(0, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        }

        Collections.sort(valid);
        int n = valid.size();
        double min = valid.get(0);
        double max = valid.get(n - 1);
        double sum = 0.0;
        for (double v : valid) {
            sum += v;
        }
        double mean = sum / n;
        double median = (n % 2 == 1)
            ? valid.get(n / 2)
            : (valid.get(n / 2 - 1) + valid.get(n / 2)) / 2.0;

        double varianceSum = 0.0;
        for (double v : valid) {
            double diff = v - mean;
            varianceSum += diff * diff;
        }
        double stdDev = n > 1 ? Math.sqrt(varianceSum / (n - 1)) : 0.0;
        return new BenchmarkStatistics(n, min, max, mean, median, stdDev);
    }

    /**
     * Speedup = Baseline Duration / Improved Duration. Returns NaN when durations are non-positive.
     */
    public static double speedupRatio(double baselineDurationMs, double improvedDurationMs) {
        if (!Double.isFinite(baselineDurationMs) || !Double.isFinite(improvedDurationMs)
            || baselineDurationMs <= 0.0 || improvedDurationMs <= 0.0) {
            return Double.NaN;
        }
        return baselineDurationMs / improvedDurationMs;
    }

    /**
     * Percentage Improvement = ((Baseline - Improved) / Baseline) * 100. Preserves negative values
     * honestly when a change causes a slowdown.
     */
    public static double percentageImprovement(double baselineDurationMs, double improvedDurationMs) {
        if (!Double.isFinite(baselineDurationMs) || !Double.isFinite(improvedDurationMs)
            || baselineDurationMs <= 0.0 || improvedDurationMs < 0.0) {
            return Double.NaN;
        }
        return ((baselineDurationMs - improvedDurationMs) / baselineDurationMs) * 100.0;
    }
}
