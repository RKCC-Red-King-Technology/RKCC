package rkcc.studio.compiler.capabilities;

import java.util.Locale;

/**
 * Compilation targets exposed strictly according to verified compiler provider and host support.
 */
public enum TargetPlatform {
    LINUX_X86_64("linux-x86_64", "Linux x86-64 (ELF64 / NASM)"),
    WINDOWS_X86_64("windows-x86_64", "Windows x86-64"),
    JVM_BYTECODE("jvm-bytecode", "JVM Bytecode (.class)");

    private final String id;
    private final String displayName;

    TargetPlatform(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public boolean isLinuxNative() {
        return this == LINUX_X86_64;
    }

    public boolean canRunDirectlyOnCurrentHost() {
        if (this == JVM_BYTECODE) {
            return true;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (this == WINDOWS_X86_64) {
            return os.contains("win");
        }
        if (this == LINUX_X86_64) {
            return os.contains("linux") || os.contains("nix") || os.contains("nux");
        }
        return false;
    }

    public static TargetPlatform parseOrDefault(String raw, TargetPlatform fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        for (TargetPlatform value : values()) {
            if (value.id.equals(norm) || value.name().toLowerCase(Locale.ROOT).equals(norm)) {
                return value;
            }
        }
        return fallback;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
