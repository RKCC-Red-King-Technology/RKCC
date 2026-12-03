package rkcc.studio.workspace;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Low-level Java NIO directory enumeration, filename validation, and safety checks.
 */
public final class FileSystemService {

    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private static final String INVALID_CHARS = "<>:\"|?*\\/";

    private FileSystemService() {
    }

    /**
     * Lists immediate directory children sorted folders-first, then case-insensitive alphabetically.
     * Handles permission errors and broken symbolic links safely.
     */
    public static List<Path> listDirectoryChildren(Path directory, boolean includeHidden) throws IOException {
        Objects.requireNonNull(directory, "directory must not be null");
        Path normalized = directory.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized)) {
            return List.of();
        }
        List<Path> entries = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(normalized)) {
            for (Path entry : stream) {
                if (!includeHidden && isHiddenSafely(entry)) {
                    continue;
                }
                entries.add(entry);
            }
        } catch (AccessDeniedException ex) {
            throw new IOException("Access denied: " + normalized, ex);
        }
        entries.sort(Comparator
            .comparing((Path p) -> !Files.isDirectory(p))
            .thenComparing(
                p -> p.getFileName() != null ? p.getFileName().toString() : p.toString(),
                String.CASE_INSENSITIVE_ORDER
            ));
        return entries;
    }

    public static boolean isHiddenSafely(Path path) {
        if (path == null || path.getFileName() == null) {
            return false;
        }
        String name = path.getFileName().toString();
        if (name.startsWith(".")) {
            return true;
        }
        try {
            return Files.isHidden(path);
        } catch (IOException ex) {
            return false;
        }
    }

    public static void validateItemName(String candidateName) throws IOException {
        if (candidateName == null || candidateName.isBlank()) {
            throw new IOException("Name cannot be empty.");
        }
        String trimmed = candidateName.trim();
        if (trimmed.equals(".") || trimmed.equals("..")) {
            throw new IOException("Name cannot be '.' or '..'.");
        }
        if (candidateName.endsWith(" ") || candidateName.endsWith(".")) {
            throw new IOException("Windows filenames cannot end with a space or period.");
        }
        for (int i = 0; i < candidateName.length(); i++) {
            char c = candidateName.charAt(i);
            if (c < 32 || INVALID_CHARS.indexOf(c) >= 0) {
                throw new IOException("Name contains invalid character: '" + c + "'");
            }
        }
        String baseName = trimmed;
        int dot = baseName.indexOf('.');
        if (dot > 0) {
            baseName = baseName.substring(0, dot);
        }
        if (WINDOWS_RESERVED_NAMES.contains(baseName.toUpperCase(Locale.ROOT))) {
            throw new IOException("Name is a reserved Windows device name: " + baseName);
        }
    }

    public static boolean isSameOrDescendant(Path ancestorDir, Path candidateTarget) {
        Path normAncestor = ancestorDir.toAbsolutePath().normalize();
        Path normCandidate = candidateTarget.toAbsolutePath().normalize();
        return normCandidate.startsWith(normAncestor);
    }
}
