package rkcc.studio.compiler;

import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TabPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.compiler.acceleration.AccelerationReport;
import rkcc.studio.compiler.artifacts.ArtifactType;
import rkcc.studio.compiler.artifacts.CompilerArtifact;
import rkcc.studio.compiler.artifacts.ExportedAstNode;
import rkcc.studio.compiler.artifacts.ExportedToken;
import rkcc.studio.compiler.benchmark.BenchmarkRequest;
import rkcc.studio.compiler.benchmark.BenchmarkResult;
import rkcc.studio.compiler.benchmark.BenchmarkStatistics;
import rkcc.studio.compiler.benchmark.CompilationMetrics;
import rkcc.studio.compiler.benchmark.PerformanceHistoryService;
import rkcc.studio.compiler.capabilities.CompilationStage;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.capabilities.CompilerCapabilityContractParser;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.configuration.PortableCompilerConfigRepository;
import rkcc.studio.compiler.configuration.SafeBuildCleanupService;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.diagnostics.DiagnosticSeverity;
import rkcc.studio.compiler.execution.CompilationResult;
import rkcc.studio.compiler.execution.CompilerProcessManager;
import rkcc.studio.compiler.execution.CompilerService;
import rkcc.studio.compiler.optimization.AssemblyComparison;
import rkcc.studio.compiler.optimization.OptimizationReport;
import rkcc.studio.compiler.provider.CompilerProviderRegistry;
import rkcc.studio.compiler.toolchain.ToolchainDetector;
import rkcc.studio.services.NotificationService;
import rkcc.studio.ui.compiler.CompilerExplorerPane;
import rkcc.studio.ui.compiler.CompilerToolbar;
import rkcc.studio.ui.compiler.DeveloperDockCompilerTabs;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CompilerUiIntegrationTest {

    private static final AtomicBoolean TOOLKIT_STARTED = new AtomicBoolean(false);

    @BeforeAll
    static void startJavaFxToolkit() throws Exception {
        if (TOOLKIT_STARTED.compareAndSet(false, true)) {
            CompletableFuture<Void> ready = new CompletableFuture<>();
            try {
                Platform.startup(() -> ready.complete(null));
            } catch (IllegalStateException alreadyRunning) {
                ready.complete(null);
            }
            ready.get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void toolbarHonestsDisabledUnsupportedFeaturesAndExplorerUpdatesFromCompilation(@TempDir Path tempDir) throws Exception {
        CompilerService service = new CompilerService(
            CompilerProviderRegistry.createDefault(),
            new ToolchainDetector(),
            new PortableCompilerConfigRepository(),
            new SafeBuildCleanupService(),
            new CompilerProcessManager(),
            new PerformanceHistoryService(tempDir.resolve("ui-history.json")),
            tempDir.resolve("ui-local.properties")
        );
        try {
            service.onWorkspaceChanged(tempDir);
            service.updateConfiguration(
                CompilerConfiguration.defaults().withProviderAndTarget("standard-java", TargetPlatform.JVM_BYTECODE),
                false, false
            );

            CommandRegistry commands = new CommandRegistry();
            NotificationService notifications = new NotificationService();

            CompletableFuture<Void> done = new CompletableFuture<>();
            Platform.runLater(() -> {
                try {
                    CompilerToolbar toolbar = new CompilerToolbar(service, commands);
                    toolbar.setHasActiveSource(true);
                    toolbar.refreshStates();

                    // Standard Java backend reports acceleration=false, optimization=false -> buttons stay disabled
                    Button accelBtn = findButton(toolbar, "Accelerate");
                    Button optBtn = findButton(toolbar, "Optimize");
                    Button compileBtn = findButton(toolbar, "Compile");
                    assertNotNull(accelBtn);
                    assertNotNull(optBtn);
                    assertNotNull(compileBtn);
                    assertFalse(compileBtn.isDisabled());
                    assertTrue(accelBtn.isDisabled(), "Unsupported acceleration must remain disabled");
                    assertTrue(optBtn.isDisabled(), "Unsupported optimization must remain disabled");

                    AtomicReference<String> openedDiffTitle = new AtomicReference<>();
                    CompilerExplorerPane explorer = new CompilerExplorerPane(
                        service,
                        notifications,
                        p -> {},
                        (title, text) -> openedDiffTitle.set(title),
                        (p, l, c) -> {},
                        () -> {}
                    );

                    CompilerCapabilities fullCaps = CompilerCapabilityContractParser.parse("rkcc-java", """
                        {
                          "schemaVersion": 1,
                          "compilerName": "RKCC Test",
                          "capabilities": {
                            "sourceCompilation": true,
                            "tokenExport": true,
                            "astExport": true,
                            "assemblyGeneration": true,
                            "structuredDiagnostics": true
                          }
                        }
                        """);

                    ExportedAstNode rootAst = new ExportedAstNode("Program", "Demo", "void", "", 1, 1, List.of());
                    CompilationResult result = new CompilationResult(
                        "b-1234", "rkcc-java", "RKCC Test", "1.0", TargetPlatform.LINUX_X86_64,
                        tempDir.resolve("Demo.java"), tempDir.resolve(".rkcc-build"),
                        true, false, 0, CompilationStage.UNKNOWN,
                        Instant.now(), Instant.now(), List.of("java"), "", "",
                        List.of(new CompilerDiagnostic(
                            DiagnosticSeverity.WARNING, "W01", tempDir.resolve("Demo.java"), 2, 4,
                            CompilationStage.SEMANTIC, "Unused local", "Unused local"
                        )),
                        List.of(new CompilerArtifact(
                            tempDir.resolve(".rkcc-build/Demo.asm"), ArtifactType.ASSEMBLY, 42, Instant.now(), "b-1234", true, false, "asm"
                        )),
                        "section .text\n    ret\n", null,
                        List.of(new ExportedToken(0, "KEYWORD", "int", 1, 1, 0)),
                        rootAst, List.of(),
                        new CompilationMetrics(11.2, 8.4, Map.of(CompilationStage.LEXICAL, 1.4), 42),
                        AccelerationReport.unavailable("pending"),
                        OptimizationReport.unavailable("pending"),
                        "OK"
                    );

                    explorer.updateFromCompilation(result, fullCaps);
                    TabPane explorerTabs = (TabPane) explorer.lookup(".compiler-explorer-tabs");
                    assertNotNull(explorerTabs);
                    assertEquals(5, explorerTabs.getTabs().size());

                    explorer.showAssemblyDiff(AssemblyComparison.compare("mov eax, 1\n", "xor eax, eax\n"));
                    assertEquals("Assembly Comparison", openedDiffTitle.get());

                    DeveloperDockCompilerTabs dockTabs = new DeveloperDockCompilerTabs(
                        service, notifications, () -> tempDir, (p, l, c) -> {}
                    );
                    dockTabs.onCompilationCompleted(result);
                    dockTabs.onBenchmarkCompleted(new BenchmarkResult(
                        "bench-1", Instant.now(), "rkcc-java", "RKCC Test", "1.0", "Windows", "amd64",
                        TargetPlatform.LINUX_X86_64, "Demo.java", BenchmarkRequest.BenchmarkMode.COMPILE_BENCHMARK,
                        "Studio Bench", 1, 3, false, false, OptimizationLevel.NONE, true, false, "OK",
                        List.of(10.0, 12.0, 11.0),
                        BenchmarkStatistics.compute(List.of(10.0, 12.0, 11.0)),
                        List.of(), null, Double.NaN, Double.NaN, null
                    ));

                    done.complete(null);
                } catch (Throwable t) {
                    done.completeExceptionally(t);
                }
            });
            done.get(15, TimeUnit.SECONDS);
        } finally {
            service.shutdown();
        }
    }

    private static Button findButton(javafx.scene.Parent parent, String exactText) {
        for (Node n : parent.getChildrenUnmodifiable()) {
            if (n instanceof Button b && exactText.equals(b.getText())) {
                return b;
            }
            if (n instanceof javafx.scene.Parent child) {
                Button nested = findButton(child, exactText);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }
}
