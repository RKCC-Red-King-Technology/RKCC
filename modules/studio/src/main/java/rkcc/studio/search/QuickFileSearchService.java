package rkcc.studio.search;

import rkcc.studio.workspace.WorkspaceModel;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Indexes workspace files lazily and ranks partial filename/path matches for Quick Open (Ctrl+P).
 */
public final class QuickFileSearchService {

    public record QuickFileMatch(Path file, String fileName, String relativePath, int score) {
    }

    public static final Set<String> DEFAULT_SKIPPED_DIRS = Set.of(
        ".git", "target", "node_modules", ".idea", "out", "build", "__pycache__", ".gradle"
    );

    private static final int MAX_INDEXED_FILES = 25_000;

    public List<Path> collectWorkspaceFiles(WorkspaceModel workspace, boolean includeHidden) {
        Objects.requireNonNull(workspace, "workspace must not be null");
        if (workspace.isEmpty()) {
            return List.of();
        }
        List<Path> collected = new ArrayList<>();
        for (Path root : workspace.rootFolders()) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try {
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        if (collected.size() >= MAX_INDEXED_FILES) {
                            return FileVisitResult.TERMINATE;
                        }
                        if (!dir.equals(root) && dir.getFileName() != null) {
                            String name = dir.getFileName().toString();
                            if (DEFAULT_SKIPPED_DIRS.contains(name)) {
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                            if (!includeHidden && name.startsWith(".")) {
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (collected.size() >= MAX_INDEXED_FILES) {
                            return FileVisitResult.TERMINATE;
                        }
                        if (Files.isRegularFile(file)) {
                            String name = file.getFileName() != null ? file.getFileName().toString() : "";
                            if (includeHidden || !name.startsWith(".")) {
                                collected.add(file.toAbsolutePath().normalize());
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException ignored) {
                // Skip unreadable root safely
            }
        }
        return collected;
    }

    public List<QuickFileMatch> search(
        WorkspaceModel workspace,
        List<Path> cachedFiles,
        String query,
        int limit
    ) {
        Objects.requireNonNull(workspace, "workspace must not be null");
        if (cachedFiles == null || cachedFiles.isEmpty()) {
            return List.of();
        }
        String needle = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<QuickFileMatch> results = new ArrayList<>();

        for (Path file : cachedFiles) {
            String fileName = file.getFileName() != null ? file.getFileName().toString() : file.toString();
            String relPath = workspace.relativePathDisplay(file);
            if (needle.isEmpty()) {
                results.add(new QuickFileMatch(file, fileName, relPath, 100 - Math.min(90, relPath.length())));
                continue;
            }
            int score = scoreMatch(fileName.toLowerCase(Locale.ROOT), relPath.toLowerCase(Locale.ROOT), needle);
            if (score > 0) {
                results.add(new QuickFileMatch(file, fileName, relPath, score));
            }
        }

        results.sort(Comparator
            .comparingInt(QuickFileMatch::score).reversed()
            .thenComparingInt(m -> m.relativePath().length())
            .thenComparing(QuickFileMatch::fileName, String.CASE_INSENSITIVE_ORDER));

        if (limit > 0 && results.size() > limit) {
            return results.subList(0, limit);
        }
        return results;
    }

    private static int scoreMatch(String lowerName, String lowerRel, String needle) {
        if (lowerName.equals(needle)) {
            return 1000;
        }
        if (lowerName.startsWith(needle)) {
            return 850 - lowerName.length();
        }
        int nameIdx = lowerName.indexOf(needle);
        if (nameIdx >= 0) {
            return 700 - nameIdx * 4 - lowerName.length();
        }
        int relIdx = lowerRel.indexOf(needle);
        if (relIdx >= 0) {
            return 450 - relIdx;
        }
        if (isSubsequence(needle, lowerName)) {
            return 300 - lowerName.length();
        }
        return 0;
    }

    private static boolean isSubsequence(String needle, String haystack) {
        int ni = 0;
        for (int hi = 0; hi < haystack.length() && ni < needle.length(); hi++) {
            if (haystack.charAt(hi) == needle.charAt(ni)) {
                ni++;
            }
        }
        return ni == needle.length();
    }
}
