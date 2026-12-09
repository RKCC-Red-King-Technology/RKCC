package rkcc.studio.ui.compiler;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.compiler.acceleration.AccelerationConfiguration;
import rkcc.studio.compiler.benchmark.BenchmarkRequest;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.capabilities.OptimizationLevel;
import rkcc.studio.compiler.capabilities.OptimizationPass;
import rkcc.studio.compiler.configuration.CompilerConfiguration;
import rkcc.studio.compiler.execution.CompilerService;
import rkcc.studio.compiler.optimization.OptimizationConfiguration;
import rkcc.studio.compiler.toolchain.ToolStatus;
import rkcc.studio.compiler.toolchain.ToolchainReport;
import rkcc.studio.services.NotificationService;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Scrollable Compiler Developer Tools panel configuring local RKCC compiler paths, toolchain
 * overrides, command preview, capability-gated acceleration/optimization parameters, and
 * repeatable benchmark settings without mutating shared repository settings.
 */
public final class CompilerDeveloperToolsPane extends ScrollPane {

    private final CompilerService compilerService;
    private final NotificationService notifications;
    private final Supplier<Path> activeSourceSupplier;
    private final Supplier<Path> workspaceRootSupplier;
    private final Runnable onStateChanged;

    private final TextField rkccLocationField = new TextField();
    private final TextField rkccMainClassField = new TextField();
    private final TextField rkccExeField = new TextField();
    private final TextField rkccCapFlagField = new TextField();
    private final TextField buildDirField = new TextField();
    private final TextField extraArgsField = new TextField();
    private final TextField programArgsField = new TextField();
    private final TextField nasmField = new TextField();
    private final TextField gccField = new TextField();
    private final TextField ldField = new TextField();
    private final TextArea commandPreviewArea = new TextArea();

    private final VBox toolchainBox = new VBox(5);
    private final VBox capabilitiesBox = new VBox(4);

    // Acceleration controls (capability-gated)
    private final Label accelStatusLabel = new Label();
    private final CheckBox accelEnabledCheck = checkBox("Enable Acceleration");
    private final CheckBox accelCacheCheck = checkBox("Compilation Caching");
    private final CheckBox accelIncCheck = checkBox("Incremental Compilation");
    private final CheckBox accelParallelCheck = checkBox("Parallel Compilation");
    private final CheckBox accelProfileCheck = checkBox("Stage Profiling");
    private final Spinner<Integer> workerSpinner = new Spinner<>(1, 32, 4);
    private final TextField cacheDirField = new TextField();

    // Optimization controls (capability-gated)
    private final Label optStatusLabel = new Label();
    private final CheckBox optEnabledCheck = checkBox("Enable Optimization");
    private final ComboBox<OptimizationLevel> optLevelBox = new ComboBox<>();
    private final CheckBox optReportCheck = checkBox("Request Optimization Report");
    private final VBox optPassesBox = new VBox(4);
    private final Button compareOptAsmBtn = new Button("Compare Unopt vs Opt ASM");

    // Benchmark controls
    private final ComboBox<BenchmarkRequest.BenchmarkMode> benchModeBox = new ComboBox<>(
        FXCollections.observableArrayList(BenchmarkRequest.BenchmarkMode.values()));
    private final Spinner<Integer> warmUpSpinner = new Spinner<>(0, 10, 1);
    private final Spinner<Integer> iterationsSpinner = new Spinner<>(1, 50, 5);
    private final Button runBenchBtn = new Button("Run Benchmark");

    public CompilerDeveloperToolsPane(
        CompilerService compilerService,
        NotificationService notifications,
        Supplier<Path> activeSourceSupplier,
        Supplier<Path> workspaceRootSupplier,
        Runnable onStateChanged
    ) {
        this.compilerService = Objects.requireNonNull(compilerService);
        this.notifications = Objects.requireNonNull(notifications);
        this.activeSourceSupplier = Objects.requireNonNull(activeSourceSupplier);
        this.workspaceRootSupplier = Objects.requireNonNull(workspaceRootSupplier);
        this.onStateChanged = Objects.requireNonNull(onStateChanged);

        getStyleClass().add("welcome-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        VBox content = new VBox(12);
        content.setPadding(new Insets(10, 10, 16, 10));

        content.getChildren().addAll(
            buildDeveloperConfigSection(),
            buildToolchainSection(),
            buildCapabilitiesSection(),
            buildAccelerationSection(),
            buildOptimizationSection(),
            buildBenchmarkSection()
        );
        setContent(content);

        loadFromService();
    }

    public void refreshAll() {
        loadFromService();
    }

    public BenchmarkRequest buildCurrentBenchmarkRequest() {
        Path src = activeSourceSupplier.get();
        if (src == null) {
            return null;
        }
        return new BenchmarkRequest(
            src,
            workspaceRootSupplier.get(),
            compilerService.configuration().activeProviderId(),
            compilerService.configuration().targetPlatform(),
            benchModeBox.getValue(),
            warmUpSpinner.getValue(),
            iterationsSpinner.getValue(),
            collectConfiguration(),
            collectAcceleration(),
            collectOptimization(),
            CompilerConfiguration.parseSafeArgumentTokens(programArgsField.getText())
        );
    }

    private VBox buildDeveloperConfigSection() {
        Label h = sectionTitle("Local Compiler & Paths");
        rkccLocationField.setPromptText("modules/javacompiler or target/classes or .jar");
        rkccLocationField.getStyleClass().add("studio-input");
        rkccMainClassField.setPromptText(CompilerConfiguration.DEFAULT_RKCC_MAIN_CLASS);
        rkccMainClassField.getStyleClass().add("studio-input");
        rkccExeField.setPromptText("Optional custom executable/script path");
        rkccExeField.getStyleClass().add("studio-input");
        rkccCapFlagField.setPromptText("Optional --capabilities flag");
        rkccCapFlagField.getStyleClass().add("studio-input");
        buildDirField.setPromptText(CompilerConfiguration.DEFAULT_RELATIVE_BUILD_DIR);
        buildDirField.getStyleClass().add("studio-input");
        extraArgsField.setPromptText("Extra safe compiler flags");
        extraArgsField.getStyleClass().add("studio-input");
        programArgsField.setPromptText("Program runtime arguments");
        programArgsField.getStyleClass().add("studio-input");
        nasmField.setPromptText("Optional NASM path");
        nasmField.getStyleClass().add("studio-input");
        gccField.setPromptText("Optional GCC path");
        gccField.getStyleClass().add("studio-input");
        ldField.setPromptText("Optional ld path");
        ldField.getStyleClass().add("studio-input");

        Button browseRkccDirBtn = browseDirBtn(rkccLocationField, "Select RKCC Compiler Directory");
        Button browseRkccExeBtn = browseFileBtn(rkccExeField, "Select Compiler Executable");
        Button browseNasmBtn = browseFileBtn(nasmField, "Select NASM Executable");

        commandPreviewArea.setEditable(false);
        commandPreviewArea.setWrapText(true);
        commandPreviewArea.setPrefRowCount(3);
        commandPreviewArea.getStyleClass().add("ext-manifest-code");

        Button applyLocalBtn = new Button("Apply & Save Local");
        applyLocalBtn.getStyleClass().add("primary-button");
        applyLocalBtn.setOnAction(e -> applyAndSave(true, false));

        Button savePortableBtn = new Button("Export Portable .rkcc-compiler.json");
        savePortableBtn.getStyleClass().add("secondary-button");
        savePortableBtn.setOnAction(e -> applyAndSave(true, true));

        FlowPane btnRow = new FlowPane(6, 6, applyLocalBtn, savePortableBtn);

        VBox box = card(
            h,
            labeledRow("RKCC Dir/JAR:", rkccLocationField, browseRkccDirBtn),
            labeledRow("RKCC Main Class:", rkccMainClassField, null),
            labeledRow("RKCC Executable:", rkccExeField, browseRkccExeBtn),
            labeledRow("Capabilities Flag:", rkccCapFlagField, null),
            labeledRow("Build Subdir:", buildDirField, null),
            labeledRow("Compiler Args:", extraArgsField, null),
            labeledRow("Program Args:", programArgsField, null),
            labeledRow("NASM Override:", nasmField, browseNasmBtn),
            labeledRow("GCC Override:", gccField, null),
            labeledRow("Linker Override:", ldField, null),
            labelMuted("Exact Command Preview:"),
            commandPreviewArea,
            btnRow
        );
        return box;
    }

    private VBox buildToolchainSection() {
        Label h = sectionTitle("Detected Toolchain");
        Button refreshBtn = new Button("Re-detect Toolchain");
        refreshBtn.setGraphic(new FontIcon(Codicons.REFRESH));
        refreshBtn.getStyleClass().add("secondary-button");
        refreshBtn.setOnAction(e -> {
            compilerService.refreshToolchainAndCapabilities(workspaceRootSupplier.get());
            loadFromService();
            onStateChanged.run();
        });
        return card(h, toolchainBox, refreshBtn);
    }

    private VBox buildCapabilitiesSection() {
        Label h = sectionTitle("Active Provider Capabilities");
        return card(h, capabilitiesBox);
    }

    private VBox buildAccelerationSection() {
        Label h = sectionTitle("Acceleration Infrastructure (Ankit Contract)");
        accelStatusLabel.getStyleClass().add("empty-state-body");
        accelStatusLabel.setWrapText(true);
        cacheDirField.setPromptText("Optional compiler cache directory");
        cacheDirField.getStyleClass().add("studio-input");
        workerSpinner.setPrefWidth(80);
        HBox workersRow = new HBox(8, labelMuted("Workers:"), workerSpinner);
        workersRow.setAlignment(Pos.CENTER_LEFT);
        Button browseCacheBtn = browseDirBtn(cacheDirField, "Select Compiler Cache Directory");

        return card(
            h,
            accelStatusLabel,
            accelEnabledCheck,
            accelCacheCheck,
            accelIncCheck,
            accelParallelCheck,
            accelProfileCheck,
            workersRow,
            labeledRow("Cache Dir:", cacheDirField, browseCacheBtn)
        );
    }

    private VBox buildOptimizationSection() {
        Label h = sectionTitle("Optimization Infrastructure (Janesh Contract)");
        optStatusLabel.getStyleClass().add("empty-state-body");
        optStatusLabel.setWrapText(true);
        optLevelBox.getStyleClass().add("studio-combo");
        compareOptAsmBtn.getStyleClass().add("secondary-button");
        compareOptAsmBtn.setOnAction(e -> {
            Path src = activeSourceSupplier.get();
            if (src == null) {
                notifications.notify(NotificationService.Level.WARNING, "Open a source file first.");
                return;
            }
            OptimizationConfiguration baseOpt = OptimizationConfiguration.disabled();
            OptimizationConfiguration targetOpt = collectOptimization();
            compilerService.compareOptimizationAssemblyAsync(src, baseOpt, targetOpt).thenAccept(res ->
                Platform.runLater(() -> {
                    if (res.success()) {
                        notifications.notify(NotificationService.Level.INFO, "Computed assembly comparison.");
                    } else {
                        notifications.notify(NotificationService.Level.ERROR, res.summaryMessage());
                    }
                    onStateChanged.run();
                }));
        });
        return card(
            h,
            optStatusLabel,
            optEnabledCheck,
            new HBox(8, labelMuted("Level:"), optLevelBox),
            optReportCheck,
            optPassesBox,
            compareOptAsmBtn
        );
    }

    private VBox buildBenchmarkSection() {
        Label h = sectionTitle("Benchmark Configuration");
        benchModeBox.getStyleClass().add("studio-combo");
        benchModeBox.setValue(BenchmarkRequest.BenchmarkMode.COMPILE_BENCHMARK);
        warmUpSpinner.setPrefWidth(72);
        iterationsSpinner.setPrefWidth(72);

        runBenchBtn.getStyleClass().add("primary-button");
        runBenchBtn.setGraphic(new FontIcon(Codicons.DASHBOARD));
        runBenchBtn.setOnAction(e -> {
            BenchmarkRequest req = buildCurrentBenchmarkRequest();
            if (req == null) {
                notifications.notify(NotificationService.Level.WARNING, "Open a file to benchmark.");
                return;
            }
            compilerService.runBenchmarkAsync(req).thenAccept(res ->
                Platform.runLater(() -> {
                    notifications.notify(
                        res.success() ? NotificationService.Level.SUCCESS : NotificationService.Level.ERROR,
                        res.statusMessage()
                    );
                    onStateChanged.run();
                }));
        });

        HBox counts = new HBox(8, labelMuted("Warm-up:"), warmUpSpinner, labelMuted("Runs:"), iterationsSpinner);
        counts.setAlignment(Pos.CENTER_LEFT);
        return card(h, benchModeBox, counts, runBenchBtn);
    }

    private void applyAndSave(boolean saveLocal, boolean savePortable) {
        CompilerConfiguration next = collectConfiguration();
        compilerService.updateConfiguration(next, saveLocal, savePortable);
        loadFromService();
        onStateChanged.run();
        notifications.notify(
            NotificationService.Level.SUCCESS,
            savePortable
                ? "Saved portable .rkcc-compiler.json and local toolchain overrides."
                : "Updated compiler configuration and refreshed capabilities."
        );
    }

    private CompilerConfiguration collectConfiguration() {
        var existing = compilerService.configuration();
        return new CompilerConfiguration(
            existing.activeProviderId(),
            existing.targetPlatform(),
            buildDirField.getText(),
            CompilerConfiguration.parseSafeArgumentTokens(extraArgsField.getText()),
            CompilerConfiguration.parseSafeArgumentTokens(programArgsField.getText()),
            rkccLocationField.getText(),
            rkccMainClassField.getText(),
            rkccExeField.getText(),
            rkccCapFlagField.getText(),
            existing.javaExecutablePath(),
            existing.javacExecutablePath(),
            nasmField.getText(),
            gccField.getText(),
            ldField.getText(),
            collectAcceleration(),
            collectOptimization()
        );
    }

    private AccelerationConfiguration collectAcceleration() {
        String rawCache = cacheDirField.getText() == null ? "" : cacheDirField.getText().trim();
        return new AccelerationConfiguration(
            accelEnabledCheck.isSelected(),
            accelCacheCheck.isSelected(),
            accelIncCheck.isSelected(),
            accelParallelCheck.isSelected(),
            workerSpinner.getValue(),
            rawCache.isEmpty() ? null : Path.of(rawCache),
            accelProfileCheck.isSelected()
        );
    }

    private OptimizationConfiguration collectOptimization() {
        List<String> passes = new ArrayList<>();
        for (var node : optPassesBox.getChildren()) {
            if (node instanceof CheckBox cb && cb.isSelected() && cb.getUserData() instanceof String passId) {
                passes.add(passId);
            }
        }
        return new OptimizationConfiguration(
            optEnabledCheck.isSelected(),
            optLevelBox.getValue() != null ? optLevelBox.getValue() : OptimizationLevel.NONE,
            passes,
            optReportCheck.isSelected()
        );
    }

    private void loadFromService() {
        CompilerConfiguration cfg = compilerService.configuration();
        rkccLocationField.setText(cfg.rkccCompilerLocation());
        rkccMainClassField.setText(cfg.rkccMainClass());
        rkccExeField.setText(cfg.rkccExecutablePath());
        rkccCapFlagField.setText(cfg.rkccCapabilitiesFlag());
        buildDirField.setText(cfg.relativeBuildDir());
        extraArgsField.setText(String.join(" ", cfg.extraCompilerArgs()));
        programArgsField.setText(String.join(" ", cfg.programArgs()));
        nasmField.setText(cfg.nasmExecutablePath());
        gccField.setText(cfg.gccExecutablePath());
        ldField.setText(cfg.linkerExecutablePath());
        commandPreviewArea.setText(compilerService.previewCompileCommand(activeSourceSupplier.get()));

        renderToolchain(compilerService.latestToolchain());
        renderCapabilities(compilerService.activeCapabilities(), cfg);
    }

    private void renderToolchain(ToolchainReport report) {
        toolchainBox.getChildren().clear();
        if (report == null) {
            return;
        }
        for (ToolStatus tool : report.tools()) {
            Label status = new Label((tool.available() ? "[OK] " : "[MISSING] ") + tool.displayName());
            status.getStyleClass().addAll("ext-pill", tool.available() ? "ext-badge-import" : "ext-badge-host");
            status.setWrapText(true);
            Label detail = labelMuted(tool.available()
                ? (tool.version().isEmpty() ? tool.statusMessage() : tool.version())
                : tool.statusMessage() + (tool.setupGuidance().isEmpty() ? "" : " " + tool.setupGuidance()));
            VBox row = new VBox(2, status, detail);
            toolchainBox.getChildren().add(row);
        }
    }

    private void renderCapabilities(CompilerCapabilities caps, CompilerConfiguration cfg) {
        capabilitiesBox.getChildren().clear();
        if (caps == null) {
            return;
        }
        Label avail = new Label(caps.available()
            ? caps.compilerName() + " — Available (" + String.join(", ", caps.supportedLanguageFeatures()) + ")"
            : caps.compilerName() + " — Unavailable: " + caps.unavailableReason());
        avail.setWrapText(true);
        avail.getStyleClass().add("empty-state-body");
        capabilitiesBox.getChildren().add(avail);

        FlowPane badges = new FlowPane(4, 4,
            capPill("Compile", caps.sourceCompilation()),
            capPill("Tokens", caps.tokenExport()),
            capPill("AST", caps.astExport()),
            capPill("Semantic", caps.semanticExport()),
            capPill("Assembly", caps.assemblyGeneration()),
            capPill("Run", caps.programExecution()),
            capPill("Diagnostics", caps.structuredDiagnostics()),
            capPill("Acceleration", caps.acceleration().supported()),
            capPill("Optimization", caps.optimization().supported())
        );
        capabilitiesBox.getChildren().add(badges);

        // Gate Acceleration UI strictly by backend advertisement
        var accCaps = caps.acceleration();
        var accCfg = cfg.acceleration();
        accelEnabledCheck.setSelected(accCaps.supported() && accCfg.enabled());
        accelEnabledCheck.setDisable(!accCaps.supported());
        accelCacheCheck.setSelected(accCaps.caching() && accCfg.cachingEnabled());
        accelCacheCheck.setDisable(!accCaps.caching());
        accelIncCheck.setSelected(accCaps.incrementalCompilation() && accCfg.incrementalEnabled());
        accelIncCheck.setDisable(!accCaps.incrementalCompilation());
        accelParallelCheck.setSelected(accCaps.parallelCompilation() && accCfg.parallelEnabled());
        accelParallelCheck.setDisable(!accCaps.parallelCompilation());
        accelProfileCheck.setSelected(accCaps.stageProfiling() && accCfg.stageProfilingEnabled());
        accelProfileCheck.setDisable(!accCaps.stageProfiling());
        workerSpinner.setDisable(!accCaps.parallelCompilation());
        cacheDirField.setDisable(!accCaps.caching());
        cacheDirField.setText(accCfg.cacheDirectory() != null ? accCfg.cacheDirectory().toString() : "");
        accelStatusLabel.setText(accCaps.supported()
            ? "Acceleration active via verified capability schema."
            : "Unsupported: " + accCaps.unavailableReason());

        // Gate Optimization UI strictly by backend advertisement
        var optCaps = caps.optimization();
        var optCfg = cfg.optimization();
        optEnabledCheck.setSelected(optCaps.supported() && optCfg.enabled());
        optEnabledCheck.setDisable(!optCaps.supported());
        optLevelBox.setItems(FXCollections.observableArrayList(
            optCaps.supportedLevels().isEmpty() ? List.of(OptimizationLevel.NONE) : optCaps.supportedLevels()));
        optLevelBox.setValue(optCfg.level());
        optLevelBox.setDisable(!optCaps.supported());
        optReportCheck.setSelected(optCaps.optimizationReportSupported() && optCfg.requestReport());
        optReportCheck.setDisable(!optCaps.optimizationReportSupported());
        compareOptAsmBtn.setDisable(!optCaps.supported() || !caps.assemblyGeneration());

        optPassesBox.getChildren().clear();
        if (optCaps.supported() && !optCaps.supportedPasses().isEmpty()) {
            for (OptimizationPass pass : optCaps.supportedPasses()) {
                CheckBox cb = checkBox(pass.displayName());
                cb.setUserData(pass.id());
                cb.setSelected(optCfg.selectedPassIds().contains(pass.id()) || pass.enabledByDefault());
                cb.setDisable(!optCaps.passSelectionSupported());
                if (!pass.description().isEmpty()) {
                    cb.setTooltip(new Tooltip(pass.description()));
                }
                optPassesBox.getChildren().add(cb);
            }
        }
        optStatusLabel.setText(optCaps.supported()
            ? "Optimization levels/passes enabled via verified capability schema."
            : "Unsupported: " + optCaps.unavailableReason());
    }

    private Button browseDirBtn(TextField target, String title) {
        Button b = new Button("...");
        b.getStyleClass().add("secondary-button");
        b.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            dc.setTitle(title);
            Window w = getScene() != null ? getScene().getWindow() : null;
            File f = dc.showDialog(w);
            if (f != null) {
                target.setText(f.getAbsolutePath());
            }
        });
        return b;
    }

    private Button browseFileBtn(TextField target, String title) {
        Button b = new Button("...");
        b.getStyleClass().add("secondary-button");
        b.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle(title);
            Window w = getScene() != null ? getScene().getWindow() : null;
            File f = fc.showOpenDialog(w);
            if (f != null) {
                target.setText(f.getAbsolutePath());
            }
        });
        return b;
    }

    private static HBox labeledRow(String label, TextField field, Button browseBtn) {
        Label l = labelMuted(label);
        l.setMinWidth(105);
        HBox row = browseBtn != null ? new HBox(4, l, field, browseBtn) : new HBox(4, l, field);
        HBox.setHgrow(field, Priority.ALWAYS);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static VBox card(javafx.scene.Node... children) {
        VBox v = new VBox(6, children);
        v.getStyleClass().add("surface-panel");
        return v;
    }

    private static Label sectionTitle(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("section-heading");
        return l;
    }

    private static Label labelMuted(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("empty-state-body");
        l.setWrapText(true);
        return l;
    }

    private static CheckBox checkBox(String text) {
        CheckBox cb = new CheckBox(text);
        cb.getStyleClass().add("studio-checkbox");
        return cb;
    }

    private static Label capPill(String name, boolean enabled) {
        Label l = new Label(name + (enabled ? " ✓" : " ✕"));
        l.getStyleClass().addAll("ext-pill", enabled ? "ext-badge-import" : "ext-badge-neutral");
        return l;
    }
}
