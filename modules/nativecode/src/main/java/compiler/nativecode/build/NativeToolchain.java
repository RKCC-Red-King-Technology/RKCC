package compiler.nativecode.build;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Finds the tools needed to build Linux x86-64 programs. */
public final class NativeToolchain {
    private static final NativeProcessRunner RUNNER = new NativeProcessRunner();

    private final NativeMode mode;
    private final String operatingSystem;
    private final String nasmVersion;
    private final String linkerVersion;
    private final String gccVersion;
    private final List<String> missingTools;

    private NativeToolchain(NativeMode mode, String operatingSystem, String nasmVersion,
                            String linkerVersion, String gccVersion, List<String> missingTools) {
        this.mode = mode;
        this.operatingSystem = operatingSystem;
        this.nasmVersion = nasmVersion;
        this.linkerVersion = linkerVersion;
        this.gccVersion = gccVersion;
        this.missingTools = new ArrayList<String>(missingTools);
    }

    public static NativeToolchain detect() {
        String os = System.getProperty("os.name", "unknown");
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);

        if (os.toLowerCase(Locale.ROOT).contains("linux")
                && (arch.contains("amd64") || arch.contains("x86_64"))) {
            return inspect(NativeMode.LINUX, os, new ArrayList<String>());
        }
        if (os.toLowerCase(Locale.ROOT).contains("windows")) {
            if (runCommand("wsl", "--status") == null) {
                return unavailable(os, "WSL 2 with a Linux distribution");
            }
            String wslArch = runCommand("wsl", "-e", "uname", "-m");
            if (wslArch == null || !(wslArch.trim().equals("x86_64") || wslArch.trim().equals("amd64"))) {
                return unavailable(os, "WSL x86-64 kernel");
            }
            return inspect(NativeMode.WSL, os, new ArrayList<String>(List.of("wsl", "-e")));
        }
        return unavailable(os, "Linux x86-64 or Windows with WSL 2");
    }

    private static NativeToolchain inspect(NativeMode mode, String os, List<String> prefix) {
        String nasm = runCommand(prefix, "nasm", "-v");
        String linker = runCommand(prefix, "ld", "--version");
        String gcc = runCommand(prefix, "gcc", "--version");
        List<String> missing = new ArrayList<String>();
        if (nasm == null) missing.add("nasm");
        if (linker == null) missing.add("binutils (ld)");
        return new NativeToolchain(mode, os, nasm, linker, gcc, missing);
    }

    private static NativeToolchain unavailable(String os, String reason) {
        return new NativeToolchain(NativeMode.UNAVAILABLE, os, null, null, null, List.of(reason));
    }

    public boolean isAvailable() {
        return mode != NativeMode.UNAVAILABLE && missingTools.isEmpty();
    }

    public String getGccVersion() {
        return gccVersion;
    }

    String gccHelp() {
        return "GCC is missing. " + installationHelp(operatingSystem);
    }

    String getSummary() {
        if (!isAvailable()) return "Toolchain unavailable on " + operatingSystem
                + ". Missing or unsupported: " + String.join(", ", missingTools) + ". "
                + installationHelp(operatingSystem);
        return (mode == NativeMode.WSL ? "WSL on " + operatingSystem : operatingSystem) + " x86-64: "
                + firstLine(nasmVersion) + ", " + firstLine(linkerVersion)
                + (gccVersion == null ? ", " + gccHelp() : ", " + firstLine(gccVersion));
    }

    public static String installationHelp(String os) {
        String linux = "On Debian/Ubuntu Linux, run: sudo apt install nasm binutils gcc.";
        if (os.toLowerCase(Locale.ROOT).contains("windows")) {
            return "Install WSL 2 with a Linux distribution using 'wsl --install -d Ubuntu' "
                    + "in an administrator terminal if needed. Inside Ubuntu/WSL, run: "
                    + "sudo apt update && sudo apt install nasm binutils gcc.";
        }
        return linux + " Other platforms require Linux x86-64 or Windows with WSL 2.";
    }

    List<String> makeCommand(String... args) {
        if (mode == NativeMode.UNAVAILABLE) {
            throw new IllegalStateException(getSummary());
        }
        List<String> command = new ArrayList<String>();
        if (mode == NativeMode.WSL) {
            command.add("wsl");
            command.add("-e");
        }
        command.addAll(List.of(args));
        return command;
    }

    String toExecutionPath(String path) {
        if (path == null || path.isBlank() || path.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Path must not be blank or contain NUL");
        }
        if (mode != NativeMode.WSL) {
            return path;
        }
        if (path.matches("^[A-Za-z]:[\\\\/].*")) {
            char drive = Character.toLowerCase(path.charAt(0));
            return "/mnt/" + drive + path.substring(2).replace('\\', '/');
        }
        if (path.startsWith("\\\\") || path.startsWith("//")) {
            throw new IllegalArgumentException("Network paths are not supported with WSL: " + path);
        }
        if (path.matches("^[A-Za-z]:.*")) {
            throw new IllegalArgumentException("Drive-relative paths are not supported with WSL: " + path);
        }
        return path.replace('\\', '/');
    }

    private static String runCommand(String... command) {
        return runCommand(new ArrayList<String>(), command);
    }

    private static String runCommand(List<String> prefix, String... args) {
        List<String> command = new ArrayList<String>(prefix);
        command.addAll(List.of(args));
        try {
            NativeProcessResult result = RUNNER.run(command, Duration.ofSeconds(5));
            if (result.isTimedOut() || result.getExitCode() != 0) return null;
            String output = (result.getOutput() + result.getError()).trim();
            return output.isEmpty() ? "installed" : output;
        } catch (IOException ex) {
            return null;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private static String firstLine(String value) {
        int end = value.indexOf('\n');
        return (end < 0 ? value : value.substring(0, end)).trim();
    }
}
