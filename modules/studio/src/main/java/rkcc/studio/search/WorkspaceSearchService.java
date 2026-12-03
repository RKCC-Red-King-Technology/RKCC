package rkcc.studio.search;

import rkcc.studio.workspace.WorkspaceModel;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.DoubleConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Multi-file workspace text search supporting regex, case-sensitivity, whole-word matching,
 * include/exclude filters, binary-file skipping, progress updates, and cancellation.
 */
public final class WorkspaceSearchService {

    public record SearchOptions(
        String query,
        boolean caseSensitive,
        boolean wholeWord,
        boolean regex,
        String includeFilter,
        String excludeFilter
    ) {
    }

    public record LineMatch(int lineNumber, int column, int matchLength, String linePreview) {
    }

    public record FileSearchResult(Path file, String relativePath, List<LineMatch> matches) {
    }

    public record SearchReport(
        List<FileSearchResult> fileResults,
        int totalMatchCount,
        int filesSearched,
        boolean cancelled,
        boolean truncated
    ) {
    }

    private static final int MAX_FILE_SIZE_BYTES = 2 * 1024 * 1024;
    private static final int MAX_TOTAL_MATCHES = 2_000;
    private static final Set<String> DEFAULT_EXCLUDES = QuickFileSearchService.DEFAULT_SKIPPED_DIRS;

    public Pattern compilePattern(SearchOptions options) {
        Objects.requireNonNull(options, "options must not be null");
        if (options.query() == null || options.query().isEmpty()) {
            throw new IllegalArgumentException("Search query cannot be empty.");
        }
        String rawPattern = options.regex() ? options.query() : Pattern.quote(options.query());
        if (options.wholeWord()) {
            rawPattern = "\\b(?:" + rawPattern + ")\\b";
        }
        int flags = options.caseSensitive() ? Pattern.MULTILINE : (Pattern.MULTILINE | Pattern.CASE_INSENSITIVE);
        try {
            return Pattern.compile(rawPattern, flags);
        } catch (PatternSyntaxException ex) {
            throw new IllegalArgumentException("Invalid regular expression: " + ex.getDescription(), ex);
        }
    }

    public SearchReport search(
        WorkspaceModel workspace,
        SearchOptions options,
        AtomicBoolean cancelled,
        DoubleConsumer progressCallback
    ) {
        Objects.requireNonNull(workspace, "workspace must not be null");
        Pattern pattern = compilePattern(options);
        if (workspace.isEmpty()) {
            return new SearchReport(List.of(), 0, 0, false, false);
        }

        List<PathMatcher> includeMatchers = parseMatchers(options.includeFilter());
        List<PathMatcher> excludeMatchers = parseMatchers(options.excludeFilter());
        List<String> excludeSubstrings = parseExcludeSubstrings(options.excludeFilter());

        List<Path> candidates = collectCandidates(workspace, includeMatchers, excludeMatchers, excludeSubstrings, cancelled);
        if (cancelled != null && cancelled.get()) {
            return new SearchReport(List.of(), 0, 0, true, false);
        }
        List<FileSearchResult> results = new ArrayList<>();
        int totalMatches = 0;
        boolean truncated = false;

        for (int i = 0; i < candidates.size(); i++) {
            if (cancelled != null && cancelled.get()) {
                return new SearchReport(results, totalMatches, i, true, truncated);
            }
            if (progressCallback != null) {
                progressCallback.accept((double) (i + 1) / Math.max(1, candidates.size()));
            }
            Path file = candidates.get(i);
            List<LineMatch> matches = searchSingleFile(file, pattern, MAX_TOTAL_MATCHES - totalMatches);
            if (!matches.isEmpty()) {
                results.add(new FileSearchResult(file, workspace.relativePathDisplay(file), matches));
                totalMatches += matches.size();
                if (totalMatches >= MAX_TOTAL_MATCHES) {
                    truncated = true;
                    break;
                }
            }
        }
        return new SearchReport(results, totalMatches, candidates.size(), cancelled != null && cancelled.get(), truncated);
    }

    private static List<Path> collectCandidates(
        WorkspaceModel workspace,
        List<PathMatcher> includeMatchers,
        List<PathMatcher> excludeMatchers,
        List<String> excludeSubstrings,
        AtomicBoolean cancelled
    ) {
        List<Path> files = new ArrayList<>();
        for (Path root : workspace.rootFolders()) {
            if (!Files.isDirectory(root)) {
                continue;
            }
            try {
                Files.walkFileTree(root, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        if (cancelled != null && cancelled.get()) {
                            return FileVisitResult.TERMINATE;
                        }
                        if (!dir.equals(root) && dir.getFileName() != null) {
                            String name = dir.getFileName().toString();
                            if (DEFAULT_EXCLUDES.contains(name) || excludeSubstrings.contains(name)) {
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                            if (matchesAny(dir, root.relativize(dir), excludeMatchers)) {
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (cancelled != null && cancelled.get()) {
                            return FileVisitResult.TERMINATE;
                        }
                        if (!Files.isRegularFile(file) || attrs.size() > MAX_FILE_SIZE_BYTES) {
                            return FileVisitResult.CONTINUE;
                        }
                        Path rel = root.relativize(file);
                        if (!includeMatchers.isEmpty() && !matchesAny(file, rel, includeMatchers)) {
                            return FileVisitResult.CONTINUE;
                        }
                        if (matchesAny(file, rel, excludeMatchers)) {
                            return FileVisitResult.CONTINUE;
                        }
                        if (!isLikelyBinary(file)) {
                            files.add(file.toAbsolutePath().normalize());
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException ignored) {
            }
        }
        return files;
    }

    private static List<LineMatch> searchSingleFile(Path file, Pattern pattern, int maxRemaining) {
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            return List.of();
        }
        List<LineMatch> matches = new ArrayList<>();
        String[] lines = content.split("\\R", -1);
        for (int lineIdx = 0; lineIdx < lines.length; lineIdx++) {
            String lineText = lines[lineIdx];
            Matcher matcher = pattern.matcher(lineText);
            while (matcher.find()) {
                int len = Math.max(1, matcher.end() - matcher.start());
                String preview = lineText.trim();
                if (preview.length() > 160) {
                    preview = preview.substring(0, 160) + "...";
                }
                matches.add(new LineMatch(lineIdx + 1, matcher.start() + 1, len, preview));
                if (matches.size() >= maxRemaining) {
                    return matches;
                }
                if (matcher.end() == matcher.start()) {
                    break;
                }
            }
        }
        return matches;
    }

    private static boolean isLikelyBinary(Path file) {
        byte[] buf = new byte[4096];
        try (InputStream in = Files.newInputStream(file)) {
            int read = in.read(buf);
            for (int i = 0; i < read; i++) {
                if (buf[i] == 0) {
                    return true;
                }
            }
            return false;
        } catch (IOException ex) {
            return true;
        }
    }

    private static List<PathMatcher> parseMatchers(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<PathMatcher> matchers = new ArrayList<>();
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String glob = trimmed.contains("*") || trimmed.contains("?")
                ? trimmed
                : "*" + trimmed + "*";
            try {
                matchers.add(FileSystems.getDefault().getPathMatcher("glob:" + glob));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return matchers;
    }

    private static List<String> parseExcludeSubstrings(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (String token : raw.split(",")) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty() && !trimmed.contains("*") && !trimmed.contains("?")) {
                names.add(trimmed);
            }
        }
        return names;
    }

    private static boolean matchesAny(Path file, Path rel, List<PathMatcher> matchers) {
        if (matchers.isEmpty()) {
            return false;
        }
        Path name = file.getFileName();
        for (PathMatcher m : matchers) {
            if ((name != null && m.matches(name)) || m.matches(rel)) {
                return true;
            }
        }
        return false;
    }
}
