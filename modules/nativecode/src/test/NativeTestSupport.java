package compiler.nativecode;

import compiler.nativecode.build.NativeToolchain;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

class NativeTestSupport {
    public boolean isAvailable() {
        NativeToolchain tools = NativeToolchain.detect();
        return tools.isAvailable() && tools.getGccVersion() != null;
    }

    public NativeBuildResult run(String assembly) throws IOException, InterruptedException {
        Path folder = Files.createTempDirectory("rkcc-native-test-");
        try {
            Path source = folder.resolve("program.asm");
            Path executable = folder.resolve("program");
            Files.writeString(source, assembly);
            return new NativeCompiler().build(source, executable, true);
        } finally {
            Files.deleteIfExists(folder.resolve("program"));
            Files.deleteIfExists(folder.resolve("program.asm"));
            Files.deleteIfExists(folder);
        }
    }
}
