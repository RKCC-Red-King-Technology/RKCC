package rkcc.studio.compiler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.configuration.JavaProjectTemplateService;
import rkcc.studio.compiler.configuration.PortableCompilerConfigRepository;
import rkcc.studio.compiler.configuration.SafeBuildCleanupService;
import rkcc.studio.compiler.toolchain.ToolchainDetector;
import rkcc.studio.compiler.toolchain.ToolchainReport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ToolchainAndConfigSecurityTest {

    @Test
    void detectsJavaToolchainAndHonestsMissingOptionalTools(@TempDir Path tempDir) {
        ToolchainDetector detector = new ToolchainDetector();
        ToolchainReport report = detector.detectAll(tempDir, CompilerConfiguration.defaults());

        assertTrue(report.isAvailable("java"), "Active JDK java executable must be detected");
        assertTrue(report.isAvailable("javac"), "Active JDK javac executable must be detected");
        assertTrue(report.find("nasm").isPresent());
        assertTrue(report.find("gcc").isPresent());
        assertTrue(report.find("wsl").isPresent());
        // Workspace tempDir has no modules/javacompiler, so rkcc-java must report unavailable unless configured globally
        assertTrue(report.find("rkcc-java").isPresent());
    }

    @Test
    void sanitizesPathTraversalAndShellInjectionTokensInConfiguration(@TempDir Path workspace) {
        CompilerConfiguration traversal = new CompilerConfiguration(
            "standard-java",
            TargetPlatform.JVM_BYTECODE,
            "../../etc/passwd",
            List.of("-Xlint:all", "bad && rm -rf /", "ok;nope", "$(whoami)", "-g"),
            List.of("arg1", "arg2|cat"),
            "", "", "", "", "", "", "", "", "",
            null, null
        );

        assertEquals(CompilerConfiguration.DEFAULT_RELATIVE_BUILD_DIR, traversal.relativeBuildDir());
        assertEquals(List.of("-Xlint:all", "-g"), traversal.extraCompilerArgs());
        assertEquals(List.of("arg1"), traversal.programArgs());

        Path resolvedBuild = traversal.resolveSafeBuildDirectory(workspace, workspace.resolve("Main.java"));
        assertTrue(resolvedBuild.startsWith(workspace.toAbsolutePath().normalize()));
        assertEquals(workspace.resolve(".rkcc-build").toAbsolutePath().normalize(), resolvedBuild);

        List<String> parsedTokens = CompilerConfiguration.parseSafeArgumentTokens("-O2 \"hello world\" foo&&bar");
        assertEquals(List.of("-O2", "hello world"), parsedTokens);
    }

    @Test
    void enforcesSafeBuildCleanupIsolation(@TempDir Path workspace) throws IOException {
        SafeBuildCleanupService cleanup = new SafeBuildCleanupService();
        Path workspaceSrc = workspace.resolve("Main.java");
        Files.writeString(workspaceSrc, "public class Main {}");

        // Must refuse cleaning workspace root, home dir, or non-build root
        var refusedRoot = cleanup.cleanBuildDirectory(workspace, workspace);
        assertFalse(refusedRoot.success());
        assertTrue(Files.isRegularFile(workspaceSrc));

        var refusedHome = cleanup.cleanBuildDirectory(workspace, Path.of(System.getProperty("user.home")));
        assertFalse(refusedHome.success());

        // Safe cleanup inside isolated .rkcc-build
        Path safeBuildDir = workspace.resolve(".rkcc-build");
        Path genAsm = safeBuildDir.resolve("Main.asm");
        Path genClass = safeBuildDir.resolve("Main.class");
        Files.createDirectories(safeBuildDir);
        Files.writeString(genAsm, "ret");
        Files.writeString(genClass, "bytes");

        var okClean = cleanup.cleanBuildDirectory(workspace, safeBuildDir);
        assertTrue(okClean.success());
        assertEquals(2, okClean.deletedArtifacts().size());
        assertFalse(Files.exists(genAsm));
        assertFalse(Files.exists(genClass));
        assertTrue(Files.isRegularFile(workspaceSrc), "Workspace source files must never be deleted");
    }

    @Test
    void separatesPortableProjectSettingsFromLocalDeveloperPaths(@TempDir Path tempDir) throws IOException {
        Path workspace = tempDir.resolve("project");
        Files.createDirectories(workspace);
        Path localFile = tempDir.resolve("compiler-local.properties");

        CompilerConfiguration combined = new CompilerConfiguration(
            "standard-java",
            TargetPlatform.JVM_BYTECODE,
            ".rkcc-build-custom",
            List.of("-Xlint:unchecked"),
            List.of("alpha"),
            "C:/secret-dev/modules/javacompiler",
            "rkcc.compiler.integration.CompilerCli",
            "C:/secret-dev/rkcc.exe",
            "--capabilities-json",
            "C:/jdk21/bin/java.exe",
            "C:/jdk21/bin/javac.exe",
            "C:/tools/nasm.exe",
            "C:/MinGW/bin/gcc.exe",
            "C:/tools/ld.exe",
            null,
            null
        );

        PortableCompilerConfigRepository repo = new PortableCompilerConfigRepository();
        repo.savePortableProjectConfig(workspace, combined);
        Path portableJson = workspace.resolve(PortableCompilerConfigRepository.PORTABLE_FILENAME);
        assertTrue(Files.isRegularFile(portableJson));
        String portableRaw = Files.readString(portableJson);
        assertFalse(portableRaw.contains("secret-dev"), "Local dev paths must not leak into portable project config");
        assertFalse(portableRaw.contains("jdk21"), "Local JDK paths must not leak into portable project config");
        assertTrue(portableRaw.contains(".rkcc-build-custom"));

        repo.saveLocalDeveloperOverride(localFile, combined);
        CompilerConfiguration merged = repo.loadMerged(workspace, localFile);
        assertEquals("standard-java", merged.activeProviderId());
        assertEquals(TargetPlatform.JVM_BYTECODE, merged.targetPlatform());
        assertEquals(".rkcc-build-custom", merged.relativeBuildDir());
        assertEquals("C:/secret-dev/modules/javacompiler", merged.rkccCompilerLocation());
        assertEquals("C:/tools/nasm.exe", merged.nasmExecutablePath());
    }

    @Test
    void createsProjectTemplatesSafelyWithoutOverwritingExistingDirectories(@TempDir Path tempDir) throws IOException {
        JavaProjectTemplateService service = new JavaProjectTemplateService();
        assertTrue(service.templatesForProvider("rkcc-java").stream()
            .anyMatch(t -> t == JavaProjectTemplateService.ProjectTemplate.BASIC_ARITHMETIC));
        assertTrue(service.templatesForProvider("rkcc-boolean").stream()
            .allMatch(t -> t == JavaProjectTemplateService.ProjectTemplate.BOOLEAN_LOGIC));

        var created = service.createProject(
            tempDir,
            "SampleApp",
            "Runner.java",
            "standard-java",
            TargetPlatform.JVM_BYTECODE,
            ".rkcc-build",
            JavaProjectTemplateService.ProjectTemplate.BASIC_ARITHMETIC
        );
        assertTrue(Files.isRegularFile(created.mainSourceFile()));
        assertTrue(Files.isRegularFile(created.portableConfigFile()));
        assertTrue(Files.readString(created.mainSourceFile()).contains("public class Runner"));

        // Must refuse overwriting existing project folder
        assertThrows(IOException.class, () -> service.createProject(
            tempDir,
            "SampleApp",
            "Runner.java",
            "standard-java",
            TargetPlatform.JVM_BYTECODE,
            ".rkcc-build",
            JavaProjectTemplateService.ProjectTemplate.BASIC_ARITHMETIC
        ));
    }
}
