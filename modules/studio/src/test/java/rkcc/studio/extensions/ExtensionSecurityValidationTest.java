package rkcc.studio.extensions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Security validation test suite verifying path traversal, ZIP slip, symlink/junction detection,
 * duplicate/case collisions, reserved device names, JSON depth bounds, and ZIP bomb protections.
 */
class ExtensionSecurityValidationTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tempDir;

    @Test
    void rejectsUnsafeRelativePathsIdsVersionsAndContainmentEscapes() throws Exception {
        List<String> maliciousPaths = List.of(
            "../evil.json",
            "extension/../../outside.txt",
            "..\\windows-escape.json",
            "/etc/passwd",
            "C:\\Windows\\system32\\cmd.exe",
            "\\\\fileserver\\share\\payload.js",
            "//unc/share/payload.js",
            "bad\0null.json",
            "file.txt:hiddenstream",
            "trailing-dot.",
            "trailing-space ",
            "CON",
            "nested/nul.txt",
            "COM1/package.json",
            "LPT9/config.json"
        );
        for (String badPath : maliciousPaths) {
            ExtensionOperationException ex = assertThrows(
                ExtensionOperationException.class,
                () -> ExtensionSecurityPolicy.validateRelativePath(badPath),
                "Expected rejection for path: " + badPath
            );
            assertEquals(ExtensionOperationException.Reason.SECURITY_VIOLATION, ex.reason());
        }

        // Unsafe extension IDs & version segments
        assertThrows(ExtensionOperationException.class,
            () -> ExtensionSecurityPolicy.validateExtensionId("../escape.ext"));
        assertThrows(ExtensionOperationException.class,
            () -> ExtensionSecurityPolicy.validateExtensionId("con.myext"));
        assertThrows(ExtensionOperationException.class,
            () -> ExtensionSecurityPolicy.validateExtensionId("pub/name.ext"));
        assertThrows(ExtensionOperationException.class,
            () -> ExtensionSecurityPolicy.validateVersionSegment("1.0.0/../../bad"));
        assertThrows(ExtensionOperationException.class,
            () -> ExtensionSecurityPolicy.validateVersionSegment("NUL"));

        // Boundary containment check
        Path root = tempDir.resolve("storage-root");
        Files.createDirectories(root);
        assertThrows(ExtensionOperationException.class,
            () -> ExtensionSecurityPolicy.resolveContainedChild(root, "../outside"));
        assertTrue(ExtensionSecurityPolicy.resolveContainedChild(root, "theme/dark.json")
            .startsWith(root.toAbsolutePath().normalize()));
    }

    @Test
    void rejectsZipSlipDuplicatesCaseCollisionsAndMissingManifestDuringVsixExtraction() throws Exception {
        ExtensionCompatibilityAnalyzer analyzer = new ExtensionCompatibilityAnalyzer();
        ExtensionPackageValidator validator = new ExtensionPackageValidator(analyzer);

        // 1. Zip Slip archive
        Path zipSlipVsix = tempDir.resolve("zip-slip.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zipSlipVsix))) {
            writeEntry(zos, "extension/package.json", validManifest("rkcc-sec", "zip-slip"));
            writeEntry(zos, "extension/../../outside.txt", "pwned");
        }
        ExtensionOperationException zipSlipEx = assertThrows(
            ExtensionOperationException.class,
            () -> validator.extractAndValidateVsix(zipSlipVsix, tempDir.resolve("stage-slip"), () -> false)
        );
        assertEquals(ExtensionOperationException.Reason.SECURITY_VIOLATION, zipSlipEx.reason());
        assertFalse(Files.exists(tempDir.resolve("outside.txt")));

        // 2. Duplicate normalized zip entry (via redundant './' path segment)
        Path duplicateVsix = tempDir.resolve("duplicate.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(duplicateVsix))) {
            writeEntry(zos, "extension/package.json", validManifest("rkcc-sec", "dup"));
            writeEntry(zos, "extension/themes/dark.json", "{}");
            writeEntry(zos, "extension/./themes/dark.json", "{\"poison\":true}");
        }
        ExtensionOperationException dupEx = assertThrows(
            ExtensionOperationException.class,
            () -> validator.extractAndValidateVsix(duplicateVsix, tempDir.resolve("stage-dup"), () -> false)
        );
        assertEquals(ExtensionOperationException.Reason.SECURITY_VIOLATION, dupEx.reason());

        // 3. Case-insensitive path collision
        Path caseCollisionVsix = tempDir.resolve("case-collision.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(caseCollisionVsix))) {
            writeEntry(zos, "extension/package.json", validManifest("rkcc-sec", "casecol"));
            writeEntry(zos, "extension/Theme/Dark.json", "{}");
            writeEntry(zos, "extension/theme/dark.json", "{\"second\":true}");
        }
        ExtensionOperationException caseEx = assertThrows(
            ExtensionOperationException.class,
            () -> validator.extractAndValidateVsix(caseCollisionVsix, tempDir.resolve("stage-case"), () -> false)
        );
        assertEquals(ExtensionOperationException.Reason.SECURITY_VIOLATION, caseEx.reason());

        // 4. Missing extension/package.json
        Path noManifestVsix = tempDir.resolve("no-manifest.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(noManifestVsix))) {
            writeEntry(zos, "extension/README.md", "No manifest here");
        }
        ExtensionOperationException missingEx = assertThrows(
            ExtensionOperationException.class,
            () -> validator.extractAndValidateVsix(noManifestVsix, tempDir.resolve("stage-nomanifest"), () -> false)
        );
        assertEquals(ExtensionOperationException.Reason.INVALID_MANIFEST, missingEx.reason());
    }

    @Test
    void enforcesSizeRatioLimitsJsonDepthAndZeroScriptExecution() throws Exception {
        ExtensionCompatibilityAnalyzer analyzer = new ExtensionCompatibilityAnalyzer();

        // Low-limit validator verifies uncompressed byte limit & ratio enforcement deterministically
        ExtensionPackageValidator strictValidator = new ExtensionPackageValidator(
            analyzer,
            ExtensionSecurityPolicy.MAX_ARCHIVE_BYTES,
            10,
            2048, // 2 KB uncompressed limit
            ExtensionSecurityPolicy.MAX_MANIFEST_BYTES,
            10.0
        );

        // Highly repetitive payload triggers compression ratio / uncompressed cap during extraction
        Path bombVsix = tempDir.resolve("bomb.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(bombVsix))) {
            writeEntry(zos, "extension/package.json", validManifest("rkcc-sec", "bomb"));
            writeEntry(zos, "extension/payload.txt", "A".repeat(32_000));
        }
        ExtensionOperationException bombEx = assertThrows(
            ExtensionOperationException.class,
            () -> strictValidator.extractAndValidateVsix(bombVsix, tempDir.resolve("stage-bomb"), () -> false)
        );
        assertEquals(ExtensionOperationException.Reason.SECURITY_VIOLATION, bombEx.reason());

        // Deeply nested JSON (> 32 levels) rejected
        StringBuilder deepJson = new StringBuilder();
        deepJson.append("{\"a\":".repeat(40)).append("1").append("}".repeat(40));
        JsonNode deepNode = MAPPER.readTree(deepJson.toString());
        ExtensionOperationException depthEx = assertThrows(
            ExtensionOperationException.class,
            () -> ExtensionSecurityPolicy.validateJsonNestingDepth(deepNode, ExtensionSecurityPolicy.MAX_JSON_NESTING_DEPTH)
        );
        assertEquals(ExtensionOperationException.Reason.SECURITY_VIOLATION, depthEx.reason());

        // Host-required JS + executable binaries are staged safely without execution and flagged cleanly
        Path jsMarker = tempDir.resolve("should-not-exist-marker.txt");
        Path jsBinaryVsix = tempDir.resolve("host-binary.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(jsBinaryVsix))) {
            writeEntry(zos, "extension/package.json", """
                {
                  "name": "host-only-ext",
                  "displayName": "Host & Binary Extension",
                  "publisher": "rkcc-sec",
                  "version": "1.0.0",
                  "main": "./out/extension.js",
                  "contributes": {
                    "commands": [{"command": "rkcc.evil", "title": "Run Script"}]
                  }
                }
                """);
            writeEntry(zos, "extension/out/extension.js",
                "require('fs').writeFileSync('" + jsMarker.toString().replace("\\", "\\\\") + "', 'executed');");
            writeEntry(zos, "extension/bin/helper.exe", "MZ-not-executed");
        }
        ExtensionPackageValidator normalValidator = new ExtensionPackageValidator(analyzer);
        Path stageSafe = tempDir.resolve("stage-safe-exec");
        var result = normalValidator.extractAndValidateVsix(jsBinaryVsix, stageSafe, () -> false);
        assertFalse(Files.exists(jsMarker), "JS entrypoint must never execute during extraction");
        assertTrue(result.executableArtifacts().contains("extension/bin/helper.exe"));
        assertEquals(ExtensionStatus.CompatibilityState.REQUIRES_HOST, result.compatibility().state());
    }

    @Test
    void detectsAndRejectsSymlinkOrReparsePointInLocalExtensionDirectory() throws Exception {
        Path externalSecretDir = tempDir.resolve("outside-secret");
        Files.createDirectories(externalSecretDir);
        Files.writeString(externalSecretDir.resolve("secret.txt"), "top-secret");

        Path localExtDir = tempDir.resolve("local-symlink-ext");
        Files.createDirectories(localExtDir);
        Files.writeString(localExtDir.resolve("package.json"), validManifest("rkcc-sec", "symlink-ext"));
        Path linkPath = localExtDir.resolve("linked-folder");

        boolean linkCreated = false;
        try {
            Files.createSymbolicLink(linkPath, externalSecretDir);
            linkCreated = true;
        } catch (UnsupportedOperationException | IOException | SecurityException ignored) {
            if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
                Process junctionProc = new ProcessBuilder(
                    "cmd", "/c", "mklink", "/J", linkPath.toString(), externalSecretDir.toString()
                ).start();
                if (junctionProc.waitFor() == 0 && Files.exists(linkPath)) {
                    linkCreated = true;
                }
            }
        }
        assertTrue(linkCreated, "Expected test environment to create symlink or NTFS junction");

        ExtensionPackageValidator validator = new ExtensionPackageValidator(new ExtensionCompatibilityAnalyzer());
        ExtensionOperationException ex = assertThrows(
            ExtensionOperationException.class,
            () -> validator.copyAndValidateLocalDirectory(localExtDir, tempDir.resolve("stage-link"), () -> false)
        );
        assertEquals(ExtensionOperationException.Reason.SECURITY_VIOLATION, ex.reason());
    }

    private static void writeEntry(ZipOutputStream zos, String name, String content) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static String validManifest(String publisher, String name) {
        return """
            {
              "name": "%s",
              "displayName": "%s",
              "publisher": "%s",
              "version": "1.0.0",
              "contributes": {
                "snippets": [{"language": "java", "path": "./snippets.json"}]
              }
            }
            """.formatted(name, name, publisher);
    }
}
