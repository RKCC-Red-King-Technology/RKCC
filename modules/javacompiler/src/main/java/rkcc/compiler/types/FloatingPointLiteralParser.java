package rkcc.compiler.types;

import java.util.Locale;

/**
 * Parses Java decimal and hexadecimal floating-point literals with underscore
 * validation and JLS 3.10.2 compile-time overflow/underflow diagnostics.
 */
public final class FloatingPointLiteralParser {

    /**
     * Parsed floating-point literal with its target {@link FloatingPointType}
     * and IEEE 754 value.
     */
    public record ParsedFloatingLiteral(
            FloatingPointType type,
            double doubleValue,
            float floatValue) {

        public long rawBits() {
            return type == FloatingPointType.FLOAT
                    ? Integer.toUnsignedLong(Float.floatToRawIntBits(floatValue))
                    : Double.doubleToRawLongBits(doubleValue);
        }
    }

    public ParsedFloatingLiteral parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Floating-point literal must not be blank");
        }
        char first = raw.charAt(0);
        if ((first < '0' || first > '9') && first != '.') {
            throw new IllegalArgumentException("Invalid floating-point literal: " + raw);
        }
        char last = raw.charAt(raw.length() - 1);
        FloatingPointType type = (last == 'f' || last == 'F')
                ? FloatingPointType.FLOAT
                : FloatingPointType.DOUBLE;
        boolean hasSuffix = last == 'f' || last == 'F' || last == 'd' || last == 'D';
        String body = hasSuffix ? raw.substring(0, raw.length() - 1) : raw;
        if (body.isEmpty()) {
            throw new IllegalArgumentException("Invalid floating-point literal: " + raw);
        }

        boolean isHex = body.startsWith("0x") || body.startsWith("0X");
        String stripped = stripAndValidateUnderscores(body, isHex, raw);
        boolean nonZeroSignificand = hasNonZeroSignificandDigit(stripped, isHex);

        if (type == FloatingPointType.FLOAT) {
            float parsed;
            try {
                parsed = Float.parseFloat(stripped);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid float literal: " + raw, ex);
            }
            if (Float.isInfinite(parsed)) {
                throw new IllegalArgumentException("Floating-point number too large for float: " + raw);
            }
            if (nonZeroSignificand && parsed == 0.0f) {
                throw new IllegalArgumentException("Floating-point number too small for float: " + raw);
            }
            return new ParsedFloatingLiteral(FloatingPointType.FLOAT, parsed, parsed);
        }

        double parsed;
        try {
            parsed = Double.parseDouble(stripped);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid double literal: " + raw, ex);
        }
        if (Double.isInfinite(parsed)) {
            throw new IllegalArgumentException("Floating-point number too large for double: " + raw);
        }
        if (nonZeroSignificand && parsed == 0.0d) {
            throw new IllegalArgumentException("Floating-point number too small for double: " + raw);
        }
        return new ParsedFloatingLiteral(FloatingPointType.DOUBLE, parsed, (float) parsed);
    }

    private static String stripAndValidateUnderscores(String body, boolean isHex, String raw) {
        char expUpper = isHex ? 'P' : 'E';
        char expLower = isHex ? 'p' : 'e';
        for (int i = 0; i < body.length(); i++) {
            if (body.charAt(i) != '_') {
                continue;
            }
            if (i == 0 || i == body.length() - 1) {
                throw new IllegalArgumentException("Misplaced underscore in floating-point literal: " + raw);
            }
            char prev = body.charAt(i - 1);
            char next = body.charAt(i + 1);
            if (!isDigitInSection(body, i - 1, isHex, expLower, expUpper)
                    && prev != '_'
                    || !isDigitInSection(body, i + 1, isHex, expLower, expUpper)
                    && next != '_') {
                throw new IllegalArgumentException("Misplaced underscore in floating-point literal: " + raw);
            }
        }
        return body.replace("_", "");
    }

    private static boolean isDigitInSection(String s, int idx, boolean isHex, char expLower, char expUpper) {
        if (idx < 0 || idx >= s.length()) {
            return false;
        }
        char ch = s.charAt(idx);
        if (isHex && idx < 2) {
            return false;
        }
        // Check if idx is inside exponent portion (after 'p'/'P' or 'e'/'E'): exponents are decimal only
        int expIdx = findExponentIndex(s, expLower, expUpper);
        if (expIdx >= 0 && idx > expIdx) {
            return ch >= '0' && ch <= '9';
        }
        return isHex
                ? (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F')
                : (ch >= '0' && ch <= '9');
    }

    private static int findExponentIndex(String s, char expLower, char expUpper) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == expLower || ch == expUpper) {
                return i;
            }
        }
        return -1;
    }

    private static boolean hasNonZeroSignificandDigit(String stripped, boolean isHex) {
        String lower = stripped.toLowerCase(Locale.ROOT);
        int start = isHex ? 2 : 0;
        char expMarker = isHex ? 'p' : 'e';
        int exp = lower.indexOf(expMarker, start);
        String sig = exp >= 0 ? lower.substring(start, exp) : lower.substring(start);
        for (int i = 0; i < sig.length(); i++) {
            char ch = sig.charAt(i);
            if (ch != '0' && ch != '.') {
                return true;
            }
        }
        return false;
    }
}
