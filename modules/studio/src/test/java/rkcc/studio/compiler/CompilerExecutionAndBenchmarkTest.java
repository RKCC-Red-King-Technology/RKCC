package rkcc.studio.compiler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.compiler.acceleration.AccelerationConfiguration;
import rkcc.studio.compiler.benchmark.BenchmarkRequest;
import rkcc.studio.compiler.benchmark.BenchmarkResult;
import rkcc.studio.compiler.benchmark.BenchmarkStatistics;
import rkcc.studio.compiler.benchmark.PerformanceHistoryService;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.configuration.PortableCompilerConfigRepository;
import rkcc.studio.compiler.configuration.SafeBuildCleanupService;
import rkcc.studio.compiler.execution.CompilationResult;
import rkcc.studio.compiler.execution.CompilerProcessManager;
import rkcc.studio.compiler.execution.CompilerService;
import rkcc.studio.compiler.execution.ExecutionResult;
import rkcc.studio.compiler.optimization.AssemblyComparison;
import rkcc.studio.compiler.optimization.OptimizationConfiguration;
import rkcc.studio.compiler.provider.CompilerProviderRegistry;
import rkcc.studio.compiler.toolchain.ToolchainDetector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CompilerExecutionAndBenchmarkTest {

    private static CompilerService newTestCompilerService(Path tempDir, String prefix) {
        return new CompilerService(
            CompilerProviderRegistry.createDefault(),
            new ToolchainDetector(),
            new PortableCompilerConfigRepository(),
            new SafeBuildCleanupService(),
            new CompilerProcessManager(),
            new PerformanceHistoryService(tempDir.resolve(prefix + "-history.json")),
            tempDir.resolve(prefix + "-local.properties")
        );
    }

    @Test
    void compilesAndExecutesRealJavaProgramAndInvalidatesStaleRunnableOnFailure(@TempDir Path tempDir) throws Exception {
        Path src = tempDir.resolve("Greeter.java");
        Files.writeString(src, """
            public class Greeter {
                public static void main(String[] args) {
                    System.out.println("Hello RKCC " + (20 + 22));
                }
            }
            """);

        CompilerService service = newTestCompilerService(tempDir, "java");
        try {
            service.onWorkspaceChanged(tempDir);
            CompilerConfiguration cfg = CompilerConfiguration.defaults()
                .withProviderAndTarget("standard-java", TargetPlatform.JVM_BYTECODE);
            service.updateConfiguration(cfg, false, false);

            CompilationResult compileRes = service.compileAsync(src, null, null).get(30, TimeUnit.SECONDS);
            assertTrue(compileRes.success(), compileRes.summaryMessage());
            assertTrue(compileRes.findRunnableArtifact().isPresent(), "Compiled class artifact must be runnable");
            assertTrue(compileRes.metrics().editorMeasuredTotalMs() >= 0.0);

            ExecutionResult runRes = service.runLastSuccessfulBuildAsync(List.of(), "").get(30, TimeUnit.SECONDS);
            assertTrue(runRes.success(), runRes.summaryMessage());
            assertEquals(0, runRes.exitCode());
            assertTrue(runRes.standardOutput().contains("Hello RKCC 42"));

            // Now break the source file and verify stale build artifact is not left runnable
            Files.writeString(src, """
                public class Greeter {
                    public static void main(String[] args) {
                        int broken = "not-an-int";
                    }
                }
                """);
            CompilationResult failedRes = service.compileAsync(src, null, null).get(30, TimeUnit.SECONDS);
            assertFalse(failedRes.success());
            assertFalse(failedRes.diagnostics().isEmpty(), "javac diagnostics must be structured");
            assertTrue(failedRes.diagnostics().stream().anyMatch(d -> d.line() == 3));
            assertTrue(service.latestCompilation().flatMap(CompilationResult::findRunnableArtifact).isEmpty(),
                "Failed rebuild must not advertise stale runnable artifact");
        } finally {
            service.shutdown();
        }
    }

    @Test
    void compilesRealRkccBooleanSourceToAssemblyAndCatchesInvalidLogic(@TempDir Path tempDir) throws Exception {
        Path boolSrc = tempDir.resolve("LogicSample.bool");
        Files.writeString(boolSrc, """
            boolean a = true;
            boolean b = false;
            boolean c = a && !b;
            """);

        CompilerService service = newTestCompilerService(tempDir, "bool");
        try {
            service.onWorkspaceChanged(tempDir);
            service.updateConfiguration(
                CompilerConfiguration.defaults().withProviderAndTarget("rkcc-boolean", TargetPlatform.LINUX_X86_64),
                false, false
            );
            if (!service.activeCapabilities().available()) {
                return;
            }

            CompilationResult ok = service.compileAsync(boolSrc, null, null).get(30, TimeUnit.SECONDS);
            assertTrue(ok.success(), ok.summaryMessage());
            assertNotNull(ok.assemblyText());
            assertTrue(ok.assemblyText().contains("section .text") || ok.assemblyText().contains("global _start"));

            Files.writeString(boolSrc, "boolean bad = unknownIdent;\n");
            CompilationResult fail = service.compileAsync(boolSrc, null, null).get(30, TimeUnit.SECONDS);
            assertFalse(fail.success());
            assertFalse(fail.diagnostics().isEmpty());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void probesConfiguredRkccContractCliParsesJsonStagesAndSupportsCancellation(@TempDir Path tempDir) throws Exception {
        Path cliSrcDir = tempDir.resolve("mock-src/rkcc/compiler/integration");
        Path cliOutDir = tempDir.resolve("mock-classes");
        Files.createDirectories(cliSrcDir);
        Files.createDirectories(cliOutDir);

        Path cliJava = cliSrcDir.resolve("CompilerCli.java");
        Files.writeString(cliJava, """
            package rkcc.compiler.integration;
            import java.nio.file.*;
            public class CompilerCli {
                public static void main(String[] args) throws Exception {
                    String outPath = null;
                    boolean capMode = false;
                    String inputPath = "";
                    for (int i = 0; i < args.length; i++) {
                        if ("--capabilities-json".equals(args[i])) capMode = true;
                        else if ("--output".equals(args[i]) && i + 1 < args.length) outPath = args[++i];
                        else if ("--input".equals(args[i]) && i + 1 < args.length) inputPath = args[++i];
                    }
                    if (capMode) {
                        System.out.println("{\\"schemaVersion\\":1,\\"compilerName\\":\\"Mock RKCC Java\\",\\"compilerVersion\\":\\"1.2.3\\",\\"supportedTargets\\":[\\"linux-x86_64\\"],\\"capabilities\\":{\\"sourceCompilation\\":true,\\"tokenExport\\":true,\\"astExport\\":true,\\"assemblyGeneration\\":true,\\"structuredDiagnostics\\":true,\\"stageProfiling\\":true,\\"acceleration\\":{\\"supported\\":true,\\"caching\\":true,\\"flags\\":{\\"cache\\":\\"--cache\\"}},\\"optimization\\":{\\"supported\\":true,\\"levels\\":[\\"NONE\\",\\"STANDARD\\"],\\"levelFlags\\":{\\"STANDARD\\":\\"-O2\\"}}}}");
                        return;
                    }
                    if (inputPath.contains("SlowSleep")) {
                        Thread.sleep(15000);
                    }
                    String asm = "section .text\\nglobal _start\\n_start:\\n    mov eax, 42\\n    ret\\n";
                    if (outPath != null) {
                        Files.writeString(Path.of(outPath), asm);
                    }
                    System.out.println("{\\"success\\":true,\\"sourceName\\":\\"Sample.java\\",\\"targetArchitecture\\":\\"linux-x86_64\\",\\"tokens\\":[{\\"type\\":\\"KEYWORD\\",\\"lexeme\\":\\"int\\",\\"line\\":1,\\"column\\":1}],\\"ast\\":{\\"nodeKind\\":\\"Program\\",\\"name\\":\\"Sample\\",\\"line\\":1,\\"column\\":1,\\"children\\":[]},\\"assembly\\":\\"section .text\\\\nglobal _start\\\\n_start:\\\\n    mov eax, 42\\\\n    ret\\\\n\\",\\"metrics\\":{\\"compilationTimeMs\\":9.5,\\"stageTimings\\":{\\"LEXICAL\\":1.5,\\"CODEGEN\\":8.0}},\\"acceleration\\":{\\"supported\\":true,\\"enabled\\":true,\\"cacheHit\\":true},\\"optimization\\":{\\"supported\\":true,\\"enabled\\":true,\\"level\\":\\"STANDARD\\",\\"appliedPasses\\":[\\"dce\\"],\\"rawReportText\\":\\"Eliminated dead instr\\"}}");
                }
            }
            """);

        CompilerProcessManager javacRunner = new CompilerProcessManager();
        var javacOut = javacRunner.runBlocking(
            List.of("javac", "-d", cliOutDir.toString(), cliJava.toString()),
            tempDir, "", 30
        );
        assertTrue(javacOut.completed() && javacOut.exitCode() == 0, javacOut.standardError());

        Path demoSource = tempDir.resolve("Sample.java");
        Files.writeString(demoSource, "int x = 42;");

        CompilerService service = newTestCompilerService(tempDir, "rkcc");
        try {
            service.onWorkspaceChanged(tempDir);
            CompilerConfiguration cfg = new CompilerConfiguration(
                "rkcc-java",
                TargetPlatform.LINUX_X86_64,
                ".rkcc-build",
                List.of(), List.of(),
                cliOutDir.toString(),
                "rkcc.compiler.integration.CompilerCli",
                "",
                "--capabilities-json",
                "", "", "", "", "",
                AccelerationConfiguration.disabled(),
                OptimizationConfiguration.disabled()
            );
            service.updateConfiguration(cfg, false, false);

            assertTrue(service.activeCapabilities().available());
            assertTrue(service.activeCapabilities().acceleration().supported());
            assertTrue(service.activeCapabilities().optimization().supported());

            CompilationResult res = service.compileAsync(
                demoSource,
                new AccelerationConfiguration(true, true, false, false, 0, null, true),
                new OptimizationConfiguration(true, OptimizationLevel.STANDARD, List.of("dce"), true)
            ).get(30, TimeUnit.SECONDS);

            assertTrue(res.success(), res.summaryMessage());
            assertEquals(1, res.tokens().size());
            assertNotNull(res.astRoot());
            assertTrue(res.assemblyText().contains("mov eax, 42"));
            assertTrue(res.accelerationReport().enabled());
            assertEquals(Boolean.TRUE, res.accelerationReport().cacheStatistics().cacheHit());
            assertTrue(res.optimizationReport().enabled());

            // Verify cancellation aborts long-running compiler process cleanly
            Path slowSource = tempDir.resolve("SlowSleep.java");
            Files.writeString(slowSource, "int y = 1;");
            var slowFuture = service.compileAsync(slowSource, null, null);
            Thread.sleep(350);
            service.cancelCurrentOperation();
            CompilationResult slowRes = slowFuture.get(15, TimeUnit.SECONDS);
            assertTrue(slowRes.cancelled() || !slowRes.success());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void computesBenchmarkStatisticsAndExportsCsvJsonCleanly(@TempDir Path tempDir) throws Exception {
        BenchmarkStatistics stats = BenchmarkStatistics.compute(List.of(10.0, 20.0, 30.0, 40.0));
        assertEquals(4, stats.validSampleCount());
        assertEquals(10.0, stats.minMs());
        assertEquals(40.0, stats.maxMs());
        assertEquals(25.0, stats.meanMs(), 0.001);
        assertEquals(25.0, stats.medianMs(), 0.001);
        assertTrue(stats.standardDeviationMs() > 12.0);

        // Regression case: slower "improved" run must yield negative percentage improvement
        assertEquals(2.0, BenchmarkStatistics.speedupRatio(20.0, 10.0), 0.001);
        assertEquals(-50.0, BenchmarkStatistics.percentageImprovement(10.0, 15.0), 0.001);
        assertTrue(Double.isNaN(BenchmarkStatistics.speedupRatio(10.0, 0.0)));

        // Assembly comparison
        AssemblyComparison cmp = AssemblyComparison.compare(
            "mov eax, 1\nadd eax, 2\nnop\n",
            "mov eax, 3\nret\n"
        );
        assertEquals(3, cmp.baselineInstructionCount());
        assertEquals(2, cmp.optimizedInstructionCount());
        assertFalse(cmp.diffSummaryLines().isEmpty());

        // Real CompilerService benchmark & CSV/JSON export
        Path src = tempDir.resolve("BenchApp.java");
        Files.writeString(src, """
            public class BenchApp {
                public static void main(String[] args) {
                    int s = 0;
                    for (int i = 0; i < 100; i++) s += i;
                    System.out.println(s);
                }
            }
            """);

        CompilerService service = newTestCompilerService(tempDir, "bench");
        try {
            service.onWorkspaceChanged(tempDir);
            service.updateConfiguration(
                CompilerConfiguration.defaults().withProviderAndTarget("standard-java", TargetPlatform.JVM_BYTECODE),
                false, false
            );

            BenchmarkRequest req = new BenchmarkRequest(
                src, tempDir, "standard-java", TargetPlatform.JVM_BYTECODE,
                BenchmarkRequest.BenchmarkMode.COMPILE_BENCHMARK, 1, 2,
                service.configuration(), AccelerationConfiguration.disabled(),
                OptimizationConfiguration.disabled(), List.of()
            );
            BenchmarkResult benchRes = service.runBenchmarkAsync(req).get(60, TimeUnit.SECONDS);
            assertTrue(benchRes.success(), benchRes.statusMessage());
            assertEquals(2, benchRes.primaryStats().validSampleCount());
            assertFalse(service.performanceHistory().benchmarkHistory().isEmpty());

            Path csvOut = tempDir.resolve("export/bench.csv");
            Path jsonOut = tempDir.resolve("export/bench.json");
            service.performanceHistory().exportCsv(csvOut, service.performanceHistory().benchmarkHistory());
            service.performanceHistory().exportJson(jsonOut, service.performanceHistory().benchmarkHistory());
            assertTrue(Files.readString(csvOut).contains("COMPILE_BENCHMARK"));
            assertTrue(Files.readString(jsonOut).contains("\"schemaVersion\" : 1"));
        } finally {
            service.shutdown();
        }
    }
}
