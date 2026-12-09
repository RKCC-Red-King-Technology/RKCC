package rkcc.studio.ui.layout;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.services.NotificationService;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Resizable, collapsible bottom developer dock with Problems, Output, Terminal, and Debug Console.
 */
public final class DeveloperDock extends VBox {

    public enum DockTab {
        PROBLEMS("Problems"),
        OUTPUT("Output"),
        TERMINAL("Command Console"),
        DEBUG_CONSOLE("Compiler Output"),
        PERFORMANCE("Performance"),
        BENCHMARKS("Benchmarks");

        private final String label;

        DockTab(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final NotificationService notificationService;
    private final Runnable onClose;
    private final Map<DockTab, Button> tabButtons = new EnumMap<>(DockTab.class);
    private final StackPane contentStack = new StackPane();
    private final ListView<String> outputList = new ListView<>();
    private final Button clearOutputButton = new Button("Clear");
    private rkcc.studio.ui.compiler.DeveloperDockCompilerTabs compilerTabs;
    private DockTab activeTab = DockTab.OUTPUT;

    public DeveloperDock(NotificationService notificationService, Runnable onClose) {
        this.notificationService = Objects.requireNonNull(
            notificationService, "notificationService must not be null");
        this.onClose = Objects.requireNonNull(onClose, "onClose must not be null");

        getStyleClass().add("developer-dock");
        setMinHeight(120);
        setPrefHeight(185);

        HBox header = new HBox(4);
        header.getStyleClass().add("dock-header");
        header.setAlignment(Pos.CENTER_LEFT);

        for (DockTab tab : DockTab.values()) {
            Button btn = new Button(tab.label());
            btn.getStyleClass().add("dock-tab-button");
            btn.setOnAction(e -> selectTab(tab));
            tabButtons.put(tab, btn);
            header.getChildren().add(btn);
        }

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        clearOutputButton.getStyleClass().add("subtle-link-button");
        clearOutputButton.setOnAction(e -> notificationService.clearLog());

        Button closeBtn = new Button();
        closeBtn.setGraphic(new FontIcon(Codicons.CLOSE));
        closeBtn.getStyleClass().add("icon-action-button");
        closeBtn.setTooltip(new Tooltip("Hide Developer Dock (Ctrl+J)"));
        closeBtn.setOnAction(e -> this.onClose.run());

        header.getChildren().addAll(spacer, clearOutputButton, closeBtn);

        outputList.setItems(notificationService.outputLog());
        outputList.getStyleClass().add("dock-output-list");

        VBox.setVgrow(contentStack, Priority.ALWAYS);
        getChildren().addAll(header, contentStack);

        selectTab(DockTab.OUTPUT);
    }

    public void attachCompilerTabs(rkcc.studio.ui.compiler.DeveloperDockCompilerTabs compilerTabs) {
        this.compilerTabs = compilerTabs;
        selectTab(activeTab);
    }

    public void selectTab(DockTab tab) {
        this.activeTab = Objects.requireNonNull(tab, "tab must not be null");
        for (var entry : tabButtons.entrySet()) {
            Button btn = entry.getValue();
            btn.getStyleClass().remove("dock-tab-button-active");
            if (entry.getKey() == activeTab) {
                btn.getStyleClass().add("dock-tab-button-active");
            }
        }
        boolean isOutput = activeTab == DockTab.OUTPUT;
        clearOutputButton.setVisible(isOutput);
        clearOutputButton.setManaged(isOutput);

        contentStack.getChildren().setAll(switch (activeTab) {
            case OUTPUT -> outputList;
            case PROBLEMS -> compilerTabs != null ? compilerTabs.problemsView() : buildPendingPanel(
                "No Problems Reported",
                "Compile a source file to inspect structured compiler diagnostics."
            );
            case TERMINAL -> compilerTabs != null ? compilerTabs.commandConsoleView() : buildPendingPanel(
                "Basic Command Console",
                "Non-PTY process runner awaits compiler service binding; full PTY remains planned for M10."
            );
            case DEBUG_CONSOLE -> compilerTabs != null ? compilerTabs.compilerOutputView() : buildPendingPanel(
                "Compiler Output",
                "Structured compiler, assembly, linking, and program execution logs appear here."
            );
            case PERFORMANCE -> compilerTabs != null ? compilerTabs.performanceView() : buildPendingPanel(
                "Performance Dashboard",
                "Actual compiler durations, backend stage timings, and cache metrics appear here."
            );
            case BENCHMARKS -> compilerTabs != null ? compilerTabs.benchmarksView() : buildPendingPanel(
                "Benchmark Results",
                "Repeatable benchmark statistics and CSV/JSON exports appear here."
            );
        });
    }

    private static VBox buildPendingPanel(String heading, String description) {
        Label title = new Label(heading);
        title.getStyleClass().add("empty-state-title");
        Label desc = new Label(description);
        desc.getStyleClass().add("empty-state-body");
        desc.setWrapText(true);
        VBox box = new VBox(6, title, desc);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPadding(new javafx.geometry.Insets(14, 18, 14, 18));
        return box;
    }
}
