package rkcc.studio.extensions;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Semantic version comparator avoiding broken lexicographical version ordering (e.g. "1.10.0" > "1.2.0").
 */
public final class SemVerComparator implements Comparator<String> {

    public static final SemVerComparator INSTANCE = new SemVerComparator();

    private SemVerComparator() {
    }

    @Override
    public int compare(String left, String right) {
        ParsedVersion a = parse(left);
        ParsedVersion b = parse(right);

        int coreCmp = Integer.compare(a.major, b.major);
        if (coreCmp != 0) {
            return coreCmp;
        }
        coreCmp = Integer.compare(a.minor, b.minor);
        if (coreCmp != 0) {
            return coreCmp;
        }
        coreCmp = Integer.compare(a.patch, b.patch);
        if (coreCmp != 0) {
            return coreCmp;
        }

        // Pre-release has lower precedence than normal release
        if (a.preRelease.isEmpty() && b.preRelease.isEmpty()) {
            return 0;
        }
        if (a.preRelease.isEmpty()) {
            return 1;
        }
        if (b.preRelease.isEmpty()) {
            return -1;
        }

        int len = Math.min(a.preRelease.size(), b.preRelease.size());
        for (int i = 0; i < len; i++) {
            String pa = a.preRelease.get(i);
            String pb = b.preRelease.get(i);
            boolean na = pa.chars().allMatch(Character::isDigit);
            boolean nb = pb.chars().allMatch(Character::isDigit);
            if (na && nb) {
                int c = Long.compare(Long.parseLong(pa), Long.parseLong(pb));
                if (c != 0) {
                    return c;
                }
            } else if (na) {
                return -1;
            } else if (nb) {
                return 1;
            } else {
                int c = pa.compareToIgnoreCase(pb);
                if (c != 0) {
                    return c;
                }
            }
        }
        return Integer.compare(a.preRelease.size(), b.preRelease.size());
    }

    public static boolean isNewer(String candidate, String existing) {
        return INSTANCE.compare(candidate, existing) > 0;
    }

    public static boolean isOlder(String candidate, String existing) {
        return INSTANCE.compare(candidate, existing) < 0;
    }

    private record ParsedVersion(int major, int minor, int patch, List<String> preRelease) {
    }

    private static ParsedVersion parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new ParsedVersion(0, 0, 0, List.of());
        }
        String clean = raw.trim();
        if (clean.startsWith("v") || clean.startsWith("V")) {
            clean = clean.substring(1);
        }
        int buildIdx = clean.indexOf('+');
        if (buildIdx >= 0) {
            clean = clean.substring(0, buildIdx);
        }
        int preIdx = clean.indexOf('-');
        String corePart = preIdx >= 0 ? clean.substring(0, preIdx) : clean;
        String prePart = preIdx >= 0 ? clean.substring(preIdx + 1) : "";

        String[] nums = corePart.split("\\.");
        int major = parseIntSafe(nums.length > 0 ? nums[0] : "0");
        int minor = parseIntSafe(nums.length > 1 ? nums[1] : "0");
        int patch = parseIntSafe(nums.length > 2 ? nums[2] : "0");

        List<String> preTokens = new ArrayList<>();
        if (!prePart.isEmpty()) {
            for (String tok : prePart.split("\\.")) {
                if (!tok.isEmpty()) {
                    preTokens.add(tok.toLowerCase(Locale.ROOT));
                }
            }
        }
        return new ParsedVersion(major, minor, patch, preTokens);
    }

    private static int parseIntSafe(String token) {
        try {
            String digits = token.replaceAll("[^0-9]", "");
            return digits.isEmpty() ? 0 : Integer.parseInt(digits);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
