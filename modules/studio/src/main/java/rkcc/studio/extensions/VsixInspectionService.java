package rkcc.studio.extensions;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Hardened read-only VSIX package inspector treating all archives as untrusted ZIP inputs.
 * Reads metadata directly from streams with strict entry, path, ratio, and byte limits without
 * extracting archives to disk or executing any bundled code.
 */
public final class VsixInspectionService {

    public static final long DEFAULT_MAX_ARCHIVE_BYTES = 100L * 1024L * 1024L;
    public static final int DEFAULT_MAX_ENTRY_COUNT = 5_000;
    public static final long DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES = 250L * 1024L * 1024L;
    public static final long DEFAULT_MAX_MANIFEST_BYTES = 2L * 1024L * 1024L;
    public static final double DEFAULT_MAX_COMPRESSION_RATIO = 50.0;

    private static final Pattern DRIVE_PREFIX = Pattern.compile("^[A-Za-z]:.*");
    private static final Set<String> EXECUTABLE_SUFFIXES = Set.of(
        ".exe", ".dll", ".bat", ".cmd", ".ps1", ".sh", ".msi", ".com", ".vbs", ".so", ".dylib", ".node"
    );

    public record VsixInspectionReport(
        Path vsixPath,
        long packageSizeBytes,
        int entryCount,
        long totalDeclaredUncompressedBytes,
        boolean hasPackageManifest,
        ExtensionDescriptor extensionDescriptor,
        List<String> executableArtifacts,
        List<String> securityWarnings
    ) {
        public VsixInspectionReport {
            executableArtifacts = executableArtifacts == null ? List.of() : List.copyOf(executableArtifacts);
            securityWarnings = securityWarnings == null ? List.of() : List.copyOf(securityWarnings);
        }
    }

    private final ExtensionCompatibilityAnalyzer compatibilityAnalyzer;
    private final long maxArchiveBytes;
    private final int maxEntryCount;
    private final long maxTotalUncompressedBytes;
    private final long maxManifestBytes;
    private final double maxCompressionRatio;

    public VsixInspectionService() {
        this(
            new ExtensionCompatibilityAnalyzer(),
            DEFAULT_MAX_ARCHIVE_BYTES,
            DEFAULT_MAX_ENTRY_COUNT,
            DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES,
            DEFAULT_MAX_MANIFEST_BYTES,
            DEFAULT_MAX_COMPRESSION_RATIO
        );
    }

    public VsixInspectionService(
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

    public VsixInspectionReport inspect(Path vsixFile) throws IOException {
        Objects.requireNonNull(vsixFile, "vsixFile must not be null");
        Path normalized = vsixFile.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalized)) {
            throw new IOException("VSIX archive does not exist: " + normalized);
        }
        long archiveSize = Files.size(normalized);
        if (archiveSize > maxArchiveBytes) {
            throw new IOException(
                "VSIX archive exceeds maximum allowed size (" + archiveSize + " > " + maxArchiveBytes + " bytes).");
        }

        List<String> executables = new ArrayList<>();
        List<String> securityWarnings = new ArrayList<>();
        int entryCount = 0;
        long totalUncompressed = 0L;
        ZipEntry manifestEntry = null;

        try (ZipFile zip = new ZipFile(normalized.toFile(), StandardCharsets.UTF_8)) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                entryCount++;
                if (entryCount > maxEntryCount) {
                    throw new IOException("VSIX archive exceeds maximum entry limit (" + maxEntryCount + ").");
                }

                String entryName = entry.getName();
                validateSafeArchiveEntryName(entryName);

                long size = entry.getSize();
                long compressed = entry.getCompressedSize();
                if (size > 0) {
                    totalUncompressed += size;
                    if (totalUncompressed > maxTotalUncompressedBytes) {
                        throw new IOException("VSIX archive exceeds maximum uncompressed size limit.");
                    }
                    if (compressed > 0 && ((double) size / (double) compressed) > maxCompressionRatio
                        && size > 1024L * 1024L) {
                        throw new IOException("Rejected potential zip-bomb compression ratio in entry: " + entryName);
                    }
                }

                String lower = entryName.toLowerCase(Locale.ROOT);
                if (!entry.isDirectory()) {
                    if (isExecutableArtifact(lower)) {
                        executables.add(entryName);
                    }
                    if ("extension/package.json".equals(entryName)) {
                        manifestEntry = entry;
                    }
                }
            }

            boolean hasManifest = manifestEntry != null;
            ExtensionManifest manifest;
            if (!hasManifest) {
                manifest = compatibilityAnalyzer.parsePackageManifestJson("", normalized.getFileName().toString());
                securityWarnings.add("No extension/package.json manifest found inside VSIX package.");
            } else {
                String jsonText = readBoundedEntryText(zip, manifestEntry, maxManifestBytes, maxCompressionRatio);
                manifest = compatibilityAnalyzer.parsePackageManifestJson(
                    jsonText, normalized.getFileName().toString());
            }

            if (manifest.hasExecutableEntryPoint()) {
                if (manifest.mainEntryPoint() != null) {
                    executables.add(manifest.mainEntryPoint());
                }
                if (manifest.browserEntryPoint() != null) {
                    executables.add(manifest.browserEntryPoint());
                }
                securityWarnings.add("Contains JavaScript entry points; never executed during inspection.");
            }
            boolean hasNative = executables.stream().anyMatch(p -> {
                String low = p.toLowerCase(Locale.ROOT);
                return low.endsWith(".node") || low.endsWith(".dll")
                    || low.endsWith(".so") || low.endsWith(".dylib") || low.endsWith(".exe");
            });
            if (!executables.isEmpty()) {
                securityWarnings.add("Executable or native artifacts detected inside package (" + executables.size() + ").");
            }

            ExtensionCompatibilityReport compat = hasManifest
                ? compatibilityAnalyzer.analyze(manifest, hasNative)
                : new ExtensionCompatibilityReport(
                    ExtensionStatus.CompatibilityState.INVALID,
                    ExtensionStatus.CompatibilityCategory.INVALID,
                    List.of(ExtensionStatus.CompatibilityCategory.INVALID),
                    List.of("Missing extension/package.json inside archive"),
                    List.of("Valid VSIX archive must contain extension/package.json"),
                    "VSIX package lacks extension/package.json manifest."
                );

            ExtensionDescriptor descriptor = new ExtensionDescriptor(
                manifest,
                ExtensionSource.Kind.VSIX_PACKAGE,
                normalized,
                List.of(),
                List.of(),
                false,
                compat,
                false
            );

            return new VsixInspectionReport(
                normalized,
                archiveSize,
                entryCount,
                totalUncompressed,
                hasManifest,
                descriptor,
                executables.stream().distinct().toList(),
                securityWarnings
            );
        } catch (IOException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new IOException("Malformed VSIX archive: " + normalized, ex);
        }
    }

    public static void validateSafeArchiveEntryName(String entryName) throws IOException {
        if (entryName == null || entryName.isBlank()) {
            throw new IOException("Unsafe VSIX archive entry with empty path.");
        }
        if (entryName.indexOf('\0') >= 0) {
            throw new IOException("Unsafe NUL byte in VSIX entry path.");
        }
        String normalized = entryName.replace('\\', '/');
        if (normalized.startsWith("/") || DRIVE_PREFIX.matcher(normalized).matches()) {
            throw new IOException("Rejected absolute path in VSIX archive: " + entryName);
        }
        for (String seg : normalized.split("/")) {
            if ("..".equals(seg)) {
                throw new IOException("Rejected path traversal (Zip Slip) in VSIX archive: " + entryName);
            }
        }
    }

    private static String readBoundedEntryText(
        ZipFile zip,
        ZipEntry entry,
        long maxBytes,
        double maxRatio
    ) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            long total = 0L;
            long compressedSize = entry.getCompressedSize();
            int read;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new IOException(
                        "VSIX manifest exceeds safety size limit (" + maxBytes + " bytes).");
                }
                if (compressedSize > 0 && total > 256L * 1024L && ((double) total / (double) compressedSize) > maxRatio) {
                    throw new IOException("Rejected excessive manifest decompression ratio.");
                }
                out.write(buf, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private static boolean isExecutableArtifact(String lowerName) {
        for (String suffix : EXECUTABLE_SUFFIXES) {
            if (lowerName.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }
}
