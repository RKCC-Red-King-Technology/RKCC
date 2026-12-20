package rkcc.studio.ui.layout;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TreeCell;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.List;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.search.WorkspaceSearchService;
import rkcc.studio.ui.components.FileIconProvider;
import rkcc.studio.workspace.WorkspaceManager;
import rkcc.studio.workspace.WorkspaceModel;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Background multi-file workspace search sidebar pane (Ctrl+Shift+F).
 */
public final class WorkspaceSearchPane extends VBox {

    @FunctionalInterface
    public interface MatchOpenHandler {
        void openMatch(Path file, int oneBasedLine, int oneBasedColumn, int matchLength);
    }

    private sealed interface SearchNode permits FileGroupNode, LineMatchNode {
    }

    private record FileGroupNode(Path file, String relativePath, int count) implements SearchNode {
    }

    private record LineMatchNode(Path file, WorkspaceSearchService.LineMatch match) implements SearchNode {
    }

    private final WorkspaceSearchService searchService;
    private final WorkspaceManager workspaceManager;
    private final MatchOpenHandler onOpenMatch;

    private final TextField queryField = new TextField();
    private final ToggleButton caseToggle = new ToggleButton("Aa");
    private final ToggleButton wordToggle = new ToggleButton("ab");
    private final ToggleButton regexToggle = new ToggleButton(".*");
    private final TextField includeField = new TextField();
    private final TextField excludeField = new TextField();
    private final Button searchButton = new Button("Search");
    private final Button cancelButton = new Button("Cancel");
    private final ProgressBar progressBar = new ProgressBar(0);
    private final Label statusLabel = new Label("Enter text to search across workspace files.");
    private final TreeView<SearchNode> resultsTree = new TreeView<>();
    private final TextField replaceField = new TextField();
    private final Button replaceSelectedButton = new Button("Replace Selected");
    private final Button replaceAllButton = new Button("Replace All");

    private final Set<WorkspaceSearchService.MatchTarget> selectedMatches = new LinkedHashSet<>();
    private WorkspaceSearchService.OpenBufferAdapter openBufferAdapter;
    private AtomicBoolean activeCancellation;
    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(350));


    public WorkspaceSearchPane(
        WorkspaceSearchService searchService,
        WorkspaceManager workspaceManager,
        MatchOpenHandler onOpenMatch
    ) {
        this.searchService = Objects.requireNonNull(searchService, "searchService must not be null");
        this.workspaceManager = Objects.requireNonNull(workspaceManager, "workspaceManager must not be null");
        this.onOpenMatch = Objects.requireNonNull(onOpenMatch, "onOpenMatch must not be null");

        setSpacing(8);

        queryField.setPromptText("Search across workspace...");
        queryField.getStyleClass().add("studio-input");
        HBox.setHgrow(queryField, Priority.ALWAYS);

        caseToggle.getStyleClass().add("text-toggle-button");
        caseToggle.setTooltip(new Tooltip("Match Case"));
        wordToggle.getStyleClass().add("text-toggle-button");
        wordToggle.setTooltip(new Tooltip("Match Whole Word"));
        regexToggle.getStyleClass().add("text-toggle-button");
        regexToggle.setTooltip(new Tooltip("Use Regular Expression"));

        HBox queryRow = new HBox(4, queryField, caseToggle, wordToggle, regexToggle);
        queryRow.setAlignment(Pos.CENTER_LEFT);

        includeField.setPromptText("files to include (e.g. *.java, *.py)");
        includeField.getStyleClass().add("studio-input");

        excludeField.setPromptText("files to exclude (e.g. *.class, build)");
        excludeField.getStyleClass().add("studio-input");

        searchButton.getStyleClass().add("primary-button");
        searchButton.setOnAction(e -> startSearch());

        cancelButton.getStyleClass().add("header-action-button");
        cancelButton.setDisable(true);
        cancelButton.setOnAction(e -> cancelActiveSearch());

        replaceField.setPromptText("Replace with...");
        replaceField.getStyleClass().add("studio-input");
        replaceField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                confirmAndReplace(false);
                e.consume();
            }
        });

        replaceSelectedButton.getStyleClass().add("header-action-button");
        replaceSelectedButton.setDisable(true);
        replaceSelectedButton.setOnAction(e -> confirmAndReplace(false));

        replaceAllButton.getStyleClass().add("primary-button");
        replaceAllButton.setDisable(true);
        replaceAllButton.setOnAction(e -> confirmAndReplace(true));

       HBox searchRow = new HBox(6, searchButton, cancelButton);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        HBox replaceRow = new HBox(6, replaceSelectedButton, replaceAllButton);
        replaceRow.setAlignment(Pos.CENTER_LEFT);

        for (Button b : List.of(searchButton, cancelButton, replaceSelectedButton, replaceAllButton)) {
            b.setMinWidth(Region.USE_PREF_SIZE);
        }

        progressBar.setMaxWidth(Double.MAX_VALUE);
        progressBar.setVisible(false);
        progressBar.setManaged(false);

        statusLabel.getStyleClass().add("empty-state-body");
        statusLabel.setWrapText(true);

        resultsTree.setShowRoot(false);
        resultsTree.getStyleClass().add("explorer-tree");
        resultsTree.setCellFactory(tv -> new SearchResultCell());
        VBox.setVgrow(resultsTree, Priority.ALWAYS);

        resultsTree.setOnMouseClicked(e -> {
            if (e.getClickCount() == 1 || e.getClickCount() == 2) {
                openSelectedMatch();
            }
        });
        resultsTree.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                openSelectedMatch();
                e.consume();
            }
        });

        queryField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                startSearch();
                e.consume();
            }
        });
        searchDebounce.setOnFinished(e -> startSearch());
        queryField.textProperty().addListener((obs, o, n) -> scheduleSearch());
        caseToggle.selectedProperty().addListener((obs, o, n) -> scheduleSearch());
        wordToggle.selectedProperty().addListener((obs, o, n) -> scheduleSearch());
        regexToggle.selectedProperty().addListener((obs, o, n) -> scheduleSearch());

        getChildren().addAll(
            queryRow,
            replaceField,
            includeField,
            excludeField,
            searchRow,
            replaceRow,
            progressBar,
            statusLabel,
            resultsTree
        );
    }

    public void focusSearchInput() {
        Platform.runLater(() -> {
            queryField.requestFocus();
            queryField.selectAll();
        });
    }

    public void startSearch() {
        searchDebounce.stop();
        WorkspaceModel workspace = workspaceManager.currentWorkspace();
        if (workspace.isEmpty()) {
            statusLabel.setText("Open a workspace folder before searching across files.");
            invalidateActiveSearch();
            return;
        }
        String query = queryField.getText();
        if (query == null || query.isEmpty()) {
            statusLabel.setText("Enter a search query.");
            resultsTree.setRoot(null);
            selectedMatches.clear();
            updateReplaceButtonStates();
            return;
        }

        var options = new WorkspaceSearchService.SearchOptions(
            query,
            caseToggle.isSelected(),
            wordToggle.isSelected(),
            regexToggle.isSelected(),
            includeField.getText(),
            excludeField.getText()
        );

        try {
            searchService.compilePattern(options);
        } catch (IllegalArgumentException ex) {
            statusLabel.setText(ex.getMessage());
            resultsTree.setRoot(null);
            return;
        }

        cancelActiveSearch();
        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        activeCancellation = cancelFlag;

        searchButton.setDisable(true);
        cancelButton.setDisable(false);
        progressBar.setProgress(0);
        progressBar.setVisible(true);
        progressBar.setManaged(true);
        statusLabel.setText("Searching workspace...");

        CompletableFuture
            .supplyAsync(() -> searchService.search(
                workspace,
                options,
                openBufferAdapter,
                cancelFlag,
                progress -> Platform.runLater(() -> {
                if (activeCancellation == cancelFlag) {
                    progressBar.setProgress(progress);
                }
            }) ))
            .thenAccept(report -> Platform.runLater(() -> applyReport(report, cancelFlag)))
            .exceptionally(ex -> {
                Platform.runLater(() -> {
                    if (activeCancellation == cancelFlag) {
                        searchButton.setDisable(false);
                        cancelButton.setDisable(true);
                        progressBar.setVisible(false);
                        progressBar.setManaged(false);
                        statusLabel.setText("Search failed: " + ex.getMessage());
                    }
                });
                return null;
            });
    }

    public void cancelActiveSearch() {
        if (activeCancellation != null) {
            activeCancellation.set(true);
        }
    }

    private void applyReport(WorkspaceSearchService.SearchReport report, AtomicBoolean flag) {
        if (activeCancellation != flag) {
            return;
        }
        searchButton.setDisable(false);
        cancelButton.setDisable(true);
        progressBar.setVisible(false);
        progressBar.setManaged(false);

        if (report.cancelled()) {
            statusLabel.setText("Search cancelled (" + report.totalMatchCount() + " matches found before stop).");
        } else if (report.totalMatchCount() == 0) {
            statusLabel.setText("No matches across " + report.filesSearched() + " searched file(s).");
        } else {
            String suffix = report.truncated() ? " (limit reached)" : "";
            statusLabel.setText(
                report.totalMatchCount() + " result(s) in " + report.fileResults().size() + " file(s)" + suffix);
        }

        selectedMatches.clear();
        TreeItem<SearchNode> root = new TreeItem<>();
        for (var fileResult : report.fileResults()) {
            TreeItem<SearchNode> fileItem = new TreeItem<>(
                new FileGroupNode(fileResult.file(), fileResult.relativePath(), fileResult.matches().size()));
            fileItem.setExpanded(true);
            for (var match : fileResult.matches()) {
                var target = new WorkspaceSearchService.MatchTarget(
                    fileResult.file(), match.lineNumber(), match.column(), match.matchLength());
                 selectedMatches.add(target);
                fileItem.getChildren().add(new TreeItem<>(new LineMatchNode(fileResult.file(), match)));
            }
            root.getChildren().add(fileItem);
        }
        resultsTree.setRoot(root);
        updateReplaceButtonStates();
    }

    private void updateReplaceButtonStates() {
        boolean hasAnyMatches = !selectedMatches.isEmpty()
            || (resultsTree.getRoot() != null && !resultsTree.getRoot().getChildren().isEmpty());
        replaceAllButton.setDisable(!hasAnyMatches);
        replaceSelectedButton.setDisable(selectedMatches.isEmpty());
    }

    private void confirmAndReplace(boolean replaceAll) {
        WorkspaceModel workspace = workspaceManager.currentWorkspace();
        String query = queryField.getText();
        if (workspace.isEmpty() || query == null || query.isEmpty()) {
            return;
        }

        int targetCount = replaceAll ? countTotalMatchesInTree() : selectedMatches.size();
        if (!replaceAll && targetCount == 0) {
            statusLabel.setText("Select at least one match to replace.");
            return;
        }

        String replacement = replaceField.getText() != null ? replaceField.getText() : "";
        String scopeText = replaceAll ? "All matches in workspace" : "Selected matches only";

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Confirm Replace in Files");
        alert.setHeaderText("Replace " + targetCount + " occurrence(s)?");
        alert.setContentText(
            "Scope: " + scopeText + "\n"
                + "Find: " + query + "\n"
                + "Replace with: " + replacement
        );

        Optional<ButtonType> choice = alert.showAndWait();
        if (choice.isEmpty() || choice.get() != ButtonType.OK) {
            return;
        }

        var searchOptions = new WorkspaceSearchService.SearchOptions(
            query,
            caseToggle.isSelected(),
            wordToggle.isSelected(),
            regexToggle.isSelected(),
            includeField.getText(),
            excludeField.getText()
        );
        var replaceOptions = new WorkspaceSearchService.ReplaceOptions(
            searchOptions,
            replacement,
            replaceAll,
            replaceAll ? Set.of() : Set.copyOf(selectedMatches)
        );

        replaceSelectedButton.setDisable(true);
        replaceAllButton.setDisable(true);
        statusLabel.setText("Replacing across workspace...");

        CompletableFuture
            .supplyAsync(() -> searchService.replaceInFiles(
                workspace,
                replaceOptions,
                openBufferAdapter,
                new AtomicBoolean(false)
            ))
            .thenAccept(report -> Platform.runLater(() -> {
                String errorNote = report.errors().isEmpty()
                    ? ""
                    : " Errors: " + report.errors().size();
                statusLabel.setText(
                    "Replaced " + report.replacementsApplied() + " occurrence(s) in "
                        + report.filesModified() + " file(s) ("
                        + report.openBuffersUpdated() + " open buffer(s), "
                        + report.filesWrittenToDisk() + " written to disk)." + errorNote
                );
                startSearch();
            }))
            .exceptionally(ex -> {
                Platform.runLater(() -> {
                    updateReplaceButtonStates();
                    statusLabel.setText("Replace failed: " + ex.getMessage());
                });
                return null;
            });
    }

    private int countTotalMatchesInTree() {
        TreeItem<SearchNode> root = resultsTree.getRoot();
        if (root == null) {
            return 0;
        }
        int total = 0;
        for (TreeItem<SearchNode> fileItem : root.getChildren()) {
            total += fileItem.getChildren().size();
        }
        return total;
    }

    private void openSelectedMatch() {
        TreeItem<SearchNode> selected = resultsTree.getSelectionModel().getSelectedItem();
        if (selected == null || selected.getValue() == null) {
            return;
        }
        if (selected.getValue() instanceof LineMatchNode lineMatch) {
            onOpenMatch.openMatch(
                lineMatch.file(),
                lineMatch.match().lineNumber(),
                lineMatch.match().column(),
                lineMatch.match().matchLength()
            );
        }
    }

    private final class SearchResultCell extends TreeCell<SearchNode> {
        @Override
        protected void updateItem(SearchNode item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            if (item instanceof FileGroupNode group) {
                Label pathLabel = new Label(group.relativePath());
                pathLabel.getStyleClass().add("action-row-title");
                Region spacer = new Region();
                HBox.setHgrow(spacer, Priority.ALWAYS);
                Label countBadge = new Label(String.valueOf(group.count()));
                countBadge.getStyleClass().add("shortcut-badge");
                HBox box = new HBox(6, FileIconProvider.forFilePath(group.file()), pathLabel, spacer, countBadge);
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
            } else if (item instanceof LineMatchNode line) {

                var target = new WorkspaceSearchService.MatchTarget(
                    line.file(), line.match().lineNumber(), line.match().column(), line.match().matchLength());
                CheckBox checkBox = new CheckBox();
                checkBox.setSelected(selectedMatches.contains(target));
                checkBox.setOnAction(e -> {
                    if (checkBox.isSelected()) {
                        selectedMatches.add(target);
                    } else {
                        selectedMatches.remove(target);
                    }
                    updateReplaceButtonStates();
                    e.consume();
                });

                Label ln = new Label(line.match().lineNumber() + ":");
                ln.getStyleClass().add("command-category-label");
                Label preview = new Label(line.match().linePreview());
                preview.getStyleClass().add("recent-entry-path");
                HBox box = new HBox(6, checkBox, new FontIcon(Codicons.SEARCH), ln, preview);
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
            }
        }
    }

    public void setOpenBufferAdapter(WorkspaceSearchService.OpenBufferAdapter openBufferAdapter) {
        this.openBufferAdapter = openBufferAdapter;
    }

    public void focusReplaceInput() {
        Platform.runLater(() -> {
            replaceField.requestFocus();
            replaceField.selectAll();
        });
    }
    private void scheduleSearch() {
    String q = queryField.getText();
    if (q == null || q.length() < 2) {
        searchDebounce.stop();
        invalidateActiveSearch();
        if (q == null || q.isEmpty()) {
            statusLabel.setText("Enter text to search across workspace files.");
        }
        return;
    }
    if (workspaceManager.currentWorkspace().isEmpty()) {
        return;
    }
    searchDebounce.playFromStart();
}

    /** Cancels the running search and makes sure its results can never be applied. */
    private void invalidateActiveSearch() {
        cancelActiveSearch();
        activeCancellation = null;
        searchButton.setDisable(false);
        cancelButton.setDisable(true);
        progressBar.setVisible(false);
        progressBar.setManaged(false);
        resultsTree.setRoot(null);
        selectedMatches.clear();
        updateReplaceButtonStates();
    }
}
