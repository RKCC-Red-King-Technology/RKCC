package rkcc.compiler.codegen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import rkcc.compiler.codegen.ToolchainAvailability.ToolchainMode;

/**
 * Tests for {@link NativeToolchainDetector}, {@link AssemblyExecutionRequest},
 * and {@link NativeExecutionService}.
 */
class NativeExecutionServiceTest {

    @Test
    void validatesProgramNameSourceAndTimeouts() {
        assertThrows(IllegalArgumentException.class,
                () -> new AssemblyExecutionRequest("../bad", "global _start\n"));
        assertThrows(IllegalArgumentException.class,
                () -> new AssemblyExecutionRequest("bad;rm", "global _start\n"));
        assertThrows(IllegalArgumentException.class,
                () -> new AssemblyExecutionRequest("prog", "   "));
        assertThrows(IllegalArgumentException.class,
                () -> new AssemblyExecutionRequest("prog", "global _start\n", Duration.ZERO, Duration.ofSeconds(1)));
    }

    @Test
    void convertsWindowsPathsForWslWithoutMutatingDirectLinuxPaths() {
        Path sample = Path.of("C:\\Users\\krish\\Documents\\prog.asm");
        assertEquals(
                "/mnt/c/Users/krish/Documents/prog.asm",
                NativeToolchainDetector.toExecutionPath(sample, ToolchainMode.WSL_LINUX));
        assertEquals(
                sample.toString(),
                NativeToolchainDetector.toExecutionPath(sample, ToolchainMode.DIRECT_LINUX));
    }

    @Test
    void handlesCrossPlatformWindowsWslPosixAndInvalidPathEdgeCases() {
        // Windows forward/backslash, uppercase/lowercase drives, spaces, and Unicode
        assertEquals(
                "/mnt/c/Users/Developer/program.asm",
                NativeToolchainDetector.toExecutionPath("C:/Users/Developer/program.asm", ToolchainMode.WSL_LINUX));
        assertEquals(
                "/mnt/c/Users/Developer/program.asm",
                NativeToolchainDetector.toExecutionPath("C:\\Users\\Developer\\program.asm", ToolchainMode.WSL_LINUX));
        assertEquals(
                "/mnt/d/Projects/compiler/program.asm",
                NativeToolchainDetector.toExecutionPath("D:/Projects/compiler/program.asm", ToolchainMode.WSL_LINUX));
        assertEquals(
                "/mnt/c/dev/app.asm",
                NativeToolchainDetector.toExecutionPath("c:\\dev\\app.asm", ToolchainMode.WSL_LINUX));
        assertEquals(
                "/mnt/d/src/app.asm",
                NativeToolchainDetector.toExecutionPath("d:/src/app.asm", ToolchainMode.WSL_LINUX));
        assertEquals(
                "/mnt/c/",
                NativeToolchainDetector.toWslPath("C:\\"));
        assertEquals(
                "/mnt/c/Users/Dev User/My Compiler/prog.asm",
                NativeToolchainDetector.toWslPath("C:\\Users\\Dev User\\My Compiler\\prog.asm"));
        assertEquals(
                "/mnt/d/Projects/αβγ/über_prog.asm",
                NativeToolchainDetector.toWslPath("D:\\Projects\\αβγ\\über_prog.asm"));

        // Linux absolute and already-translated /mnt/c paths stay intact across hosts
        assertEquals(
                "/home/runner/work/prog.asm",
                NativeToolchainDetector.toExecutionPath("/home/runner/work/prog.asm", ToolchainMode.DIRECT_LINUX));
        assertEquals(
                "/home/runner/work/prog.asm",
                NativeToolchainDetector.toExecutionPath("/home/runner/work/prog.asm", ToolchainMode.WSL_LINUX));
        assertEquals(
                "/tmp/b/prog.asm",
                NativeToolchainDetector.toExecutionPath("/tmp/a/../b/prog.asm", ToolchainMode.DIRECT_LINUX));
        assertEquals(
                "/mnt/c/Users/krish/prog.asm",
                NativeToolchainDetector.toWslPath("/mnt/c/Users/krish/prog.asm"));

        // Relative paths resolve purely lexically without prepending host CWD in String helper
        assertEquals(
                "examples/01_basic_arithmetic.asm",
                NativeToolchainDetector.toExecutionPath("examples\\01_basic_arithmetic.asm", ToolchainMode.WSL_LINUX));
        assertEquals(
                "b/prog.asm",
                NativeToolchainDetector.toWslPath("./a/../b/prog.asm"));
        assertEquals(
                "src/prog.asm",
                NativeToolchainDetector.toExecutionPath("src/prog.asm", ToolchainMode.DIRECT_LINUX));

        // Reject drive-relative paths, UNC paths, and null/blank/NUL inputs
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath("C:prog.asm"));
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath("D:dir\\prog.asm"));
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath("C:"));
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath("\\\\server\\share\\prog.asm"));
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath("//server/share/prog.asm"));
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath(""));
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath("   "));
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath(null));
        assertThrows(IllegalArgumentException.class, () -> NativeToolchainDetector.toWslPath("C:\\bad\0name.asm"));
    }

    @Test
    void throwsClearExceptionWhenToolchainUnavailable() {
        ToolchainAvailability unavailable = new ToolchainAvailability(
                false,
                "Windows 11",
                ToolchainMode.UNAVAILABLE,
                Optional.empty(),
                Optional.empty(),
                "WSL is not installed on Windows 11",
                List.of("WSL (Ubuntu)", "nasm", "binutils (ld)"),
                List.of("wsl --install -d Ubuntu", "sudo apt install -y nasm binutils gcc gdb"));

        NativeExecutionService service = new NativeExecutionService(
                unavailable,
                (cmd, dir, timeout) -> {
                    throw new AssertionError("Should not invoke external process when unavailable");
                });

        NativeExecutionException ex = assertThrows(
                NativeExecutionException.class,
                () -> service.execute(new AssemblyExecutionRequest("sample", "global _start\n")));
        assertTrue(ex.getMessage().contains("wsl --install -d Ubuntu"));
    }

    @Test
    void orchestratesAssembleLinkRunLifecycleWithTempCleanupAndWslWrapping() throws Exception {
        ToolchainAvailability wslToolchain = new ToolchainAvailability(
                true,
                "Windows 11",
                ToolchainMode.WSL_LINUX,
                Optional.of("NASM version 2.16"),
                Optional.of("GNU ld 2.42"),
                "WSL Linux toolchain",
                List.of(),
                List.of());

        List<List<String>> recordedCommands = new ArrayList<>();
        AtomicReference<Path> capturedWorkDir = new AtomicReference<>();

        NativeExecutionService service = new NativeExecutionService(
                wslToolchain,
                (cmd, dir, timeout) -> {
                    recordedCommands.add(cmd);
                    capturedWorkDir.set(dir);
                    if (cmd.contains("nasm")) {
                        String asmContent = Files.readString(dir.resolve("demo.asm"));
                        assertFalse(asmContent.contains("\r\n"), "CRLF should be normalized to LF for Linux NASM");
                        Files.writeString(dir.resolve("demo.o"), "ELF64_OBJ");
                        return new ProcessExecutionResult(0, "", "", Duration.ofMillis(12), false, cmd);
                    }
                    if (cmd.contains("ld")) {
                        assertTrue(Files.exists(dir.resolve("demo.o")));
                        Files.writeString(dir.resolve("demo"), "ELF64_EXE");
                        return new ProcessExecutionResult(0, "", "", Duration.ofMillis(8), false, cmd);
                    }
                    return new ProcessExecutionResult(0, "c=30\n", "", Duration.ofMillis(4), false, cmd);
                });

        AssemblyExecutionResult result = service.execute(
                new AssemblyExecutionRequest("demo", "global _start\r\n_start:\r\n"));

        assertTrue(result.succeededZeroExit());
        assertEquals(0, result.exitCode());
        assertEquals("c=30\n", result.stdout());
        assertEquals(3, recordedCommands.size());
        assertEquals("wsl", recordedCommands.get(0).get(0));
        assertTrue(recordedCommands.get(0).contains("-f"));
        assertTrue(recordedCommands.get(0).contains("elf64"));
        assertTrue(recordedCommands.get(1).contains("ld"));
        assertFalse(Files.exists(capturedWorkDir.get()), "Temporary working directory should be cleaned up");
    }

    @Test
    void shortCircuitsAfterAssemblyFailure() {
        ToolchainAvailability linuxToolchain = new ToolchainAvailability(
                true,
                "Linux",
                ToolchainMode.DIRECT_LINUX,
                Optional.of("NASM 2.16"),
                Optional.of("GNU ld 2.42"),
                "Direct Linux",
                List.of(),
                List.of());

        List<List<String>> commands = new ArrayList<>();
        NativeExecutionService service = new NativeExecutionService(
                linuxToolchain,
                (cmd, dir, timeout) -> {
                    commands.add(cmd);
                    return new ProcessExecutionResult(1, "", "demo.asm:1: error: bad instruction", Duration.ofMillis(5), false, cmd);
                });

        AssemblyExecutionResult result = service.execute(new AssemblyExecutionRequest("demo", "bad_asm\n"));
        assertFalse(result.assembled());
        assertFalse(result.linked());
        assertFalse(result.executed());
        assertEquals(1, commands.size());
    }

    @Test
    void selectsGccLibmLinkerForFloatingPointProgramsAndLdForIntegerOnlyPrograms() throws Exception {
        ToolchainAvailability linuxToolchain = new ToolchainAvailability(
                true,
                "Linux",
                ToolchainMode.DIRECT_LINUX,
                Optional.of("NASM 2.16"),
                Optional.of("GNU ld 2.42"),
                "Direct Linux",
                List.of(),
                List.of(),
                Optional.of("gcc 13.2"));

        List<List<String>> recordedCommands = new ArrayList<>();
        NativeExecutionService service = new NativeExecutionService(
                linuxToolchain,
                (cmd, dir, timeout) -> {
                    recordedCommands.add(cmd);
                    if (cmd.contains("nasm")) {
                        Files.writeString(dir.resolve("fp.o"), "ELF64_OBJ");
                    } else if (cmd.contains("gcc")) {
                        Files.writeString(dir.resolve("fp"), "ELF64_EXE");
                    }
                    return new ProcessExecutionResult(0, "d=3.5\n", "", Duration.ofMillis(4), false, cmd);
                });

        AssemblyExecutionResult result = service.execute(new AssemblyExecutionRequest(
                "fp",
                "default rel\nglobal main\nextern printf\nextern fmod\nsection .text\nmain:\nret\n"));

        assertTrue(result.succeededZeroExit());
        assertEquals(3, recordedCommands.size());
        assertEquals("gcc", recordedCommands.get(1).get(0));
        assertTrue(recordedCommands.get(1).contains("-no-pie"));
        assertTrue(recordedCommands.get(1).contains("-lm"));
    }

    @Test
    void detectorReportsHonestAvailabilityOnCurrentHost() {
        ToolchainAvailability detected = new NativeToolchainDetector().detect();
        assertFalse(detected.operatingSystem().isBlank());
        assertFalse(detected.summary().isBlank());
        if (!detected.available()) {
            assertFalse(detected.missingTools().isEmpty());
            assertFalse(detected.installInstructions().isEmpty());
        }
    }
}
