package rkcc.studio.extensions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies untrusted VSIX archive rejection against ZIP Slip, path traversal, absolute paths,
 * entry count/size bombs, malformed archives, missing manifests, and executable artifact detection.
 */
class VsixInspectionSecurityTest {

    @TempDir
    Path tempDir;

    @Test
    void inspectsValidThemeVsixAndDetectsExecutablesWithoutExecution() throws IOException {
        Path vsix = tempDir.resolve("theme-and-js.vsix");
        String manifest = """
            {
              "name": "violet-ext",
              "displayName": "Violet Extension",
              "publisher": "rkcc-test",
              "version": "1.4.2",
              "description": "Mixed declarative theme and extension entry",
              "main": "./out/extension.js",
              "contributes": {
                "themes": [{"label": "Violet", "uiTheme": "vs-dark", "path": "./themes/v.json"}]
              }
            }
            """;
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(vsix))) {
            writeEntry(zos, "extension/package.json", manifest.getBytes(StandardCharsets.UTF_8));
            writeEntry(zos, "extension/out/extension.js", "console.log('never executed');".getBytes(StandardCharsets.UTF_8));
            writeEntry(zos, "extension/bin/helper.dll", new byte[] {1, 2, 3, 4});
        }

        VsixInspectionService inspector = new VsixInspectionService();
        var report = inspector.inspect(vsix);
        assertTrue(report.hasPackageManifest());
        assertEquals(3, report.entryCount());
        assertEquals("rkcc-test.violet-ext", report.extensionDescriptor().extensionId());
        assertEquals("1.4.2", report.extensionDescriptor().version());
        assertTrue(report.executableArtifacts().contains("extension/bin/helper.dll"));
        assertTrue(report.executableArtifacts().contains("./out/extension.js"));
        assertFalse(report.securityWarnings().isEmpty());
        assertEquals(
            ExtensionStatus.CompatibilityState.REQUIRES_HOST,
            report.extensionDescriptor().compatibility().state()
        );
    }

    @Test
    void rejectsZipSlipTraversalAndAbsoluteArchivePaths() throws IOException {
        Path traversalVsix = tempDir.resolve("zip-slip.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(traversalVsix))) {
            writeEntry(zos, "../../evil.txt", "bad".getBytes(StandardCharsets.UTF_8));
        }

        Path absVsix = tempDir.resolve("abs-path.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(absVsix))) {
            writeEntry(zos, "/etc/passwd", "bad".getBytes(StandardCharsets.UTF_8));
        }

        Path winDriveVsix = tempDir.resolve("drive-path.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(winDriveVsix))) {
            writeEntry(zos, "C:\\Windows\\system.ini", "bad".getBytes(StandardCharsets.UTF_8));
        }

        VsixInspectionService inspector = new VsixInspectionService();
        assertThrows(IOException.class, () -> inspector.inspect(traversalVsix));
        assertThrows(IOException.class, () -> inspector.inspect(absVsix));
        assertThrows(IOException.class, () -> inspector.inspect(winDriveVsix));
    }

    @Test
    void rejectsExcessiveEntriesOversizedManifestAndMalformedArchive() throws IOException {
        Path tooManyEntries = tempDir.resolve("many.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(tooManyEntries))) {
            for (int i = 0; i < 12; i++) {
                writeEntry(zos, "extension/f" + i + ".txt", new byte[] {1});
            }
        }
        VsixInspectionService tightEntriesInspector = new VsixInspectionService(
            new ExtensionCompatibilityAnalyzer(), 1024 * 1024, 5, 10 * 1024 * 1024, 4096, 50.0);
        assertThrows(IOException.class, () -> tightEntriesInspector.inspect(tooManyEntries));

        Path oversizedManifest = tempDir.resolve("big-manifest.vsix");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(oversizedManifest))) {
            byte[] largeJson = ("{\"name\":\"x\",\"publisher\":\"p\",\"version\":\"1.0.0\",\"description\":\""
                + "a".repeat(5000) + "\"}").getBytes(StandardCharsets.UTF_8);
            writeEntry(zos, "extension/package.json", largeJson);
        }
        assertThrows(IOException.class, () -> tightEntriesInspector.inspect(oversizedManifest));

        Path corruptZip = tempDir.resolve("corrupt.vsix");
        Files.writeString(corruptZip, "this is not a zip file at all");
        assertThrows(IOException.class, () -> tightEntriesInspector.inspect(corruptZip));
    }

    private static void writeEntry(ZipOutputStream zos, String name, byte[] bytes) throws IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(bytes);
        zos.closeEntry();
    }
}
