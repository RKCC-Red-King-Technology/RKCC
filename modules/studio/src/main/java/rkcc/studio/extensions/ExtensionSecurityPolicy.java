package rkcc.studio.extensions;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Mandatory security policy enforcing strict path, identifier, version, symlink/reparse-point,
 * Windows reserved device/ADS name, JSON depth, and size/ratio bounds for untrusted extensions.
 */
public final class ExtensionSecurityPolicy {

    public static final long MAX_ARCHIVE_BYTES = VsixInspectionService.DEFAULT_MAX_ARCHIVE_BYTES;
    public static final long MAX_TOTAL_UNCOMPRESSED_BYTES =
        VsixInspectionService.DEFAULT_MAX_TOTAL_UNCOMPRESSED_BYTES;
    public static final int MAX_ENTRY_COUNT = VsixInspectionService.DEFAULT_MAX_ENTRY_COUNT;
    public static final double MAX_COMPRESSION_RATIO = VsixInspectionService.DEFAULT_MAX_COMPRESSION_RATIO;
    public static final long MAX_MANIFEST_BYTES = VsixInspectionService.DEFAULT_MAX_MANIFEST_BYTES;
    public static final long MAX_RESOURCE_FILE_BYTES = 8L * 1024L * 1024L;
    public static final int MAX_JSON_NESTING_DEPTH = 32;

    private static final Pattern SAFE_EXTENSION_ID =
        Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}\\.[a-z0-9][a-z0-9._-]{0,63}$");
    private static final Pattern SAFE_VERSION =
        Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._+-]{0,63}$");
    private static final Pattern DRIVE_PREFIX = Pattern.compile("^[A-Za-z]:.*");
    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private ExtensionSecurityPolicy() {
    }

    public static String validateExtensionId(String rawId) throws ExtensionOperationException {
        if (rawId == null || rawId.isBlank()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Extension ID must not be empty."
            );
        }
        String norm = rawId.trim().toLowerCase(Locale.ROOT);
        if (!SAFE_EXTENSION_ID.matcher(norm).matches() || norm.contains("..")) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Unsafe or invalid extension ID: " + rawId
            );
        }
        for (String part : norm.split("\\.")) {
            checkNotReservedSegment(part, "extension ID");
        }
        return norm;
    }

    public static String validateVersionSegment(String rawVersion) throws ExtensionOperationException {
        if (rawVersion == null || rawVersion.isBlank()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Extension version must not be empty."
            );
        }
        String trimmed = rawVersion.trim();
        if (!SAFE_VERSION.matcher(trimmed).matches()
            || trimmed.contains("..")
            || trimmed.contains("/")
            || trimmed.contains("\\")
            || trimmed.contains(":")) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Unsafe or invalid extension version segment: " + rawVersion
            );
        }
        checkNotReservedSegment(trimmed, "extension version");
        return trimmed;
    }

    public static String validateRelativePath(String rawEntryPath) throws ExtensionOperationException {
        if (rawEntryPath == null || rawEntryPath.isBlank()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Archive/package entry path must not be empty."
            );
        }
        if (rawEntryPath.indexOf('\0') >= 0) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Rejected NUL byte in entry path."
            );
        }
        if (rawEntryPath.startsWith("\\\\") || rawEntryPath.startsWith("//")) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Rejected UNC network path: " + rawEntryPath
            );
        }
        String unified = rawEntryPath.replace('\\', '/');
        if (unified.startsWith("/") || DRIVE_PREFIX.matcher(unified).matches()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Rejected absolute or drive-letter path: " + rawEntryPath
            );
        }
        if (unified.contains(":")) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Rejected Alternate Data Stream / colon character in path: " + rawEntryPath
            );
        }

        String[] rawSegments = unified.split("/");
        StringBuilder cleaned = new StringBuilder();
        for (String seg : rawSegments) {
            if (seg.isEmpty() || ".".equals(seg)) {
                continue;
            }
            if ("..".equals(seg)) {
                throw new ExtensionOperationException(
                    ExtensionOperationException.Reason.SECURITY_VIOLATION,
                    "Rejected path traversal segment (..) in: " + rawEntryPath
                );
            }
            String trimmedRight = stripTrailingDotsOrSpacesCheck(seg, rawEntryPath);
            checkNotReservedSegment(trimmedRight, "archive/resource entry");
            if (cleaned.length() > 0) {
                cleaned.append('/');
            }
            cleaned.append(seg);
        }
        return cleaned.toString();
    }

    public static Path resolveContainedChild(Path approvedRoot, String relativePath)
        throws ExtensionOperationException {
        Objects.requireNonNull(approvedRoot, "approvedRoot must not be null");
        String safeRel = validateRelativePath(relativePath);
        if (safeRel.isEmpty()) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Empty normalized relative resource path."
            );
        }
        Path base = approvedRoot.toAbsolutePath().normalize();
        Path target = base.resolve(safeRel).normalize();
        if (!target.startsWith(base) || target.equals(base)) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Resolved path escapes extension root: " + relativePath
            );
        }
        return target;
    }

    public static void ensureNotSymlinkOrReparsePoint(Path path) throws ExtensionOperationException {
        if (path == null) {
            return;
        }
        if (Files.isSymbolicLink(path)) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Rejected symbolic link inside extension package: " + path
            );
        }
        try {
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                BasicFileAttributes attrs = Files.readAttributes(
                    path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                // Windows junctions and special OS reparse points expose isOther() when NOFOLLOW_LINKS is used.
                if (attrs.isSymbolicLink() || attrs.isOther()) {
                    throw new ExtensionOperationException(
                        ExtensionOperationException.Reason.SECURITY_VIOLATION,
                        "Rejected filesystem junction/reparse point: " + path
                    );
                }
            }
        } catch (IOException ex) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Unable to verify filesystem link attributes safely for: " + path,
                ex
            );
        }
    }

    public static void validateJsonNestingDepth(JsonNode node, int maxDepth)
        throws ExtensionOperationException {
        validateJsonDepthRecursive(node, 1, maxDepth);
    }

    private static void validateJsonDepthRecursive(JsonNode node, int depth, int maxDepth)
        throws ExtensionOperationException {
        if (depth > maxDepth) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Rejected JSON document exceeding maximum nesting depth (" + maxDepth + ")."
            );
        }
        if (node == null || node.isValueNode() || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                validateJsonDepthRecursive(child, depth + 1, maxDepth);
            }
        } else if (node.isObject()) {
            var it = node.fields();
            while (it.hasNext()) {
                validateJsonDepthRecursive(it.next().getValue(), depth + 1, maxDepth);
            }
        }
    }

    private static void checkNotReservedSegment(String segment, String context)
        throws ExtensionOperationException {
        int dot = segment.indexOf('.');
        String stem = (dot >= 0 ? segment.substring(0, dot) : segment).toUpperCase(Locale.ROOT);
        if (WINDOWS_RESERVED_NAMES.contains(stem)) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Rejected Windows reserved device name in " + context + ": " + segment
            );
        }
    }

    private static String stripTrailingDotsOrSpacesCheck(String segment, String fullPath)
        throws ExtensionOperationException {
        if (segment.endsWith(" ") || (segment.endsWith(".") && !"..".equals(segment))) {
            throw new ExtensionOperationException(
                ExtensionOperationException.Reason.SECURITY_VIOLATION,
                "Rejected trailing space/dot filename spoofing in path: " + fullPath
            );
        }
        return segment;
    }
}
