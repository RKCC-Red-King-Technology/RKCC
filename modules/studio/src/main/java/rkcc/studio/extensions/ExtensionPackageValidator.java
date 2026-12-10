package rkcc.studio.extensions;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Validates untrusted VSIX ZIP packages and local extension directories with streaming size/ratio
 * enforcement, duplicate/case-collision detection, symlink/reparse checks, and JSON depth bounds.
 */
public final class ExtensionPackageValidator {

    public record ValidatedStagingResult(
        ExtensionManifest manifest,
        ExtensionCompatibilityReport compatibility,
        long totalPayloadBytes,
        int fileCount,
        List<String> executableArtifacts,
        List<String> securityWarnings
    ) {
        public ValidatedStagingResult {
            executableArtifacts = executableArtifacts == null ? List.of() : List.copyOf(executableArtifacts);
            securityWarnings = securityWarnings == null ? List.of() : List.copyOf(securityWarnings);
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> EXECUTABLE_SUFFIXES = Set.of(
        ".exe", ".dll", ".bat", ".cmd", ".ps1", ".sh", ".msi", ".com", ".vbs", ".so", ".dylib", ".node"
    );

    private final ExtensionCompatibilityAnalyzer compatibilityAnalyzer;
    private final long maxArchiveBytes;
    private final int maxEntryCount;
    private final long maxTotalUncompressedBytes;
    private final long maxManifestBytes;
    private final double maxCompressionRatio;

    public ExtensionPackageValidator(ExtensionCompatibilityAnalyzer compatibilityAnalyzer) {
        this(
            compatibilityAnalyzer,
            ExtensionSecurityPolicy.MAX_ARCHIVE_BYTES,
            ExtensionSecurityPolicy.MAX_ENTRY_COUNT,
            ExtensionSecurityPolicy.MAX_TOTAL_UNCOMPRESSED_BYTES,
            ExtensionSecurityPolicy.MAX_MANIFEST_BYTES,
            ExtensionSecurityPolicy.MAX_COMPRESSION_RATIO
        );
    }

    public ExtensionPackageValidator(
        ExtensionCompatibilityAnalyzer compatibilityAnalyzer,
        long maxArchiveBytes,
        int maxEntryCount,
        long maxTotalUncompressedBytes,
        long maxManifestBytes,
        double maxCompressionRatio
    ) {
        this.compatibilityAnalyzer = Objects.requireNonNull(
            compatibilityAnalyzer, "compatibilityAnalyzer must not be null");
        this.maxArchiveBytes = maxArchiveBytes;
        this.maxEntryCount = maxEntryCount;
        this.maxTotalUncompressedBytes = maxTotalUncompressedBytes;
        this.maxManifestBytes = maxManifestBytes;
        this.maxCompressionRatio = maxCompressionRatio;
    }

    public ValidatedStagingResult extractAndValidateVsix(
        Path vsixFile,
        Path stagingDirectory,
        BooleanSupplier cancelRequested
    ) throws ExtensionOperationException {
        Objects.requireNonNull(vsixFile, "vsixFile must not be null");
        Objects.requireNonNull(stagingDirectory, "stagingDirectory must not be null");

        Path normalizedZip = vsixFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedZip, LinkOption.NOFOLLOW_LINKS)) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_PACKAGE,
                "VSIX package does not exist or is not a regular file: " + normalizedZip
            );
        }
        ExtensionSecurityPolicy.ensureNotSymlinkOrReparsePoint(normalizedZip);

        long archiveBytes;
        try {
            archiveBytes = Files.size(normalizedZip);
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.IO_FAILURE,
                "Unable to inspect VSIX file size: " + normalizedZip,
                ex
            );
        }
        if (archiveBytes > maxArchiveBytes) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "VSIX archive exceeds maximum allowed size (" + archiveBytes + " > " + maxArchiveBytes + " bytes)."
            );
        }

        Path stagingRoot = stagingDirectory.toAbsolutePath().normalize();
        Set<String> exactSeenPaths = new HashSet<>();
        Set<String> lowerCaseCollisions = new HashSet<>();
        List<String> executableArtifacts = new ArrayList<>();
        List<String> securityWarnings = new ArrayList<>();
        long runningExtractedBytes = 0L;
        int entryCount = 0;

        try (ZipFile zip = new ZipFile(normalizedZip.toFile(), StandardCharsets.UTF_8)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                checkCancelled(cancelRequested);
                ZipEntry entry = entries.nextElement();
                entryCount++;
                if (entryCount > maxEntryCount) {
                    throw new ExtensionOperationException(
                        ExtensionOperationException.Reason.SECURITY_VIOLATION,
                        "VSIX archive exceeds maximum entry limit (" + maxEntryCount + ")."
                    );
                }

                String safePath = ExtensionSecurityPolicy.validateRelativePath(entry.getName());
                if (safePath.isEmpty()) {
                    continue;
                }
                if (!exactSeenPaths.add(safePath)) {
                    throw new ExtensionOperationException(
                        ExtensionOperationException.Reason.SECURITY_VIOLATION,
                        "Rejected duplicate VSIX archive entry: " + safePath
                    );
                }
                String lowerPath = safePath.toLowerCase(Locale.ROOT);
                if (!lowerCaseCollisions.add(lowerPath)) {
                    throw new ExtensionOperationException(
                        ExtensionOperationException.Reason.SECURITY_VIOLATION,
                        "Rejected case-insensitive path collision in VSIX archive: " + safePath
                    );
                }

                // Extract extension payload entries inside staging without trusting ZIP headers
                if (entry.isDirectory()) {
                    continue;
                }
                String targetRelative = safePath.startsWith("extension/")
                    ? safePath.substring("extension/".length())
                    : ("__package_meta/" + safePath);
                if (targetRelative.isEmpty()) {
                    continue;
                }

                Path destFile = ExtensionSecurityPolicy.resolveContainedChild(stagingRoot, targetRelative);
                Path parentDir = destFile.getParent();
                if (parentDir != null) {
                    Files.createDirectories(parentDir);
                }

                long compressedHint = entry.getCompressedSize();
                long bytesWritten = streamBoundedEntryToFile(
                    zip, entry, destFile, runningExtractedBytes, compressedHint, cancelRequested);
                runningExtractedBytes += bytesWritten;

                if (isExecutableArtifact(lowerPath)) {
                    executableArtifacts.add(safePath);
                }
            }
        } catch (ExtensionOperationException ex) {
            throw ex;
        } catch (IOException | RuntimeException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_PACKAGE,
                "Malformed or unreadable VSIX archive: " + ex.getMessage(),
                ex
            );
        }

        Path manifestFile = stagingRoot.resolve("package.json");
        if (!Files.isRegularFile(manifestFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_MANIFEST,
                "VSIX archive lacks extension/package.json manifest."
            );
        }

        ExtensionManifest manifest = parseAndValidateManifestFile(manifestFile, normalizedZip.getFileName().toString());
        validateContributedResourcePaths(manifest, stagingRoot, securityWarnings);
        addExecutableWarnings(manifest, executableArtifacts, securityWarnings);
        boolean hasNative = executableArtifacts.stream().anyMatch(ExtensionPackageValidator::isNativeArtifact);
        ExtensionCompatibilityReport compatibility = compatibilityAnalyzer.analyze(manifest, hasNative);

        return new ValidatedStagingResult(
            manifest, compatibility, runningExtractedBytes, entryCount, executableArtifacts, securityWarnings
        );
    }

    public ValidatedStagingResult copyAndValidateLocalDirectory(
        Path sourceDirectory,
        Path stagingDirectory,
        BooleanSupplier cancelRequested
    ) throws ExtensionOperationException {
        Objects.requireNonNull(sourceDirectory, "sourceDirectory must not be null");
        Objects.requireNonNull(stagingDirectory, "stagingDirectory must not be null");

        Path sourceRoot = sourceDirectory.toAbsolutePath().normalize();
        if (!Files.isDirectory(sourceRoot, LinkOption.NOFOLLOW_LINKS)) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_PACKAGE,
                "Extension source directory does not exist: " + sourceRoot
            );
        }
        ExtensionSecurityPolicy.ensureNotSymlinkOrReparsePoint(sourceRoot);

        Path stagingRoot = stagingDirectory.toAbsolutePath().normalize();
        Set<String> lowerCaseSeen = new HashSet<>();
        List<String> executableArtifacts = new ArrayList<>();
        List<String> securityWarnings = new ArrayList<>();
        long[] totalBytes = {0L};
        int[] fileCount = {0};

        try {
            Files.walkFileTree(sourceRoot, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                    throws IOException {
                    if (cancelRequested != null && cancelRequested.getAsBoolean()) {
                        throw new CancelledSignalException();
                    }
                    if (!dir.equals(sourceRoot)) {
                        if (attrs.isSymbolicLink() || attrs.isOther()) {
                            throw new SecuritySignalException(
                                "Rejected symbolic link or junction inside source extension: " + dir);
                        }
                        Path rel = sourceRoot.relativize(dir);
                        try {
                            String validated = ExtensionSecurityPolicy.validateRelativePath(rel.toString());
                            if (!lowerCaseSeen.add(validated.toLowerCase(Locale.ROOT) + "/")) {
                                throw new SecuritySignalException(
                                    "Rejected case-insensitive collision directory: " + validated);
                            }
                        } catch (ExtensionOperationException ex) {
                            throw new SecuritySignalException(ex.getMessage(), ex);
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (cancelRequested != null && cancelRequested.getAsBoolean()) {
                        throw new CancelledSignalException();
                    }
                    if (attrs.isSymbolicLink() || attrs.isOther()) {
                        throw new SecuritySignalException("Rejected symlink/reparse file: " + file);
                    }
                    fileCount[0]++;
                    if (fileCount[0] > maxEntryCount) {
                        throw new SecuritySignalException(
                            "Local extension exceeds maximum allowed entry count (" + maxEntryCount + ").");
                    }
                    Path rel = sourceRoot.relativize(file);
                    Path target;
                    String safeRel;
                    try {
                        safeRel = ExtensionSecurityPolicy.validateRelativePath(rel.toString());
                        if (!lowerCaseSeen.add(safeRel.toLowerCase(Locale.ROOT))) {
                            throw new SecuritySignalException(
                                "Rejected case-insensitive file collision: " + safeRel);
                        }
                        target = ExtensionSecurityPolicy.resolveContainedChild(stagingRoot, safeRel);
                    } catch (ExtensionOperationException ex) {
                        throw new SecuritySignalException(ex.getMessage(), ex);
                    }

                    long size = attrs.size();
                    totalBytes[0] += size;
                    if (totalBytes[0] > maxTotalUncompressedBytes) {
                        throw new SecuritySignalException(
                            "Local extension exceeds maximum allowed total size ("
                                + maxTotalUncompressedBytes + " bytes).");
                    }
                    Path parent = target.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    Files.copy(file, target);
                    if (isExecutableArtifact(safeRel.toLowerCase(Locale.ROOT))) {
                        executableArtifacts.add(safeRel);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (CancelledSignalException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.CANCELLED,
                "Extension directory import cancelled."
            );
        } catch (SecuritySignalException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                ex.getMessage(),
                ex
            );
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.IO_FAILURE,
                "Failed while copying and validating local extension directory: " + ex.getMessage(),
                ex
            );
        }

        Path manifestFile = stagingRoot.resolve("package.json");
        if (!Files.isRegularFile(manifestFile, LinkOption.NOFOLLOW_LINKS)) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_MANIFEST,
                "Local extension directory lacks package.json."
            );
        }
        ExtensionManifest manifest = parseAndValidateManifestFile(manifestFile, sourceRoot.getFileName().toString());
        validateContributedResourcePaths(manifest, stagingRoot, securityWarnings);
        addExecutableWarnings(manifest, executableArtifacts, securityWarnings);
        boolean hasNative = executableArtifacts.stream().anyMatch(ExtensionPackageValidator::isNativeArtifact);
        ExtensionCompatibilityReport compatibility = compatibilityAnalyzer.analyze(manifest, hasNative);

        return new ValidatedStagingResult(
            manifest, compatibility, totalBytes[0], fileCount[0], executableArtifacts, securityWarnings
        );
    }

    public ExtensionManifest parseAndValidateManifestFile(Path manifestFile, String fallbackLabel)
        throws ExtensionOperationException {
        ExtensionSecurityPolicy.ensureNotSymlinkOrReparsePoint(manifestFile);
        try {
            long size = Files.size(manifestFile);
            if (size > maxManifestBytes) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.SECURITY_VIOLATION,
                    "Manifest package.json exceeds 2 MB limit."
                );
            }
            String raw = Files.readString(manifestFile, StandardCharsets.UTF_8);
            String stripped = raw.startsWith("\uFEFF") ? raw.substring(1) : raw;
            JsonNode tree = MAPPER.readTree(stripped);
            if (tree == null || !tree.isObject()) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.INVALID_MANIFEST,
                    "Manifest package.json root must be a JSON object."
                );
            }
            ExtensionSecurityPolicy.validateJsonNestingDepth(tree, ExtensionSecurityPolicy.MAX_JSON_NESTING_DEPTH);

            ExtensionManifest parsed = compatibilityAnalyzer.parsePackageManifestJson(raw, fallbackLabel);
            if (!parsed.manifestValid()) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.INVALID_MANIFEST,
                    "Invalid extension manifest: " + String.join("; ", parsed.validationErrors())
                );
            }
            ExtensionSecurityPolicy.validateExtensionId(parsed.extensionId());
            ExtensionSecurityPolicy.validateVersionSegment(parsed.version());
            return parsed;
        } catch (ExtensionOperationException ex) {
            throw ex;
        } catch (JsonProcessingException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.INVALID_MANIFEST,
                "Malformed manifest JSON: " + ex.getOriginalMessage(),
                ex
            );
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.IO_FAILURE,
                "Unable to read extension manifest: " + ex.getMessage(),
                ex
            );
        }
    }

    private long streamBoundedEntryToFile(
        ZipFile zip,
        ZipEntry entry,
        Path destFile,
        long alreadyExtractedBytes,
        long compressedSizeHint,
        BooleanSupplier cancelRequested
    ) throws IOException, ExtensionOperationException {
        byte[] buffer = new byte[8192];
        long written = 0L;
        try (InputStream in = zip.getInputStream(entry);
             OutputStream out = Files.newOutputStream(destFile, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                checkCancelled(cancelRequested);
                written += read;
                if (alreadyExtractedBytes + written > maxTotalUncompressedBytes) {
                    throw new ExtensionOperationException(
                        ExtensionOperationException.Reason.SECURITY_VIOLATION,
                        "Extraction exceeded total uncompressed size limit ("
                            + maxTotalUncompressedBytes + " bytes)."
                    );
                }
                if (compressedSizeHint > 0
                    && written > 512L * 1024L
                    && ((double) written / (double) compressedSizeHint) > maxCompressionRatio) {
                    throw new ExtensionOperationException(
                        ExtensionOperationException.Reason.SECURITY_VIOLATION,
                        "Rejected potential ZIP bomb during extraction (" + entry.getName() + ")."
                    );
                }
                out.write(buffer, 0, read);
            }
        }
        if ("package.json".equals(destFile.getFileName().toString()) && written > maxManifestBytes) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Extracted package.json exceeds manifest byte limit."
            );
        }
        return written;
    }

    private static void validateContributedResourcePaths(
        ExtensionManifest manifest,
        Path stagingRoot,
        List<String> securityWarnings
    ) throws ExtensionOperationException {
        for (String key : List.of("themes", "snippets", "grammars")) {
            Object raw = manifest.contributes().get(key);
            if (raw instanceof List<?> items) {
                for (Object item : items) {
                    if (item instanceof java.util.Map<?, ?> map) {
                        checkDeclaredPathField(map.get("path"), stagingRoot, key, securityWarnings);
                    }
                }
            }
        }
        Object langs = manifest.contributes().get("languages");
        if (langs instanceof List<?> items) {
            for (Object item : items) {
                if (item instanceof java.util.Map<?, ?> map) {
                    checkDeclaredPathField(map.get("configuration"), stagingRoot, "languages", securityWarnings);
                }
            }
        }
    }

    private static void checkDeclaredPathField(
        Object rawPath,
        Path stagingRoot,
        String contribKey,
        List<String> securityWarnings
    ) throws ExtensionOperationException {
        if (!(rawPath instanceof String pathStr) || pathStr.isBlank()) {
            return;
        }
        Path resolved = ExtensionSecurityPolicy.resolveContainedChild(stagingRoot, pathStr);
        ExtensionSecurityPolicy.ensureNotSymlinkOrReparsePoint(resolved);
        if (!Files.isRegularFile(resolved, LinkOption.NOFOLLOW_LINKS)) {
            securityWarnings.add(
                "Declared contributes." + contribKey + " resource missing from package: " + pathStr);
        }
    }

    private static void addExecutableWarnings(
        ExtensionManifest manifest,
        List<String> executableArtifacts,
        List<String> warnings
    ) {
        if (manifest.hasExecutableEntryPoint()) {
            warnings.add(
                "Extension declares JavaScript entry points ("
                    + (manifest.mainEntryPoint() != null ? manifest.mainEntryPoint() : manifest.browserEntryPoint())
                    + ") which require an Extension Host and will NOT execute.");
        }
        if (!manifest.activationEvents().isEmpty()) {
            warnings.add(
                "Declares " + manifest.activationEvents().size()
                    + " activation event(s); ignored because no JS Extension Host runs in Milestone 06.");
        }
        if (!executableArtifacts.isEmpty()) {
            warnings.add(
                "Detected " + executableArtifacts.size()
                    + " executable/native artifact(s); kept inactive and unexecuted.");
        }
    }

    private static void checkCancelled(BooleanSupplier cancelRequested) throws ExtensionOperationException {
        if (cancelRequested != null && cancelRequested.getAsBoolean()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.CANCELLED,
                "Extension operation cancelled by user."
            );
        }
    }

    public static String readBoundedUtf8(Path file, long maxBytes) throws ExtensionOperationException {
        ExtensionSecurityPolicy.ensureNotSymlinkOrReparsePoint(file);
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.NOT_FOUND,
                    "Resource file does not exist: " + file.getFileName()
                );
            }
            long size = Files.size(file);
            if (size > maxBytes) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.SECURITY_VIOLATION,
                    "Resource file exceeds safety limit (" + size + " > " + maxBytes + " bytes): " + file.getFileName()
                );
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            long total = 0L;
            try (InputStream in = Files.newInputStream(file)) {
                int r;
                while ((r = in.read(buf)) != -1) {
                    total += r;
                    if (total > maxBytes) {
                        throw new ExtensionOperationException(
                            ExtensionOperationException.Reason.SECURITY_VIOLATION,
                            "Resource stream exceeded limit (" + maxBytes + " bytes)."
                        );
                    }
                    baos.write(buf, 0, r);
                }
            }
            String text = baos.toString(StandardCharsets.UTF_8);
            return text.startsWith("\uFEFF") ? text.substring(1) : text;
        } catch (ExtensionOperationException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.IO_FAILURE,
                "Failed reading resource file " + file.getFileName() + ": " + ex.getMessage(),
                ex
            );
        }
    }

    private static boolean isExecutableArtifact(String lowerPath) {
        for (String suffix : EXECUTABLE_SUFFIXES) {
            if (lowerPath.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNativeArtifact(String path) {
        String low = path.toLowerCase(Locale.ROOT);
        return low.endsWith(".node") || low.endsWith(".dll") || low.endsWith(".so")
            || low.endsWith(".dylib") || low.endsWith(".exe");
    }

    private static final class SecuritySignalException extends IOException {
        SecuritySignalException(String msg) {
            super(msg);
        }

        SecuritySignalException(String msg, Throwable cause) {
            super(msg, cause);
        }
    }

    private static final class CancelledSignalException extends IOException {
        CancelledSignalException() {
            super("cancelled");
        }
    }
}
