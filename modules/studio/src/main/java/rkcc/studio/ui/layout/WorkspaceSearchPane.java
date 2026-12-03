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

    private AtomicBoolean activeCancellation;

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

        Label replacePending = new Label("Workspace Replace: Pending (safe preview planned)");
        replacePending.getStyleClass().add("find-match-label");

        HBox actionRow = new HBox(6, searchButton, cancelButton);
        actionRow.setAlignment(Pos.CENTER_LEFT);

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

        getChildren().addAll(
            queryRow,
            includeField,
            excludeField,
            actionRow,
            progressBar,
            statusLabel,
            resultsTree,
            replacePending
        );
    }

    public void focusSearchInput() {
        Platform.runLater(() -> {
            queryField.requestFocus();
            queryField.selectAll();
        });
    }

    public void startSearch() {
        WorkspaceModel workspace = workspaceManager.currentWorkspace();
        if (workspace.isEmpty()) {
            statusLabel.setText("Open a workspace folder before searching across files.");
            resultsTree.setRoot(null);
            return;
        }
        String query = queryField.getText();
        if (query == null || query.isEmpty()) {
            statusLabel.setText("Enter a search query.");
            resultsTree.setRoot(null);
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
                cancelFlag,
                progress -> Platform.runLater(() -> progressBar.setProgress(progress))
            ))
            .thenAccept(report -> Platform.runLater(() -> applyReport(report, cancelFlag)));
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

        TreeItem<SearchNode> root = new TreeItem<>();
        for (var fileResult : report.fileResults()) {
            TreeItem<SearchNode> fileItem = new TreeItem<>(
                new FileGroupNode(fileResult.file(), fileResult.relativePath(), fileResult.matches().size()));
            fileItem.setExpanded(true);
            for (var match : fileResult.matches()) {
                fileItem.getChildren().add(new TreeItem<>(new LineMatchNode(fileResult.file(), match)));
            }
            root.getChildren().add(fileItem);
        }
        resultsTree.setRoot(root);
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

    private static final class SearchResultCell extends TreeCell<SearchNode> {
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
                Label ln = new Label(line.match().lineNumber() + ":");
                ln.getStyleClass().add("command-category-label");
                Label preview = new Label(line.match().linePreview());
                preview.getStyleClass().add("recent-entry-path");
                HBox box = new HBox(6, new FontIcon(Codicons.SEARCH), ln, preview);
                box.setAlignment(Pos.CENTER_LEFT);
                setGraphic(box);
            }
        }
    }
}
