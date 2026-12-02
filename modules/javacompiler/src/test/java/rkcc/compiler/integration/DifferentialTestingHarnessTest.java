package rkcc.compiler.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.codegen.AssemblyExecutionRequest;
import rkcc.compiler.codegen.AssemblyExecutionResult;
import rkcc.compiler.codegen.NativeExecutionService;
import rkcc.compiler.codegen.NativeTestPreconditions;
import rkcc.compiler.codegen.NativeToolchainDetector;
import rkcc.compiler.codegen.ToolchainAvailability;
import rkcc.compiler.codegen.X86AssemblyGenerator;
import rkcc.compiler.semantic.Symbol;

/**
 * Differential verification harness comparing our {@link CompilerPipeline} and
 * generated x86-64 binaries against real {@code javac} compilation and JVM execution.
 */
class DifferentialTestingHarnessTest {

    private static final CompilerPipeline PIPELINE = new CompilerPipeline();
    private static final ToolchainAvailability TOOLCHAIN = new NativeToolchainDetector().detect();
    private static final X86AssemblyGenerator GENERATOR = new X86AssemblyGenerator();

    enum OutputKind {
        INTEGER,
        CHAR,
        FLOAT,
        DOUBLE
    }

    record DifferentialCase(String name, String source, List<OutputVar> outputs, boolean expectRuntimeDivZero) {}

    record OutputVar(String name, OutputKind kind) {
        OutputVar(String name, boolean isChar) {
            this(name, isChar ? OutputKind.CHAR : OutputKind.INTEGER);
        }
    }

    private static List<DifferentialCase> standardCases() {
        return List.of(
                new DifferentialCase(
                        "basic_arithmetic",
                        "int a = 10;\nint b = 20;\nint c = (a + b) * 3 - 5;\n",
                        List.of(v("a"), v("b"), v("c")),
                        false),
                new DifferentialCase(
                        "integral_widths_and_char",
                        """
                        byte bMin = -128;
                        byte bMax = 127;
                        short sMin = -32768;
                        short sMax = 32767;
                        char ch = 'A';
                        int sum = bMax + sMax + ch;
                        long l = 5000000000L + sum;
                        """,
                        List.of(v("bMin"), v("bMax"), v("sMin"), v("sMax"), c("ch"), v("sum"), v("l")),
                        false),
                new DifferentialCase(
                        "division_remainder_and_overflow",
                        """
                        int p = -17;
                        int q = 5;
                        int min = -2147483648;
                        int negOne = -1;
                        int maxOver = 2147483647 + 1;
                        int minDiv = min / negOne;
                        int minRem = min % negOne;
                        int negDiv = p / q;
                        int negRem = p % q;
                        long lMin = -9223372036854775808L;
                        long lNegOne = -1L;
                        long lDiv = lMin / lNegOne;
                        long lRem = lMin % lNegOne;
                        """,
                        List.of(v("p"), v("q"), v("min"), v("negOne"), v("maxOver"),
                                v("minDiv"), v("minRem"), v("negDiv"), v("negRem"),
                                v("lMin"), v("lNegOne"), v("lDiv"), v("lRem")),
                        false),
                new DifferentialCase(
                        "bitwise_and_shifts",
                        """
                        int x = -12;
                        int y = 20;
                        int masked = (~x & (y | 3)) ^ 7;
                        int lsh = x << 33;
                        int arsh = x >> 2;
                        int ursh = x >>> 1;
                        long lx = -1L;
                        long lursh = lx >>> 1;
                        long lsh65 = 1L << 65;
                        """,
                        List.of(v("x"), v("y"), v("masked"), v("lsh"), v("arsh"), v("ursh"),
                                v("lx"), v("lursh"), v("lsh65")),
                        false),
                new DifferentialCase(
                        "runtime_div_zero",
                        "int x = 10;\nint z = 0;\nint bad = x / z;\n",
                        List.of(v("x"), v("z"), v("bad")),
                        true));
    }

    private static List<DifferentialCase> floatingStandardCases() {
        return List.of(
                new DifferentialCase(
                        "float_basic_and_hex",
                        """
                        float f1 = 1.5f;
                        float f2 = -2.25f;
                        float fAdd = f1 + f2;
                        float fSub = f1 - f2;
                        float fMul = f1 * f2;
                        float fDiv = f1 / f2;
                        float fRem = -5.5f % 2.0f;
                        float fHex = 0x1.8p2f;
                        float fNegZero = -0.0f;
                        """,
                        List.of(f("f1"), f("f2"), f("fAdd"), f("fSub"), f("fMul"),
                                f("fDiv"), f("fRem"), f("fHex"), f("fNegZero")),
                        false),
                new DifferentialCase(
                        "double_mixed_promotions_and_casts",
                        """
                        byte b = 5;
                        short s = 12;
                        char ch = 'A';
                        int i = 100;
                        long l = 9007199254740993L;
                        float f = 0.75f;
                        double d = 0xA_B.C_Dp+2;
                        float fl = l + f;
                        double df = d + f + i + s + b + ch;
                        float fFromD = (float) d;
                        int iFromD = (int) 300.875;
                        long lFromD = (long) (-12345.678);
                        byte bFromD = (byte) 300.9;
                        short sFromF = (short) -40000.5f;
                        char cFromD = (char) -1.5;
                        """,
                        List.of(v("b"), v("s"), c("ch"), v("i"), v("l"), f("f"), d("d"),
                                f("fl"), d("df"), f("fFromD"), v("iFromD"), v("lFromD"),
                                v("bFromD"), v("sFromF"), c("cFromD")),
                        false),
                new DifferentialCase(
                        "ieee754_special_values_and_saturation",
                        """
                        double zero = 0.0;
                        double posInf = 1.0 / zero;
                        double negInf = -1.0 / zero;
                        double nanVal = zero / zero;
                        double negZero = -0.0;
                        double negZeroRem = negZero % 1.0;
                        double infRem = 5.5 % posInf;
                        double zeroRem = 5.5 % zero;
                        float fPosInf = 1.0f / 0.0f;
                        float fNegInf = -1.0f / 0.0f;
                        float fNan = 0.0f / 0.0f;
                        int nanInt = (int) nanVal;
                        int infInt = (int) posInf;
                        int negInfInt = (int) negInf;
                        long nanLong = (long) fNan;
                        long infLong = (long) fPosInf;
                        long negInfLong = (long) fNegInf;
                        """,
                        List.of(d("zero"), d("posInf"), d("negInf"), d("nanVal"), d("negZero"),
                                d("negZeroRem"), d("infRem"), d("zeroRem"),
                                f("fPosInf"), f("fNegInf"), f("fNan"),
                                v("nanInt"), v("infInt"), v("negInfInt"),
                                v("nanLong"), v("infLong"), v("negInfLong")),
                        false),
                new DifferentialCase(
                        "deep_floating_spilling_and_fmod",
                        """
                        double x = 7.5;
                        double y = 2.25;
                        double deep = (((x + y) % 3.0) + ((x * y) % 4.0))
                                + (((x - y) % 1.5) + ((x / y) % 2.0))
                                + ((x % 2.5) + ((y % 1.25) * (x + 1.0)));
                        """,
                        List.of(d("x"), d("y"), d("deep")),
                        false));
    }

    @Test
    void verifiesCompilationConstantFoldingAndJvmParityOnAllCases(@TempDir Path tempDir) throws Exception {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull(javac, "JDK javac tool is required for differential testing");

        for (DifferentialCase tc : standardCases()) {
            CompilationResult compiled = PIPELINE.compile(tc.name + ".java", tc.source);
            assertTrue(compiled.success(), () -> tc.name + " failed: " + compiled.formatDiagnostics(tc.source));
            assertTrue(compiled.assembly().isPresent(), () -> tc.name + " missing assembly");

            JvmOutcome jvm = runReferenceInJvm(javac, tempDir, tc, false);
            if (tc.expectRuntimeDivZero) {
                assertTrue(jvm.exitCode != 0, () -> tc.name + " should fail in JVM with / by zero");
                assertTrue(jvm.stderr.contains("ArithmeticException"));
            } else {
                assertEquals(0, jvm.exitCode, () -> tc.name + " JVM failed: " + jvm.stderr);
                verifyTypedAstConstantsMatchJvm(compiled, jvm.stdout);
            }
        }

        for (DifferentialCase tc : floatingStandardCases()) {
            CompilationResult compiled = PIPELINE.compile(tc.name + ".java", tc.source);
            assertTrue(compiled.success(), () -> tc.name + " failed: " + compiled.formatDiagnostics(tc.source));
            assertTrue(compiled.assembly().isPresent(), () -> tc.name + " missing assembly");

            JvmOutcome jvmRaw = runReferenceInJvm(javac, tempDir, tc, true);
            assertEquals(0, jvmRaw.exitCode, () -> tc.name + " JVM failed: " + jvmRaw.stderr);
            verifyTypedAstFloatingConstantsMatchJvmRawBits(compiled, tc.outputs, jvmRaw.stdout);
        }

        // Negative rejection parity: programs invalid in Java must also fail in CompilerPipeline
        List<String> invalidPrograms = List.of(
                "byte b = 128;",
                "char c = -1;",
                "int a = missing + 1;",
                "int a = 1; int a = 2;",
                "int x; int y = x + 1;",
                "int bad = 2147483648;",
                "float f = 1.5;",
                "int truncated = 1.5f;",
                "float badBit = 1.0f & 2.0f;",
                "double badShift = 1.0 << 2;",
                "float over = 1.0e50f;",
                "double under = 1.0e-400;");
        for (String badSource : invalidPrograms) {
            CompilationResult rejected = PIPELINE.compile("bad.java", badSource);
            assertFalse(rejected.success(), () -> "Expected rejection for: " + badSource);
            assertTrue(rejected.assembly().isEmpty());
            assertTrue(compileInJavac(javac, tempDir, "BadRef", badSource) != 0,
                    () -> "Expected javac rejection too: " + badSource);
        }
    }

    @Test
    void verifiesNativeExecutableOutputMatchesJvmLineForLineWhenToolchainPresent(@TempDir Path tempDir)
            throws Exception {
        NativeTestPreconditions.requireOrAssume(TOOLCHAIN);
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull(javac, "JDK javac tool is required");
        NativeExecutionService nativeExec = new NativeExecutionService();

        for (DifferentialCase tc : standardCases()) {
            CompilationResult compiled = PIPELINE.compile(tc.name + ".java", tc.source);
            assertTrue(compiled.success(), () -> tc.name + " compile error: " + compiled.formatDiagnostics(tc.source));
            JvmOutcome jvm = runReferenceInJvm(javac, tempDir, tc, false);
            AssemblyExecutionResult nativeRes = nativeExec.execute(
                    new AssemblyExecutionRequest(tc.name, compiled.assembly().orElseThrow()));

            assertTrue(nativeRes.assembled(), () -> tc.name + " NASM failed: " + nativeRes.assembleResult());
            assertTrue(nativeRes.linked(), () -> tc.name + " ld failed: " + nativeRes.linkResult());
            assertTrue(nativeRes.executed(), () -> tc.name + " execution failed");

            if (tc.expectRuntimeDivZero) {
                assertTrue(nativeRes.exitCode() != 0);
                assertTrue(nativeRes.stderr().contains("/ by zero"));
            } else {
                assertEquals(0, nativeRes.exitCode(), () -> tc.name + " stderr: " + nativeRes.stderr());
                assertEquals(jvm.stdout, nativeRes.stdout(), () -> "Differential mismatch on " + tc.name);
            }
        }
    }

    @Test
    void verifiesFloatingPointNativeBitExactOutputMatchesJvmWhenLibcMathAvailable(@TempDir Path tempDir)
            throws Exception {
        NativeTestPreconditions.requireLibcMathOrAssume(TOOLCHAIN);
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        assertNotNull(javac, "JDK javac tool is required");
        NativeExecutionService nativeExec = new NativeExecutionService();

        for (DifferentialCase tc : floatingStandardCases()) {
            CompilationResult compiled = PIPELINE.compile(tc.name + ".java", tc.source);
            assertTrue(compiled.success(), () -> tc.name + " compile error: " + compiled.formatDiagnostics(tc.source));
            String rawBitsAsm = GENERATOR.generateRawBits(
                    compiled.semanticNode().orElseThrow(),
                    compiled.semanticResult().orElseThrow());

            JvmOutcome jvm = runReferenceInJvm(javac, tempDir, tc, true);
            assertEquals(0, jvm.exitCode, () -> tc.name + " JVM stderr: " + jvm.stderr);

            AssemblyExecutionResult nativeRes = nativeExec.execute(
                    new AssemblyExecutionRequest(tc.name + "_bits", rawBitsAsm));
            assertTrue(nativeRes.assembled(), () -> tc.name + " NASM failed: " + nativeRes.assembleResult());
            assertTrue(nativeRes.linked(), () -> tc.name + " gcc -lm link failed: " + nativeRes.linkResult());
            assertTrue(nativeRes.executed(), () -> tc.name + " execution failed");
            assertEquals(0, nativeRes.exitCode(), () -> tc.name + " stderr: " + nativeRes.stderr());

            assertEquals(
                    jvm.stdout,
                    canonicalizeNativeNanBits(nativeRes.stdout(), tc.outputs),
                    () -> "IEEE 754 bit-level mismatch on " + tc.name);
        }
    }

    static JvmOutcome runReferenceInJvm(JavaCompiler javac, Path workDir, DifferentialCase tc, boolean rawBits)
            throws Exception {
        String className = "Ref_" + (rawBits ? "Bits_" : "") + tc.name.replaceAll("[^A-Za-z0-9_]", "_");
        Path dir = Files.createDirectories(workDir.resolve(className));
        Path javaFile = dir.resolve(className + ".java");

        StringBuilder wrapped = new StringBuilder();
        wrapped.append("public class ").append(className).append(" {\n");
        wrapped.append("  public static void main(String[] args) {\n");
        for (String line : tc.source.split("\n")) {
            wrapped.append("    ").append(line).append("\n");
        }
        for (OutputVar outVar : tc.outputs) {
            if (rawBits && outVar.kind == OutputKind.FLOAT) {
                wrapped.append("    System.out.printf(\"%s=0x%08x%n\", \"")
                        .append(outVar.name)
                        .append("\", Float.floatToIntBits(")
                        .append(outVar.name)
                        .append("));\n");
            } else if (rawBits && outVar.kind == OutputKind.DOUBLE) {
                wrapped.append("    System.out.printf(\"%s=0x%016x%n\", \"")
                        .append(outVar.name)
                        .append("\", Double.doubleToLongBits(")
                        .append(outVar.name)
                        .append("));\n");
            } else {
                String expr = outVar.kind == OutputKind.CHAR ? "((int) " + outVar.name + ")" : outVar.name;
                wrapped.append("    System.out.println(\"")
                        .append(outVar.name)
                        .append("=\" + ")
                        .append(expr)
                        .append(");\n");
            }
        }
        wrapped.append("  }\n}\n");

        Files.writeString(javaFile, wrapped.toString(), StandardCharsets.UTF_8);
        int compileCode = javac.run(null, null, null, "-d", dir.toString(), javaFile.toString());
        assertEquals(0, compileCode, "Reference javac failed for " + tc.name);

        Process proc = new ProcessBuilder("java", "-cp", dir.toString(), className).start();
        String stdout = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        String stderr = new String(proc.getErrorStream().readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        int exit = proc.waitFor();
        return new JvmOutcome(exit, stdout, stderr);
    }

    static String canonicalizeNativeNanBits(String nativeStdout, List<OutputVar> outputs) {
        Map<String, OutputKind> kindMap = new LinkedHashMap<>();
        for (OutputVar outVar : outputs) {
            kindMap.put(outVar.name, outVar.kind);
        }
        StringBuilder normalized = new StringBuilder();
        for (String line : nativeStdout.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq > 0 && line.regionMatches(eq + 1, "0x", 0, 2)) {
                String varName = line.substring(0, eq);
                String hex = line.substring(eq + 3);
                OutputKind kind = kindMap.get(varName);
                if (kind == OutputKind.FLOAT) {
                    int bits = Integer.parseUnsignedInt(hex, 16);
                    if ((bits & 0x7fffffff) > 0x7f800000) {
                        normalized.append(varName).append("=0x7fc00000\n");
                        continue;
                    }
                } else if (kind == OutputKind.DOUBLE) {
                    long bits = Long.parseUnsignedLong(hex, 16);
                    if ((bits & 0x7fffffffffffffffL) > 0x7ff0000000000000L) {
                        normalized.append(varName).append("=0x7ff8000000000000\n");
                        continue;
                    }
                }
            }
            normalized.append(line).append('\n');
        }
        return normalized.toString();
    }

    private static int compileInJavac(JavaCompiler javac, Path workDir, String className, String source)
            throws Exception {
        Path file = workDir.resolve(className + ".java");
        String wrapped = "public class " + className + " { public static void main(String[] args) { "
                + source + " } }\n";
        Files.writeString(file, wrapped, StandardCharsets.UTF_8);
        return javac.run(null, null, new java.io.ByteArrayOutputStream(), file.toString());
    }

    private static void verifyTypedAstConstantsMatchJvm(CompilationResult compiled, String jvmStdout) {
        Map<String, String> jvmValues = parseOutputLines(jvmStdout);
        var semantic = compiled.semanticResult().orElseThrow();
        var typedAst = semantic.typedAst();
        List<String> mismatches = new ArrayList<>();
        for (var stmt : compiled.ast().orElseThrow().statements()) {
            if (stmt instanceof VariableDeclarationNode decl && decl.initializer().isPresent()) {
                var folded = typedAst.constantOf(decl.initializer().get());
                if (folded.isPresent() && jvmValues.containsKey(decl.name())) {
                    BigInteger val = folded.get();
                    if (!val.toString().equals(jvmValues.get(decl.name()))) {
                        mismatches.add(decl.name() + ": compiler=" + val + ", jvm=" + jvmValues.get(decl.name()));
                    }
                }
            }
        }
        assertTrue(mismatches.isEmpty(), "Folded constant mismatches: " + mismatches);
    }

    private static void verifyTypedAstFloatingConstantsMatchJvmRawBits(
            CompilationResult compiled,
            List<OutputVar> outputs,
            String jvmRawStdout) {
        Map<String, String> jvmValues = parseOutputLines(jvmRawStdout);
        Map<String, OutputKind> kindMap = new LinkedHashMap<>();
        for (OutputVar outVar : outputs) {
            kindMap.put(outVar.name, outVar.kind);
        }
        var semantic = compiled.semanticResult().orElseThrow();
        var typedAst = semantic.typedAst();
        List<String> mismatches = new ArrayList<>();
        for (var stmt : compiled.ast().orElseThrow().statements()) {
            if (stmt instanceof VariableDeclarationNode decl && decl.initializer().isPresent()) {
                var foldedFp = typedAst.floatingConstantOf(decl.initializer().get());
                if (foldedFp.isPresent() && jvmValues.containsKey(decl.name())) {
                    Symbol sym = semantic.visibleSymbols().get(decl.name());
                    OutputKind kind = kindMap.get(decl.name());
                    if (sym != null && kind == OutputKind.FLOAT) {
                        String expectedHex = String.format("0x%08x", Float.floatToIntBits(foldedFp.get().floatValue()));
                        if (!expectedHex.equals(jvmValues.get(decl.name()))) {
                            mismatches.add(decl.name() + ": compiler=" + expectedHex + ", jvm=" + jvmValues.get(decl.name()));
                        }
                    } else if (sym != null && kind == OutputKind.DOUBLE) {
                        String expectedHex = String.format("0x%016x", Double.doubleToLongBits(foldedFp.get()));
                        if (!expectedHex.equals(jvmValues.get(decl.name()))) {
                            mismatches.add(decl.name() + ": compiler=" + expectedHex + ", jvm=" + jvmValues.get(decl.name()));
                        }
                    }
                }
            }
        }
        assertTrue(mismatches.isEmpty(), "Folded floating constant mismatches: " + mismatches);
    }

    private static Map<String, String> parseOutputLines(String stdout) {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : stdout.split("\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) {
                values.put(line.substring(0, eq), line.substring(eq + 1));
            }
        }
        return values;
    }

    private static OutputVar v(String name) {
        return new OutputVar(name, OutputKind.INTEGER);
    }

    private static OutputVar c(String name) {
        return new OutputVar(name, OutputKind.CHAR);
    }

    private static OutputVar f(String name) {
        return new OutputVar(name, OutputKind.FLOAT);
    }

    private static OutputVar d(String name) {
        return new OutputVar(name, OutputKind.DOUBLE);
    }

    record JvmOutcome(int exitCode, String stdout, String stderr) {}
}
