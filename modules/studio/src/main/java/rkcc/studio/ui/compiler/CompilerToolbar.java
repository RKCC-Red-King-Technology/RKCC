package rkcc.studio.ui.compiler;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.util.StringConverter;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.commands.StudioCommands;
import rkcc.studio.compiler.capabilities.CompilationState;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.execution.CompilerService;
import rkcc.studio.compiler.provider.CompilerProvider;

import java.util.Objects;

/**
 * Capability-driven Midnight Violet compiler toolbar integrating directly below the top bar.
 * Every control delegates cleanly through {@link CommandRegistry} / {@link CompilerService},
 * disables unavailable acceleration/optimization actions honestly with explanations, and adapts
 * cleanly across narrow and wide windows via {@link FlowPane}.
 */
public final class CompilerToolbar extends FlowPane {

    private final CompilerService compilerService;
    private final CommandRegistry commands;

    private final Button compileBtn = actionButton("Compile", Codicons.PLAY_CIRCLE, "Compile active Java file (Ctrl+Shift+B)", true);
    private final Button runBtn = actionButton("Run", Codicons.DEBUG_START, "Execute verified build artifact (Ctrl+Shift+U)", false);
    private final Button compileRunBtn = actionButton("Compile & Run", Codicons.RUN_ALL, "Compile and run active file (F6)", false);
    private final Button stopBtn = actionButton("Stop", Codicons.DEBUG_STOP, "Stop running compiler or program process (Shift+F6)", false);
    private final Button cleanBtn = actionButton("Clean", Codicons.TRASH, "Clean isolated build artifacts", false);
    private final Button rebuildBtn = actionButton("Rebuild", Codicons.REFRESH, "Clean build artifacts and recompile", false);
    private final Button accelerateBtn = actionButton("Accelerate", Codicons.ROCKET, "Invoke capability-gated accelerated compilation", false);
    private final Button optimizeBtn = actionButton("Optimize", Codicons.SYMBOL_EVENT, "Invoke capability-gated compiler optimization", false);
    private final Button benchmarkBtn = actionButton("Benchmark", Codicons.DASHBOARD, "Run repeatable compilation/runtime benchmark (Ctrl+F9)", false);
    private final Button explorerBtn = actionButton("Explorer", Codicons.OUTPUT, "Toggle Compiler Explorer panel (Ctrl+Shift+E)", false);
    private final Button settingsBtn = actionButton("Settings", Codicons.SETTINGS_GEAR, "Open Compiler Tools & Configuration", false);

    private final ComboBox<CompilerProvider> providerCombo = new ComboBox<>();
    private final ComboBox<TargetPlatform> targetCombo = new ComboBox<>();
    private final Label statePill = new Label("Idle");

    private boolean hasActiveSource;
    private boolean updatingCombos;

    public CompilerToolbar(CompilerService compilerService, CommandRegistry commands) {
        this.compilerService = Objects.requireNonNull(compilerService, "compilerService must not be null");
        this.commands = Objects.requireNonNull(commands, "commands must not be null");

        getStyleClass().add("compiler-toolbar");
        setHgap(4);
        setVgap(5);
        setPadding(new Insets(5, 10, 5, 10));
        setAlignment(Pos.CENTER_LEFT);

        compileBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_COMPILE));
        runBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_RUN));
        compileRunBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_COMPILE_AND_RUN));
        stopBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_STOP));
        cleanBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_CLEAN));
        rebuildBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_REBUILD));
        accelerateBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_ACCELERATE));
        optimizeBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_OPTIMIZE));
        benchmarkBtn.setOnAction(e -> commands.execute(StudioCommands.COMPILER_BENCHMARK));
        explorerBtn.setOnAction(e -> commands.execute(StudioCommands.TOGGLE_COMPILER_EXPLORER));
        settingsBtn.setOnAction(e -> commands.execute(StudioCommands.VIEW_COMPILER_TOOLS));

        configureCombos();

        statePill.getStyleClass().addAll("ext-pill", "ext-badge-neutral");
        statePill.setMinWidth(Region.USE_PREF_SIZE);

        HBox spacer = new HBox();
        spacer.setPrefWidth(6);
        HBox.setHgrow(spacer, Priority.SOMETIMES);

        getChildren().addAll(
            compileBtn, runBtn, compileRunBtn, stopBtn,
            separator(), cleanBtn, rebuildBtn,
            separator(), accelerateBtn, optimizeBtn, benchmarkBtn,
            separator(), providerCombo, targetCombo, explorerBtn, settingsBtn,
            statePill
        );

        compilerService.stateProperty().addListener((obs, o, state) ->
            Platform.runLater(this::refreshStates));
        refreshStates();
    }

    public void setHasActiveSource(boolean hasActiveSource) {
        this.hasActiveSource = hasActiveSource;
        refreshStates();
    }

    public void refreshStates() {
        CompilationState state = compilerService.state();
        boolean busy = state != null && state.isBusy();
        CompilerCapabilities caps = compilerService.activeCapabilities();
        var latestOpt = compilerService.latestCompilation();
        boolean hasRunnable = latestOpt.flatMap(r -> r.findRunnableArtifact()).isPresent();

        compileBtn.setDisable(busy || !hasActiveSource || caps == null || !caps.available());
        runBtn.setDisable(busy || !hasRunnable);
        compileRunBtn.setDisable(busy || !hasActiveSource || caps == null || !caps.available() || !caps.programExecution());
        stopBtn.setDisable(!busy);
        cleanBtn.setDisable(busy);
        rebuildBtn.setDisable(busy || !hasActiveSource || caps == null || !caps.available());
        benchmarkBtn.setDisable(busy || !hasActiveSource || caps == null || !caps.available());

        boolean accelSupported = caps != null && caps.available() && caps.acceleration().supported();
        accelerateBtn.setDisable(busy || !hasActiveSource || !accelSupported);
        accelerateBtn.setTooltip(new Tooltip(
            accelSupported
                ? "Run accelerated compilation using backend flags"
                : (caps != null && !caps.acceleration().unavailableReason().isEmpty()
                    ? caps.acceleration().unavailableReason()
                    : "Acceleration unavailable for selected backend.")
        ));

        boolean optSupported = caps != null && caps.available() && caps.optimization().supported();
        optimizeBtn.setDisable(busy || !hasActiveSource || !optSupported);
        optimizeBtn.setTooltip(new Tooltip(
            optSupported
                ? "Run compiler optimization passes"
                : (caps != null && !caps.optimization().unavailableReason().isEmpty()
                    ? caps.optimization().unavailableReason()
                    : "Optimization unavailable for selected backend.")
        ));

        if (!capsAvailableOrNull(caps)) {
            compileBtn.setTooltip(new Tooltip(
                caps != null ? caps.unavailableReason() : "Configure active compiler in Compiler Tools."));
        } else {
            compileBtn.setTooltip(new Tooltip("Compile active file (Ctrl+Shift+B)"));
        }

        if (!hasRunnable && caps != null && !caps.programExecution()) {
            compileRunBtn.setTooltip(new Tooltip(
                "Target/backend requires external assembly & linking ("
                    + (caps.warnings().isEmpty() ? "execution unavailable locally" : caps.warnings().get(0)) + ")."));
        } else {
            compileRunBtn.setTooltip(new Tooltip("Compile and execute program (F6)"));
        }

        syncCombos();
        updateStatePill(state);
    }

    private void configureCombos() {
        providerCombo.getStyleClass().add("studio-combo");
        providerCombo.setMaxWidth(175);
        providerCombo.setItems(FXCollections.observableArrayList(compilerService.providerRegistry().all()));
        providerCombo.setConverter(new StringConverter<>() {
            @Override
            public String toString(CompilerProvider p) {
                return p == null ? "" : p.displayName();
            }

            @Override
            public CompilerProvider fromString(String s) {
                return null;
            }
        });
        providerCombo.setTooltip(new Tooltip("Select active compiler backend"));
        providerCombo.setOnAction(e -> {
            if (updatingCombos) {
                return;
            }
            CompilerProvider chosen = providerCombo.getValue();
            if (chosen != null) {
                TargetPlatform nextTarget = "standard-java".equals(chosen.id())
                    ? TargetPlatform.JVM_BYTECODE
                    : TargetPlatform.LINUX_X86_64;
                var next = compilerService.configuration().withProviderAndTarget(chosen.id(), nextTarget);
                compilerService.updateConfiguration(next, true, false);
                refreshStates();
            }
        });

        targetCombo.getStyleClass().add("studio-combo");
        targetCombo.setItems(FXCollections.observableArrayList(TargetPlatform.values()));
        targetCombo.setTooltip(new Tooltip("Select compilation target architecture"));
        targetCombo.setOnAction(e -> {
            if (updatingCombos) {
                return;
            }
            TargetPlatform chosen = targetCombo.getValue();
            if (chosen != null) {
                var next = compilerService.configuration()
                    .withProviderAndTarget(compilerService.configuration().activeProviderId(), chosen);
                compilerService.updateConfiguration(next, true, false);
                refreshStates();
            }
        });
    }

    private void syncCombos() {
        updatingCombos = true;
        try {
            var cfg = compilerService.configuration();
            compilerService.providerRegistry().find(cfg.activeProviderId())
                .ifPresent(providerCombo::setValue);
            CompilerCapabilities caps = compilerService.activeCapabilities();
            if (caps != null && !caps.supportedTargets().isEmpty()) {
                targetCombo.setItems(FXCollections.observableArrayList(caps.supportedTargets()));
                TargetPlatform current = caps.supportedTargets().contains(cfg.targetPlatform())
                    ? cfg.targetPlatform()
                    : caps.supportedTargets().iterator().next();
                targetCombo.setValue(current);
            } else {
                targetCombo.setItems(FXCollections.observableArrayList(TargetPlatform.values()));
                targetCombo.setValue(cfg.targetPlatform());
            }
        } finally {
            updatingCombos = false;
        }
    }

    private void updateStatePill(CompilationState state) {
        CompilationState st = state != null ? state : CompilationState.IDLE;
        statePill.setText(st.displayLabel());
        statePill.getStyleClass().removeAll(
            "ext-badge-import", "ext-badge-host", "ext-badge-invalid", "ext-badge-manifest", "ext-badge-neutral");
        switch (st) {
            case COMPLETED -> statePill.getStyleClass().add("ext-badge-import");
            case COMPILING, ASSEMBLING, LINKING, RUNNING, BENCHMARKING, VALIDATING ->
                statePill.getStyleClass().add("ext-badge-manifest");
            case FAILED -> statePill.getStyleClass().add("ext-badge-invalid");
            case CANCELLED -> statePill.getStyleClass().add("ext-badge-host");
            case IDLE -> statePill.getStyleClass().add("ext-badge-neutral");
        }
    }

    private static boolean capsAvailableOrNull(CompilerCapabilities caps) {
        return caps != null && caps.available();
    }

    private static Button actionButton(String text, Codicons icon, String tooltip, boolean primary) {
        Button btn = new Button(text);
        btn.setGraphic(new FontIcon(icon));
        btn.getStyleClass().add(primary ? "primary-button" : "secondary-button");
        btn.setTooltip(new Tooltip(tooltip));
        btn.setMnemonicParsing(false);
        btn.setMinWidth(Region.USE_PREF_SIZE);
        return btn;
    }

    private static Region separator() {
        Region sep = new Region();
        sep.getStyleClass().add("status-separator");
        return sep;
    }
}
