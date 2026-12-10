package rkcc.studio.compiler.configuration;

import rkcc.studio.compiler.artifacts.ArtifactType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Safely deletes only verified compiler build artifacts strictly inside an approved build output
 * folder — never deleting workspace sources, home folders, or arbitrary paths.
 */
public final class SafeBuildCleanupService {

    public record CleanResult(
        boolean success,
        Path buildDirectory,
        List<Path> deletedArtifacts,
        String summary
    ) {
        public CleanResult {
            deletedArtifacts = deletedArtifacts == null ? List.of() : List.copyOf(deletedArtifacts);
            summary = summary == null ? "" : summary;
        }
    }

    public CleanResult cleanBuildDirectory(Path workspaceRoot, Path requestedBuildDir) {
        if (requestedBuildDir == null) {
            return new CleanResult(false, null, List.of(), "Build directory must not be null.");
        }
        Path normalized = requestedBuildDir.toAbsolutePath().normalize();
        if (!isSafeBuildDirectory(workspaceRoot, normalized)) {
            return new CleanResult(
                false,
                normalized,
                List.of(),
                "Refused clean operation: target is not an isolated build output directory (" + normalized + ")."
            );
        }
        if (!Files.exists(normalized, LinkOption.NOFOLLOW_LINKS)) {
            return new CleanResult(true, normalized, List.of(), "Build directory is already clean.");
        }
        if (Files.isSymbolicLink(normalized) || !Files.isDirectory(normalized, LinkOption.NOFOLLOW_LINKS)) {
            return new CleanResult(
                false,
                normalized,
                List.of(),
                "Refused clean operation on non-directory or symbolic link build path."
            );
        }

        List<Path> deleted = new ArrayList<>();
        try (var stream = Files.walk(normalized, 6)) {
            List<Path> files = stream
                .filter(p -> !p.equals(normalized))
                .filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                .toList();
            for (Path file : files) {
                if (isKnownArtifactOrReport(file)) {
                    Files.deleteIfExists(file);
                    deleted.add(file);
                }
            }
            // Remove empty directories created inside the build output folder cleanly
            try (var dirsStream = Files.walk(normalized, 6)) {
                List<Path> dirs = dirsStream
                    .filter(p -> !p.equals(normalized))
                    .filter(p -> Files.isDirectory(p, LinkOption.NOFOLLOW_LINKS))
                    .sorted((a, b) -> Integer.compare(b.getNameCount(), a.getNameCount()))
                    .toList();
                for (Path dir : dirs) {
                    try (var children = Files.list(dir)) {
                        if (children.findAny().isEmpty()) {
                            Files.deleteIfExists(dir);
                        }
                    }
                }
            }
            return new CleanResult(
                true,
                normalized,
                deleted,
                "Cleaned " + deleted.size() + " generated build artifact(s) inside " + normalized.getFileName() + "."
            );
        } catch (IOException ex) {
            return new CleanResult(
                false,
                normalized,
                deleted,
                "Clean failed after removing " + deleted.size() + " file(s): " + ex.getMessage()
            );
        }
    }

    public static boolean isSafeBuildDirectory(Path workspaceRoot, Path candidateDir) {
        if (candidateDir == null) {
            return false;
        }
        Path norm = candidateDir.toAbsolutePath().normalize();
        if (norm.getNameCount() < 2) {
            return false; // Never operate near filesystem roots like C:\ or /
        }
        Path userHome = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        if (norm.equals(userHome)) {
            return false;
        }
        if (workspaceRoot != null) {
            Path wsNorm = workspaceRoot.toAbsolutePath().normalize();
            if (norm.equals(wsNorm)) {
                return false; // Never treat workspace root itself as disposable build output
            }
            if (!norm.startsWith(wsNorm)) {
                // Allow dedicated studio build directory under temp or user app data only
                Path tempDir = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
                if (!norm.startsWith(tempDir)) {
                    return false;
                }
            }
        }
        String leaf = norm.getFileName() != null ? norm.getFileName().toString().toLowerCase(Locale.ROOT) : "";
        return leaf.contains("build") || leaf.contains("out") || leaf.contains("target") || leaf.startsWith(".rkcc");
    }

    private static boolean isKnownArtifactOrReport(Path file) {
        String name = file.getFileName() != null ? file.getFileName().toString().toLowerCase(Locale.ROOT) : "";
        if (name.endsWith(".java") || name.endsWith(".md") || PORTABLE_NAME.equals(name)) {
            return false;
        }
        ArtifactType type = ArtifactType.classifyFileName(name);
        return type != ArtifactType.OTHER || name.endsWith(".json");
    }

    private static final String PORTABLE_NAME = PortableCompilerConfigRepository.PORTABLE_FILENAME.toLowerCase(Locale.ROOT);
}
