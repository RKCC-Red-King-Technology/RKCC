package rkcc.studio.language;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * Automatic language detection by explicit override, filename, extension, or shebang header.
 */
public final class LanguageDetector {

    private final LanguageRegistry registry;

    public LanguageDetector(LanguageRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry must not be null");
    }

    public LanguageDefinition detect(Path filePath, String content, String manualOverrideId) {
        if (manualOverrideId != null && !manualOverrideId.isBlank()) {
            var manual = registry.findById(manualOverrideId);
            if (manual.isPresent()) {
                return manual.get();
            }
        }

        if (filePath != null && filePath.getFileName() != null) {
            String fileName = filePath.getFileName().toString().toLowerCase(Locale.ROOT);
            for (LanguageDefinition def : registry.allLanguages()) {
                for (String known : def.filenames()) {
                    if (known.equalsIgnoreCase(fileName)) {
                        return def;
                    }
                }
            }
            int dot = fileName.lastIndexOf('.');
            if (dot >= 0 && dot < fileName.length() - 1) {
                String ext = fileName.substring(dot + 1);
                for (LanguageDefinition def : registry.allLanguages()) {
                    if (def.extensions().contains(ext)) {
                        return def;
                    }
                }
            }
        }

        if (content != null && content.startsWith("#!")) {
            int lineEnd = content.indexOf('\n');
            String firstLine = (lineEnd < 0 ? content : content.substring(0, lineEnd)).toLowerCase(Locale.ROOT);
            for (LanguageDefinition def : registry.allLanguages()) {
                for (String marker : def.shebangTokens()) {
                    if (matchesShebangToken(firstLine, marker.toLowerCase(Locale.ROOT))) {
                        return def;
                    }
                }
            }
        }

        return registry.plainText();
    }

    private static boolean matchesShebangToken(String shebangLine, String token) {
        int idx = shebangLine.indexOf(token);
        if (idx < 0) {
            return false;
        }
        boolean leftBound = idx == 0 || !Character.isLetterOrDigit(shebangLine.charAt(idx - 1));
        int after = idx + token.length();
        boolean rightBound = after >= shebangLine.length() || !Character.isLetterOrDigit(shebangLine.charAt(after));
        return leftBound && rightBound;
    }
}
