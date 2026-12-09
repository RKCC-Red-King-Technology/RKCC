package rkcc.studio.ui.compiler;

import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.compiler.artifacts.CompilerArtifact;
import rkcc.studio.compiler.artifacts.ExportedAstNode;
import rkcc.studio.compiler.artifacts.ExportedIrArtifact;
import rkcc.studio.compiler.artifacts.ExportedToken;
import rkcc.studio.compiler.capabilities.CompilerCapabilities;
import rkcc.studio.compiler.execution.CompilationResult;
import rkcc.studio.compiler.execution.CompilerService;
import rkcc.studio.compiler.optimization.AssemblyComparison;
import rkcc.studio.services.NotificationService;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Integrated Compiler Explorer pane providing side-by-side Assembly Viewer, Token Viewer, AST Tree,
 * extensible IR/Analysis preview, and verified Build Artifact Explorer. Never generates fake tokens,
 * fake ASTs, or artificial assembly when the selected backend does not emit them.
 */
public final class CompilerExplorerPane extends BorderPane {

    private final CompilerService compilerService;
    private final NotificationService notifications;
    private final Consumer<Path> onOpenFileInEditor;
    private final BiConsumer<String, String> onOpenTextTab;
    private final TriConsumer<Path, Integer, Integer> onNavigateSource;
    private final Runnable onClosePane;

    private final TabPane tabs = new TabPane();
    private final Label buildMetaLabel = new Label("No build yet.");

    // Assembly tab
    private final TextField asmSearchField = new TextField();
    private final TextArea asmArea = new TextArea();
    private final Label asmUnavailableLabel = new Label();
    private String currentAssemblyText = "";
    private Path currentAssemblyFile;

    // Tokens tab
    private final TextField tokenFilterField = new TextField();
    private final ObservableList<ExportedToken> allTokens = FXCollections.observableArrayList();
    private final ObservableList<ExportedToken> filteredTokens = FXCollections.observableArrayList();
    private final TableView<ExportedToken> tokenTable = new TableView<>(filteredTokens);
    private final Label tokenEmptyLabel = new Label();

    // AST tab
    private final TextField astFilterField = new TextField();
    private final TreeView<String> astTree = new TreeView<>();
    private final Label astEmptyLabel = new Label();
    private ExportedAstNode latestAstRoot;

    // IR tab
    private final TextArea irArea = new TextArea();
    private final Label irStatusLabel = new Label();

    // Artifacts tab
    private final ObservableList<CompilerArtifact> artifactsList = FXCollections.observableArrayList();
    private final TableView<CompilerArtifact> artifactsTable = new TableView<>(artifactsList);

    private CompilationResult latestResult;

    @FunctionalInterface
    public interface TriConsumer<A, B, C> {
        void accept(A a, B b, C c);
    }

    public CompilerExplorerPane(
        CompilerService compilerService,
        NotificationService notifications,
        Consumer<Path> onOpenFileInEditor,
        BiConsumer<String, String> onOpenTextTab,
        TriConsumer<Path, Integer, Integer> onNavigateSource,
        Runnable onClosePane
    ) {
        this.compilerService = Objects.requireNonNull(compilerService);
        this.notifications = Objects.requireNonNull(notifications);
        this.onOpenFileInEditor = Objects.requireNonNull(onOpenFileInEditor);
        this.onOpenTextTab = Objects.requireNonNull(onOpenTextTab);
        this.onNavigateSource = Objects.requireNonNull(onNavigateSource);
        this.onClosePane = Objects.requireNonNull(onClosePane);

        getStyleClass().add("compiler-explorer-pane");
        setMinWidth(240);
        setPrefWidth(390);

        HBox header = buildHeader();
        setTop(header);

        tabs.getStyleClass().add("compiler-explorer-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getTabs().addAll(
            buildAssemblyTab(),
            buildTokenTab(),
            buildAstTab(),
            buildIrTab(),
            buildArtifactsTab()
        );
        setCenter(tabs);

        displayUnavailableDefaults(compilerService.activeCapabilities());
    }

    public void updateFromCompilation(CompilationResult result, CompilerCapabilities caps) {
        this.latestResult = result;
        if (result == null) {
            displayUnavailableDefaults(caps);
            return;
        }
        buildMetaLabel.setText(result.providerDisplayName() + " · Build " + shortId(result.buildId())
            + (result.success() ? " (OK)" : " (Failed)"));

        // Assembly
        if (result.assemblyText() != null && !result.assemblyText().isBlank()) {
            this.currentAssemblyText = result.assemblyText();
            this.currentAssemblyFile = result.primaryAssemblyFile();
            renderNumberedAssembly(result.assemblyText(), "");
            asmUnavailableLabel.setVisible(false);
            asmUnavailableLabel.setManaged(false);
        } else {
            this.currentAssemblyText = "";
            this.currentAssemblyFile = null;
            asmArea.clear();
            asmUnavailableLabel.setText(caps != null && !caps.assemblyGeneration()
                ? "Assembly generation unavailable for " + result.providerDisplayName() + "."
                : "No assembly generated for this compilation.");
            asmUnavailableLabel.setVisible(true);
            asmUnavailableLabel.setManaged(true);
        }

        // Tokens
        allTokens.setAll(result.tokens());
        applyTokenFilter();
        tokenEmptyLabel.setText(result.tokens().isEmpty()
            ? (caps != null && caps.tokenExport()
                ? "No exported tokens returned for this input."
                : "Token export unavailable for " + result.providerDisplayName()
                    + ". Waiting on backend `--json` token stream (no duplicate frontend lexer fabricated).")
            : "");
        boolean hasTok = !result.tokens().isEmpty();
        tokenEmptyLabel.setVisible(!hasTok);
        tokenEmptyLabel.setManaged(!hasTok);

        // AST
        this.latestAstRoot = result.astRoot();
        rebuildAstTree();
        astEmptyLabel.setText(latestAstRoot == null
            ? (caps != null && caps.astExport()
                ? "No AST returned for this input."
                : "AST export unavailable for " + result.providerDisplayName()
                    + ". No fabricated AST is displayed.")
            : "");
        astEmptyLabel.setVisible(latestAstRoot == null);
        astEmptyLabel.setManaged(latestAstRoot == null);

        // IR
        List<ExportedIrArtifact> irs = result.irArtifacts();
        if (!irs.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (ExportedIrArtifact ir : irs) {
                sb.append("=== ").append(ir.title()).append(" [").append(ir.formatId()).append("] ===\n")
                    .append(ir.content()).append("\n\n");
            }
            irArea.setText(sb.toString());
            irStatusLabel.setText(irs.size() + " IR / analysis artifact(s) loaded.");
        } else {
            irArea.clear();
            irStatusLabel.setText("IR / CFG / Alias / Points-to exports reserved for future compiler passes.");
        }

        // Artifacts
        artifactsList.setAll(result.artifacts());
    }

    public void showAssemblyDiff(AssemblyComparison comparison) {
        if (comparison == null) {
            notifications.notify(NotificationService.Level.INFO, "No assembly comparison computed yet.");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("; === Assembly Diff Comparison ===\n")
            .append("; Baseline Bytes: ").append(comparison.baselineBytes())
            .append(" | Optimized Bytes: ").append(comparison.optimizedBytes()).append('\n')
            .append("; Baseline Instructions: ").append(comparison.baselineInstructionCount())
            .append(" | Optimized Instructions: ").append(comparison.optimizedInstructionCount()).append('\n')
            .append("; Added lines: ").append(comparison.addedLines())
            .append(" | Removed lines: ").append(comparison.removedLines())
            .append(" | Changed lines (est): ").append(comparison.changedLines()).append('\n')
            .append("; Note: Fewer instructions do not automatically guarantee faster runtime.\n\n");
        for (String line : comparison.diffSummaryLines()) {
            sb.append(line).append('\n');
        }
        onOpenTextTab.accept("Assembly Comparison", sb.toString());
    }

    private HBox buildHeader() {
        Label title = new Label("COMPILER EXPLORER");
        title.getStyleClass().add("sidebar-header-title");
        buildMetaLabel.getStyleClass().add("find-match-label");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button closeBtn = new Button();
        closeBtn.setGraphic(new FontIcon(Codicons.CLOSE));
        closeBtn.getStyleClass().add("icon-action-button");
        closeBtn.setTooltip(new Tooltip("Hide Compiler Explorer (Ctrl+Shift+E)"));
        closeBtn.setOnAction(e -> onClosePane.run());

        VBox labels = new VBox(2, title, buildMetaLabel);
        HBox header = new HBox(8, labels, spacer, closeBtn);
        header.getStyleClass().add("sidebar-header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(8, 12, 8, 12));
        return header;
    }

    private Tab buildAssemblyTab() {
        asmSearchField.setPromptText("Filter/search assembly lines...");
        asmSearchField.getStyleClass().add("studio-input");
        asmSearchField.textProperty().addListener((obs, o, n) ->
            renderNumberedAssembly(currentAssemblyText, n == null ? "" : n));

        Button copyBtn = miniButton("Copy", Codicons.FILES, () -> {
            if (!currentAssemblyText.isEmpty()) {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(currentAssemblyText);
                Clipboard.getSystemClipboard().setContent(cc);
                notifications.notify(NotificationService.Level.INFO, "Copied assembly to clipboard.");
            }
        });
        Button openTabBtn = miniButton("Open Side-by-Side", Codicons.SPLIT_HORIZONTAL, () -> {
            if (currentAssemblyFile != null && Files.isRegularFile(currentAssemblyFile)) {
                onOpenFileInEditor.accept(currentAssemblyFile);
            } else if (!currentAssemblyText.isEmpty()) {
                onOpenTextTab.accept("Generated Assembly.asm", currentAssemblyText);
            } else {
                notifications.notify(NotificationService.Level.WARNING, "No generated assembly available to open.");
            }
        });
        Button exportBtn = miniButton("Save...", Codicons.SAVE_AS, this::exportAssemblyFile);
        Button diffBtn = miniButton("Diff Comparison", Codicons.DIFF, () ->
            showAssemblyDiff(compilerService.latestAssemblyComparison().orElse(null)));

        FlowPane tools = new FlowPane(6, 6, asmSearchField, copyBtn, openTabBtn, exportBtn, diffBtn);
        tools.setPadding(new Insets(6, 8, 6, 8));

        asmArea.setEditable(false);
        asmArea.getStyleClass().add("ext-manifest-code");
        asmUnavailableLabel.getStyleClass().add("empty-state-body");
        asmUnavailableLabel.setWrapText(true);
        asmUnavailableLabel.setPadding(new Insets(6, 10, 6, 10));

        VBox body = new VBox(4, tools, asmUnavailableLabel, asmArea);
        VBox.setVgrow(asmArea, Priority.ALWAYS);
        return new Tab("Assembly", body);
    }

    private Tab buildTokenTab() {
        tokenFilterField.setPromptText("Search tokens by type or lexeme...");
        tokenFilterField.getStyleClass().add("studio-input");
        tokenFilterField.textProperty().addListener((obs, o, n) -> applyTokenFilter());

        Button exportTokensBtn = miniButton("Export JSON", Codicons.EXPORT, this::exportTokensJson);
        FlowPane tools = new FlowPane(6, 6, tokenFilterField, exportTokensBtn);
        tools.setPadding(new Insets(6, 8, 6, 8));

        tokenTable.getStyleClass().add("studio-table");
        TableColumn<ExportedToken, Number> idxCol = new TableColumn<>("#");
        idxCol.setCellValueFactory(c -> new SimpleIntegerProperty(c.getValue().index()));
        idxCol.setPrefWidth(42);
        TableColumn<ExportedToken, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type()));
        typeCol.setPrefWidth(130);
        TableColumn<ExportedToken, String> lexCol = new TableColumn<>("Lexeme");
        lexCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().lexeme()));
        lexCol.setPrefWidth(130);
        TableColumn<ExportedToken, String> posCol = new TableColumn<>("Pos");
        posCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().line() + ":" + c.getValue().column()));
        posCol.setPrefWidth(65);
        tokenTable.getColumns().setAll(idxCol, typeCol, lexCol, posCol);

        tokenTable.setRowFactory(tv -> {
            TableRow<ExportedToken> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() >= 2 && !row.isEmpty() && latestResult != null) {
                    ExportedToken tok = row.getItem();
                    if (tok.line() > 0) {
                        onNavigateSource.accept(latestResult.sourceFile(), tok.line(), tok.column());
                    }
                }
            });
            return row;
        });

        tokenEmptyLabel.getStyleClass().add("empty-state-body");
        tokenEmptyLabel.setWrapText(true);
        tokenEmptyLabel.setPadding(new Insets(6, 10, 6, 10));

        VBox body = new VBox(4, tools, tokenEmptyLabel, tokenTable);
        VBox.setVgrow(tokenTable, Priority.ALWAYS);
        return new Tab("Tokens", body);
    }

    private Tab buildAstTab() {
        astFilterField.setPromptText("Search AST node kind or value...");
        astFilterField.getStyleClass().add("studio-input");
        astFilterField.textProperty().addListener((obs, o, n) -> rebuildAstTree());

        Button expandBtn = miniButton("Expand All", Codicons.EXPAND_ALL, () -> setAllExpanded(astTree.getRoot(), true));
        Button collapseBtn = miniButton("Collapse All", Codicons.COLLAPSE_ALL, () -> setAllExpanded(astTree.getRoot(), false));
        FlowPane tools = new FlowPane(6, 6, astFilterField, expandBtn, collapseBtn);
        tools.setPadding(new Insets(6, 8, 6, 8));

        astTree.getStyleClass().add("studio-tree");
        astEmptyLabel.getStyleClass().add("empty-state-body");
        astEmptyLabel.setWrapText(true);
        astEmptyLabel.setPadding(new Insets(6, 10, 6, 10));

        VBox body = new VBox(4, tools, astEmptyLabel, astTree);
        VBox.setVgrow(astTree, Priority.ALWAYS);
        return new Tab("AST", body);
    }

    private Tab buildIrTab() {
        irStatusLabel.getStyleClass().add("empty-state-body");
        irStatusLabel.setWrapText(true);
        irStatusLabel.setPadding(new Insets(8, 10, 4, 10));
        irArea.setEditable(false);
        irArea.getStyleClass().add("ext-manifest-code");
        VBox body = new VBox(6, irStatusLabel, irArea);
        VBox.setVgrow(irArea, Priority.ALWAYS);
        return new Tab("IR / Analysis", body);
    }

    private Tab buildArtifactsTab() {
        Button openBtn = miniButton("Open Selected", Codicons.GO_TO_FILE, () -> {
            CompilerArtifact sel = artifactsTable.getSelectionModel().getSelectedItem();
            if (sel != null && Files.isRegularFile(sel.path())) {
                onOpenFileInEditor.accept(sel.path());
            }
        });
        Button copyPathBtn = miniButton("Copy Path", Codicons.FILES, () -> {
            CompilerArtifact sel = artifactsTable.getSelectionModel().getSelectedItem();
            if (sel != null) {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(sel.path().toString());
                Clipboard.getSystemClipboard().setContent(cc);
                notifications.notify(NotificationService.Level.INFO, "Copied artifact path.");
            }
        });
        Button revealBtn = miniButton("Reveal", Codicons.FOLDER_OPENED, () -> {
            CompilerArtifact sel = artifactsTable.getSelectionModel().getSelectedItem();
            if (sel != null && sel.path().getParent() != null && Desktop.isDesktopSupported()) {
                try {
                    Desktop.getDesktop().open(sel.path().getParent().toFile());
                } catch (IOException ignored) {
                }
            }
        });
        Button cleanBtn = miniButton("Clean Build", Codicons.TRASH, () -> {
            if (latestResult != null && latestResult.sourceFile() != null) {
                compilerService.cleanBuildAsync(latestResult.sourceFile()).thenAccept(clean ->
                    javafx.application.Platform.runLater(() -> {
                        if (clean.success()) {
                            artifactsList.clear();
                        }
                        notifications.notify(NotificationService.Level.INFO, clean.summary());
                    }));
            }
        });

        FlowPane tools = new FlowPane(6, 6, openBtn, copyPathBtn, revealBtn, cleanBtn);
        tools.setPadding(new Insets(6, 8, 6, 8));

        artifactsTable.getStyleClass().add("studio-table");
        TableColumn<CompilerArtifact, String> nameCol = new TableColumn<>("Artifact");
        nameCol.setCellValueFactory(c -> new SimpleStringProperty(
            c.getValue().fileName() + (c.getValue().stale() ? " [STALE]" : "")));
        nameCol.setPrefWidth(150);
        TableColumn<CompilerArtifact, String> typeCol = new TableColumn<>("Type");
        typeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type().displayName()));
        typeCol.setPrefWidth(145);
        TableColumn<CompilerArtifact, String> sizeCol = new TableColumn<>("Size");
        sizeCol.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().sizeBytes() + " B"));
        sizeCol.setPrefWidth(75);
        artifactsTable.getColumns().setAll(nameCol, typeCol, sizeCol);
        artifactsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        VBox body = new VBox(4, tools, artifactsTable);
        VBox.setVgrow(artifactsTable, Priority.ALWAYS);
        return new Tab("Artifacts", body);
    }

    private void renderNumberedAssembly(String text, String filter) {
        if (text == null || text.isEmpty()) {
            asmArea.clear();
            return;
        }
        String needle = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        StringBuilder sb = new StringBuilder(text.length() + lines.length * 8);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (!needle.isEmpty() && !line.toLowerCase(Locale.ROOT).contains(needle)) {
                continue;
            }
            sb.append(String.format("%4d | %s%n", i + 1, line));
        }
        asmArea.setText(sb.toString());
    }

    private void applyTokenFilter() {
        String needle = tokenFilterField.getText() == null ? "" : tokenFilterField.getText().trim().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) {
            filteredTokens.setAll(allTokens);
            return;
        }
        filteredTokens.setAll(allTokens.stream()
            .filter(t -> t.type().toLowerCase(Locale.ROOT).contains(needle)
                || t.lexeme().toLowerCase(Locale.ROOT).contains(needle))
            .toList());
    }

    private void rebuildAstTree() {
        if (latestAstRoot == null) {
            astTree.setRoot(null);
            return;
        }
        String needle = astFilterField.getText() == null ? "" : astFilterField.getText().trim().toLowerCase(Locale.ROOT);
        TreeItem<String> root = toTreeItem(latestAstRoot, needle);
        if (root != null) {
            root.setExpanded(true);
        }
        astTree.setRoot(root);
    }

    private static TreeItem<String> toTreeItem(ExportedAstNode node, String needle) {
        String label = node.displayLabel();
        List<TreeItem<String>> childItems = node.children().stream()
            .map(c -> toTreeItem(c, needle))
            .filter(Objects::nonNull)
            .toList();
        boolean matchesSelf = needle.isEmpty() || label.toLowerCase(Locale.ROOT).contains(needle);
        if (!matchesSelf && childItems.isEmpty()) {
            return null;
        }
        TreeItem<String> item = new TreeItem<>(label);
        item.getChildren().addAll(childItems);
        item.setExpanded(true);
        return item;
    }

    private static void setAllExpanded(TreeItem<String> item, boolean expanded) {
        if (item == null) {
            return;
        }
        item.setExpanded(expanded);
        for (TreeItem<String> child : item.getChildren()) {
            setAllExpanded(child, expanded);
        }
    }

    private void displayUnavailableDefaults(CompilerCapabilities caps) {
        asmUnavailableLabel.setText(caps != null && !caps.assemblyGeneration()
            ? "Assembly inspection unavailable until an x86-64 RKCC compiler backend is selected."
            : "Compile a supported file to inspect generated x86-64 assembly.");
        asmUnavailableLabel.setVisible(true);
        asmUnavailableLabel.setManaged(true);

        tokenEmptyLabel.setText("Tokens exported by the active compiler appear here after compilation.");
        tokenEmptyLabel.setVisible(true);
        tokenEmptyLabel.setManaged(true);

        astEmptyLabel.setText("AST nodes exported by the active compiler appear here after compilation.");
        astEmptyLabel.setVisible(true);
        astEmptyLabel.setManaged(true);

        irStatusLabel.setText("IR / CFG / Alias / Points-to exports reserved for future compiler passes.");
    }

    private void exportAssemblyFile() {
        if (currentAssemblyText.isEmpty()) {
            notifications.notify(NotificationService.Level.WARNING, "No generated assembly to export.");
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setTitle("Export Generated Assembly");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Assembly (*.asm)", "*.asm"));
        File chosen = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (chosen != null) {
            try {
                Files.writeString(chosen.toPath(), currentAssemblyText, StandardCharsets.UTF_8);
                notifications.notify(NotificationService.Level.SUCCESS, "Exported assembly to " + chosen.getName());
            } catch (IOException ex) {
                notifications.notify(NotificationService.Level.ERROR, "Export failed: " + ex.getMessage());
            }
        }
    }

    private void exportTokensJson() {
        if (allTokens.isEmpty()) {
            notifications.notify(NotificationService.Level.WARNING, "No exported tokens to save.");
            return;
        }
        FileChooser fc = new FileChooser();
        fc.setTitle("Export Tokens JSON");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON (*.json)", "*.json"));
        File chosen = fc.showSaveDialog(getScene() != null ? getScene().getWindow() : null);
        if (chosen != null) {
            try {
                var mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                    .enable(com.fasterxml.jackson.databind.SerializationFeature.INDENT_OUTPUT);
                Files.writeString(chosen.toPath(), mapper.writeValueAsString(allTokens), StandardCharsets.UTF_8);
                notifications.notify(NotificationService.Level.SUCCESS, "Exported tokens to " + chosen.getName());
            } catch (IOException ex) {
                notifications.notify(NotificationService.Level.ERROR, "Export failed: " + ex.getMessage());
            }
        }
    }

    private static Button miniButton(String label, Codicons icon, Runnable action) {
        Button b = new Button(label);
        b.setGraphic(new FontIcon(icon));
        b.getStyleClass().add("secondary-button");
        b.setMnemonicParsing(false);
        b.setOnAction(e -> action.run());
        return b;
    }

    private static String shortId(String id) {
        return id != null && id.length() > 8 ? id.substring(0, 8) : (id == null ? "" : id);
    }
}
