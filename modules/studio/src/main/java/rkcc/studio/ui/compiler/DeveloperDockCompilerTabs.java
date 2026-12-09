package rkcc.studio.ui.compiler;

import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.compiler.acceleration.CacheStatistics;
import rkcc.studio.compiler.benchmark.BenchmarkResult;
import rkcc.studio.compiler.benchmark.CompilationMetrics;
import rkcc.studio.compiler.capabilities.CompilationStage;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.execution.CompilationResult;
import rkcc.studio.compiler.execution.CompilerService;
import rkcc.studio.compiler.execution.ExecutionResult;
import rkcc.studio.services.NotificationService;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Provides real interactive compiler dock panels (Problems, Structured Compiler Output, Command
 * Console [non-PTY], Performance Dashboard with JavaFX BarChart, and Benchmarks History/Export).
 */
public final class DeveloperDockCompilerTabs {

    private final CompilerService compilerService;
    private final NotificationService notifications;
    private final Supplier<Path> workspaceRootSupplier;
    private final CompilerExplorerPane.TriConsumer<Path, Integer, Integer> onNavigateDiagnostic;

    // Problems
    private final ObservableList<CompilerDiagnostic> diagnosticsList = FXCollections.observableArrayList();
    private final TableView<CompilerDiagnostic> problemsTable = new TableView<>(diagnosticsList);
    private final Label problemsSummary = new Label("No compiler problems reported.");

    // Compiler Output Console
    private final TextField outputFilterField = new TextField();
    private final CheckBox errorsOnlyCheck = new CheckBox("Errors/Stderr Only");
    private final TextArea compilerOutputArea = new TextArea();
    private final StringBuilder rawOutputHistory = new StringBuilder();

    // Command Console (honest non-PTY command runner)
    private final TextField consoleCmdField = new TextField();
    private final TextArea commandConsoleArea = new TextArea();

    // Performance Dashboard
    private final Label perfSummaryLabel = new Label("Run a compilation or benchmark to inspect real timing measurements.");
    private final Label cacheStatsLabel = new Label("Cache Statistics: Unavailable (no backend acceleration statistics reported).");
    private final BarChart<String, Number> perfChart;

    // Benchmarks
    private final ObservableList<BenchmarkResult> benchmarkRows = FXCollections.observableArrayList();
    private final TableView<BenchmarkResult> benchmarkTable = new TableView<>(benchmarkRows);
    private final Label benchmarkDetailLabel = new Label("Select a benchmark run or click Benchmark to measure.");

    private final VBox problemsRoot;
    private final VBox compilerOutputRoot;
    private final VBox commandConsoleRoot;
    private final ScrollPane performanceRoot;
    private final VBox benchmarksRoot;

    public DeveloperDockCompilerTabs(
        CompilerService compilerService,
        NotificationService notifications,
        Supplier<Path> workspaceRootSupplier,
        CompilerExplorerPane.TriConsumer<Path, Integer, Integer> onNavigateDiagnostic
    ) {
        this.compilerService = Objects.requireNonNull(compilerService);
        this.notifications = Objects.requireNonNull(notifications);
        this.workspaceRootSupplier = Objects.requireNonNull(workspaceRootSupplier);
        this.onNavigateDiagnostic = Objects.requireNonNull(onNavigateDiagnostic);

        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        yAxis.setLabel("Duration (ms)");
        this.perfChart = new BarChart<>(xAxis, yAxis);
        this.perfChart.setLegendVisible(true);
        this.perfChart.setAnimated(false);
        this.perfChart.setPrefHeight(160);

        this.problemsRoot = buildProblemsPanel();
        this.compilerOutputRoot = buildCompilerOutputPanel();
        this.commandConsoleRoot = buildCommandConsolePanel();
        this.performanceRoot = buildPerformancePanel();
        this.benchmarksRoot = buildBenchmarksPanel();

        benchmarkRows.setAll(compilerService.performanceHistory().benchmarkHistory());
    }

    public Node problemsView() {
        return problemsRoot;
    }

    public Node compilerOutputView() {
        return compilerOutputRoot;
    }

    public Node commandConsoleView() {
        return commandConsoleRoot;
    }

    public Node performanceView() {
        return performanceRoot;
    }

    public Node benchmarksView() {
        return benchmarksRoot;
    }

    public void onCompilationCompleted(CompilationResult res) {
        if (res == null) {
            return;
        }
        diagnosticsList.setAll(res.diagnostics());
        problemsSummary.setText(res.diagnostics().isEmpty()
            ? (res.success() ? "0 compiler diagnostics (" + res.providerDisplayName() + ")." : res.summaryMessage())
            : res.diagnostics().size() + " diagnostic(s) reported by " + res.providerDisplayName());

        appendOutputBlock(
            "[COMPILE " + res.providerDisplayName() + " | " + res.targetPlatform().id() + "] "
                + res.sourceFile().getFileName() + "\n"
                + "  Command : " + String.join(" ", res.executedCommand()) + "\n"
                + "  Started : " + res.startedAt() + "  Finished: " + res.completedAt() + "\n"
                + "  Exit    : " + res.exitCode()
                + (res.metrics() != null ? String.format(Locale.US, "  Duration: %.2f ms", res.metrics().editorMeasuredTotalMs()) : "")
                + "\n"
                + (res.artifacts().isEmpty() ? "" : "  Artifacts: " + res.artifacts().stream()
                    .map(a -> a.fileName() + " (" + a.sizeBytes() + " B)").toList() + "\n")
                + (!res.standardOutput().isBlank() ? "--- STDOUT ---\n" + res.standardOutput().trim() + "\n" : "")
                + (!res.standardError().isBlank() ? "--- STDERR ---\n" + res.standardError().trim() + "\n" : "")
                + "\n"
        );
        updatePerformanceDashboard(res);
    }

    public void onExecutionCompleted(ExecutionResult exec) {
        if (exec == null) {
            return;
        }
        appendOutputBlock(
            "[RUN] Command: " + String.join(" ", exec.executedCommand()) + "\n"
                + "  Exit: " + exec.exitCode()
                + (exec.metrics() != null ? String.format(Locale.US, "  Runtime: %.2f ms", exec.metrics().editorMeasuredRuntimeMs()) : "")
                + "\n"
                + (!exec.standardOutput().isBlank() ? exec.standardOutput().trim() + "\n" : "")
                + (!exec.standardError().isBlank() ? "--- STDERR ---\n" + exec.standardError().trim() + "\n" : "")
                + "\n"
        );
    }

    public void onBenchmarkCompleted(BenchmarkResult res) {
        benchmarkRows.setAll(compilerService.performanceHistory().benchmarkHistory());
        if (res != null && !benchmarkRows.isEmpty()) {
            benchmarkTable.getSelectionModel().selectFirst();
            renderBenchmarkDetails(res);
        }
    }

    private VBox buildProblemsPanel() {
        problemsSummary.getStyleClass().add("empty-state-body");
        problemsTable.getStyleClass().add("studio-table");

        TableColumn<CompilerDiagnostic, String> sevCol = new TableColumn<>("Severity");
        sevCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().severity().label()));
        sevCol.setPrefWidth(75);
        TableColumn<CompilerDiagnostic, String> stageCol = new TableColumn<>("Stage");
        stageCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().stage().displayName()));
        stageCol.setPrefWidth(100);
        TableColumn<CompilerDiagnostic, String> codeCol = new TableColumn<>("Code");
        codeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().code()));
        codeCol.setPrefWidth(85);
        TableColumn<CompilerDiagnostic, String> locCol = new TableColumn<>("Location");
        locCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().locationDisplay()));
        locCol.setPrefWidth(140);
        TableColumn<CompilerDiagnostic, String> msgCol = new TableColumn<>("Message");
        msgCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().message()));
        msgCol.setPrefWidth(460);
        problemsTable.getColumns().setAll(sevCol, stageCol, codeCol, locCol, msgCol);
        problemsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        problemsTable.setRowFactory(tv -> {
            TableRow<CompilerDiagnostic> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (!row.isEmpty() && e.getClickCount() >= 1) {
                    CompilerDiagnostic d = row.getItem();
                    if (d.filePath() != null && d.hasSourceLocation()) {
                        onNavigateDiagnostic.accept(d.filePath(), d.line(), d.column());
                    }
                }
            });
            return row;
        });

        VBox box = new VBox(6, problemsSummary, problemsTable);
        box.setPadding(new Insets(8));
        VBox.setVgrow(problemsTable, Priority.ALWAYS);
        return box;
    }

    private VBox buildCompilerOutputPanel() {
        outputFilterField.setPromptText("Filter compiler log...");
        outputFilterField.getStyleClass().add("studio-input");
        outputFilterField.textProperty().addListener((obs, o, n) -> refreshFilteredOutput());
        errorsOnlyCheck.getStyleClass().add("studio-checkbox");
        errorsOnlyCheck.setOnAction(e -> refreshFilteredOutput());

        Button copyBtn = new Button("Copy");
        copyBtn.getStyleClass().add("secondary-button");
        copyBtn.setOnAction(e -> {
            ClipboardContent cc = new ClipboardContent();
            cc.putString(compilerOutputArea.getText());
            Clipboard.getSystemClipboard().setContent(cc);
        });
        Button saveLogBtn = new Button("Save Log...");
        saveLogBtn.getStyleClass().add("secondary-button");
        saveLogBtn.setOnAction(e -> saveOutputLog());
        Button clearBtn = new Button("Clear");
        clearBtn.getStyleClass().add("secondary-button");
        clearBtn.setOnAction(e -> {
            rawOutputHistory.setLength(0);
            compilerOutputArea.clear();
        });

        FlowPane tools = new FlowPane(6, 6, outputFilterField, errorsOnlyCheck, copyBtn, saveLogBtn, clearBtn);
        tools.setAlignment(Pos.CENTER_LEFT);

        compilerOutputArea.setEditable(false);
        compilerOutputArea.getStyleClass().add("ext-manifest-code");
        VBox box = new VBox(6, tools, compilerOutputArea);
        box.setPadding(new Insets(8));
        VBox.setVgrow(compilerOutputArea, Priority.ALWAYS);
        return box;
    }

    private VBox buildCommandConsolePanel() {
        Label note = new Label("Basic Command Console (non-PTY process runner for compiler dev; full PTY deferred to M10).");
        note.getStyleClass().add("empty-state-body");
        note.setWrapText(true);

        consoleCmdField.setPromptText("Enter command without shell chaining (e.g. javac -version, git status, mvn -version)");
        consoleCmdField.getStyleClass().add("studio-input");

        Button runCmdBtn = new Button("Run");
        runCmdBtn.getStyleClass().add("primary-button");
        runCmdBtn.setGraphic(new FontIcon(Codicons.TERMINAL));
        Button stopCmdBtn = new Button("Stop");
        stopCmdBtn.getStyleClass().add("secondary-button");
        stopCmdBtn.setOnAction(e -> compilerService.cancelCurrentOperation());
        Button clearBtn = new Button("Clear");
        clearBtn.getStyleClass().add("secondary-button");
        clearBtn.setOnAction(e -> commandConsoleArea.clear());

        Runnable runAction = () -> {
            List<String> tokens = CompilerConfiguration.parseSafeArgumentTokens(consoleCmdField.getText());
            if (tokens.isEmpty()) {
                return;
            }
            Path wd = workspaceRootSupplier.get() != null
                ? workspaceRootSupplier.get() : Path.of(".").toAbsolutePath().normalize();
            commandConsoleArea.appendText("> " + String.join(" ", tokens) + " (cwd: " + wd + ")\n");
            compilerService.runCommandInWorkspaceAsync(tokens, wd).thenAccept(out ->
                javafx.application.Platform.runLater(() -> {
                    if (!out.standardOutput().isBlank()) {
                        commandConsoleArea.appendText(out.standardOutput());
                        if (!out.standardOutput().endsWith("\n")) {
                            commandConsoleArea.appendText("\n");
                        }
                    }
                    if (!out.standardError().isBlank()) {
                        commandConsoleArea.appendText("[STDERR] " + out.standardError() + "\n");
                    }
                    commandConsoleArea.appendText(String.format(
                        Locale.US, "[exit %d in %.1f ms]\n\n", out.exitCode(), out.elapsedMs()));
                }));
        };
        runCmdBtn.setOnAction(e -> runAction.run());
        consoleCmdField.setOnAction(e -> runAction.run());

        HBox inputRow = new HBox(6, consoleCmdField, runCmdBtn, stopCmdBtn, clearBtn);
        HBox.setHgrow(consoleCmdField, Priority.ALWAYS);
        inputRow.setAlignment(Pos.CENTER_LEFT);

        commandConsoleArea.setEditable(false);
        commandConsoleArea.getStyleClass().add("ext-manifest-code");
        VBox box = new VBox(6, note, inputRow, commandConsoleArea);
        box.setPadding(new Insets(8));
        VBox.setVgrow(commandConsoleArea, Priority.ALWAYS);
        return box;
    }

    private ScrollPane buildPerformancePanel() {
        perfSummaryLabel.getStyleClass().add("empty-state-body");
        perfSummaryLabel.setWrapText(true);
        cacheStatsLabel.getStyleClass().add("empty-state-body");
        cacheStatsLabel.setWrapText(true);
        VBox body = new VBox(8, perfSummaryLabel, cacheStatsLabel, perfChart);
        body.setPadding(new Insets(10));
        ScrollPane sp = new ScrollPane(body);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("welcome-scroll");
        return sp;
    }

    private VBox buildBenchmarksPanel() {
        Button runBtn = new Button("Run Active Benchmark");
        runBtn.getStyleClass().add("primary-button");
        Button exportCsvBtn = new Button("Export CSV...");
        exportCsvBtn.getStyleClass().add("secondary-button");
        exportCsvBtn.setOnAction(e -> exportBenchmarks(true));
        Button exportJsonBtn = new Button("Export JSON...");
        exportJsonBtn.getStyleClass().add("secondary-button");
        exportJsonBtn.setOnAction(e -> exportBenchmarks(false));
        Button clearHistBtn = new Button("Clear History");
        clearHistBtn.getStyleClass().add("secondary-button");
        clearHistBtn.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Clear all saved local benchmark history?", ButtonType.YES, ButtonType.NO);
            if (confirm.showAndWait().orElse(ButtonType.NO) == ButtonType.YES) {
                compilerService.performanceHistory().clearBenchmarkHistory();
                benchmarkRows.clear();
                benchmarkDetailLabel.setText("Benchmark history cleared.");
            }
        });

        runBtn.setOnAction(e -> {
            // Triggers through active command
            var latest = compilerService.latestCompilation();
            if (latest.isEmpty() || latest.get().sourceFile() == null) {
                notifications.notify(NotificationService.Level.WARNING, "Compile or open a file first.");
                return;
            }
            var cfg = compilerService.configuration();
            var req = new rkcc.studio.compiler.benchmark.BenchmarkRequest(
                latest.get().sourceFile(),
                workspaceRootSupplier.get(),
                cfg.activeProviderId(),
                cfg.targetPlatform(),
                rkcc.studio.compiler.benchmark.BenchmarkRequest.BenchmarkMode.COMPILE_BENCHMARK,
                1, 5, cfg, cfg.acceleration(), cfg.optimization(), cfg.programArgs()
            );
            compilerService.runBenchmarkAsync(req).thenAccept(res ->
                javafx.application.Platform.runLater(() -> onBenchmarkCompleted(res)));
        });

        FlowPane tools = new FlowPane(6, 6, runBtn, exportCsvBtn, exportJsonBtn, clearHistBtn);
        tools.setAlignment(Pos.CENTER_LEFT);

        benchmarkTable.getStyleClass().add("studio-table");
        TableColumn<BenchmarkResult, String> srcCol = new TableColumn<>("Source");
        srcCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().sourceFileName()));
        srcCol.setPrefWidth(120);
        TableColumn<BenchmarkResult, String> compCol = new TableColumn<>("Compiler");
        compCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().compilerName()));
        compCol.setPrefWidth(140);
        TableColumn<BenchmarkResult, String> modeCol = new TableColumn<>("Mode");
        modeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().mode().displayName()));
        modeCol.setPrefWidth(140);
        TableColumn<BenchmarkResult, Number> iterCol = new TableColumn<>("Runs");
        iterCol.setCellValueFactory(c -> new SimpleIntegerProperty(c.getValue().requestedIterations()));
        iterCol.setPrefWidth(55);
        TableColumn<BenchmarkResult, String> meanCol = new TableColumn<>("Mean (ms)");
        meanCol.setCellValueFactory(c -> new SimpleStringProperty(
            c.getValue().primaryStats() != null && Double.isFinite(c.getValue().primaryStats().meanMs())
                ? String.format(Locale.US, "%.2f", c.getValue().primaryStats().meanMs()) : "N/A"));
        meanCol.setPrefWidth(85);
        TableColumn<BenchmarkResult, String> minMaxCol = new TableColumn<>("Min / Max");
        minMaxCol.setCellValueFactory(c -> {
            var s = c.getValue().primaryStats();
            return new SimpleStringProperty(s != null && Double.isFinite(s.minMs())
                ? String.format(Locale.US, "%.2f / %.2f", s.minMs(), s.maxMs()) : "N/A");
        });
        minMaxCol.setPrefWidth(120);
        TableColumn<BenchmarkResult, String> impCol = new TableColumn<>("Speedup / Δ%");
        impCol.setCellValueFactory(c -> new SimpleStringProperty(
            Double.isFinite(c.getValue().speedupRatio())
                ? String.format(Locale.US, "%.2fx (%.1f%%)", c.getValue().speedupRatio(), c.getValue().percentageImprovement())
                : "Baseline"));
        impCol.setPrefWidth(120);
        benchmarkTable.getColumns().setAll(srcCol, compCol, modeCol, iterCol, meanCol, minMaxCol, impCol);
        benchmarkTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        benchmarkTable.getSelectionModel().selectedItemProperty().addListener((obs, o, sel) -> renderBenchmarkDetails(sel));
        benchmarkDetailLabel.getStyleClass().add("empty-state-body");
        benchmarkDetailLabel.setWrapText(true);

        VBox box = new VBox(6, tools, benchmarkDetailLabel, benchmarkTable);
        box.setPadding(new Insets(8));
        VBox.setVgrow(benchmarkTable, Priority.ALWAYS);
        return box;
    }

    private void updatePerformanceDashboard(CompilationResult res) {
        CompilationMetrics m = res.metrics();
        if (m == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(
            Locale.US,
            "Latest Build: %s (%s) · Editor Elapsed: %.2f ms · Backend Reported: %s · Artifacts: %d bytes",
            res.sourceFile().getFileName(),
            res.providerDisplayName(),
            m.editorMeasuredTotalMs(),
            m.compilerReportedTotalMs() != null
                ? String.format(Locale.US, "%.2f ms", m.compilerReportedTotalMs())
                : "Unavailable",
            m.totalArtifactBytes()
        ));
        perfSummaryLabel.setText(sb.toString());

        if (res.accelerationReport() != null && res.accelerationReport().supported()) {
            CacheStatistics cs = res.accelerationReport().cacheStatistics();
            cacheStatsLabel.setText(
                "Cache Hit: " + (cs.cacheHit() != null ? cs.cacheHit() : "Unavailable")
                    + " · Hit Rate: " + (cs.hitRatePercent() != null ? String.format(Locale.US, "%.1f%%", cs.hitRatePercent()) : "Unavailable")
                    + " · Cached Artifacts: " + (cs.cachedArtifactCount() != null ? cs.cachedArtifactCount() : "Unavailable")
                    + (res.accelerationReport().summary().isEmpty() ? "" : " · " + res.accelerationReport().summary())
            );
        } else {
            cacheStatsLabel.setText("Cache Statistics: Unavailable (backend acceleration metrics not reported).");
        }

        perfChart.getData().clear();
        XYChart.Series<String, Number> historySeries = new XYChart.Series<>();
        historySeries.setName("Recent Compilations (Editor Wall-Clock ms)");
        var hist = compilerService.performanceHistory().compilationHistory();
        int start = Math.max(0, hist.size() - 10);
        for (int i = start; i < hist.size(); i++) {
            var rec = hist.get(i);
            historySeries.getData().add(new XYChart.Data<>("#" + (i + 1) + " " + rec.sourceName(), rec.editorDurationMs()));
        }
        perfChart.getData().add(historySeries);

        if (!m.compilerStageTimingsMs().isEmpty()) {
            XYChart.Series<String, Number> stageSeries = new XYChart.Series<>();
            stageSeries.setName("Compiler-Reported Stage Timings (ms)");
            for (Map.Entry<CompilationStage, Double> entry : m.compilerStageTimingsMs().entrySet()) {
                stageSeries.getData().add(new XYChart.Data<>(entry.getKey().displayName(), entry.getValue()));
            }
            perfChart.getData().add(stageSeries);
        }
    }

    private void renderBenchmarkDetails(BenchmarkResult r) {
        if (r == null) {
            return;
        }
        var ps = r.primaryStats();
        String statsTxt = ps != null && ps.validSampleCount() > 0
            ? String.format(Locale.US, "Min=%.2f ms, Max=%.2f ms, Mean=%.2f ms, Median=%.2f ms, StdDev=%.2f ms",
                ps.minMs(), ps.maxMs(), ps.meanMs(), ps.medianMs(), ps.standardDeviationMs())
            : r.statusMessage();
        benchmarkDetailLabel.setText(
            r.compilerName() + " [" + r.targetPlatform().id() + "] · " + r.methodologyLabel() + " -> " + statsTxt
        );
    }

    private void appendOutputBlock(String block) {
        rawOutputHistory.append(block);
        if (rawOutputHistory.length() > 200_000) {
            rawOutputHistory.delete(0, rawOutputHistory.length() - 160_000);
        }
        refreshFilteredOutput();
    }

    private void refreshFilteredOutput() {
        String filter = outputFilterField.getText() == null ? "" : outputFilterField.getText().trim().toLowerCase(Locale.ROOT);
        boolean errsOnly = errorsOnlyCheck.isSelected();
        if (filter.isEmpty() && !errsOnly) {
            compilerOutputArea.setText(rawOutputHistory.toString());
            compilerOutputArea.setScrollTop(Double.MAX_VALUE);
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (String line : rawOutputHistory.toString().split("\n")) {
            String lower = line.toLowerCase(Locale.ROOT);
            if (errsOnly && !(lower.contains("error") || lower.contains("stderr") || lower.contains("fail"))) {
                continue;
            }
            if (!filter.isEmpty() && !lower.contains(filter)) {
                continue;
            }
            sb.append(line).append('\n');
        }
        compilerOutputArea.setText(sb.toString());
    }

    private void saveOutputLog() {
        FileChooser fc = new FileChooser();
        fc.setTitle("Save Compiler Log");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Log File (*.log)", "*.log"));
        File chosen = fc.showSaveDialog(compilerOutputArea.getScene() != null
            ? compilerOutputArea.getScene().getWindow() : null);
        if (chosen != null) {
            try {
                Files.writeString(chosen.toPath(), rawOutputHistory.toString(), StandardCharsets.UTF_8);
                notifications.notify(NotificationService.Level.SUCCESS, "Saved compiler log to " + chosen.getName());
            } catch (IOException ex) {
                notifications.notify(NotificationService.Level.ERROR, "Save log failed: " + ex.getMessage());
            }
        }
    }

    private void exportBenchmarks(boolean csv) {
        if (benchmarkRows.isEmpty()) {
            notifications.notify(NotificationService.Level.WARNING, "No benchmark results to export.");
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setTitle(csv ? "Export Benchmarks CSV" : "Export Benchmarks JSON");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(
            csv ? "CSV (*.csv)" : "JSON (*.json)", csv ? "*.csv" : "*.json"));
        File chosen = fc.showSaveDialog(benchmarkTable.getScene() != null
            ? benchmarkTable.getScene().getWindow() : null);
        if (chosen != null) {
            try {
                if (csv) {
                    compilerService.performanceHistory().exportCsv(chosen.toPath(), List.copyOf(benchmarkRows));
                } else {
                    compilerService.performanceHistory().exportJson(chosen.toPath(), List.copyOf(benchmarkRows));
                }
                notifications.notify(NotificationService.Level.SUCCESS, "Exported benchmarks to " + chosen.getName());
            } catch (IOException ex) {
                notifications.notify(NotificationService.Level.ERROR, "Benchmark export failed: " + ex.getMessage());
            }
        }
    }
}
