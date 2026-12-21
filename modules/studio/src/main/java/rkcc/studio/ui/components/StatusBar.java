package rkcc.studio.ui.components;

import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.editor.DocumentModel;
import javafx.scene.Node;
import javafx.scene.control.ProgressBar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Dynamic IDE status bar displaying real active document state, cursor position, selection count,
 * line/character totals, encoding, line ending, language mode, and theme.
 */
public final class StatusBar extends HBox {

    public enum StatusLevel {
        READY,
        WARNING,
        ERROR
    }

    private final Circle statusDot = new Circle(3.5);
    private final Label statusMessageLabel = new Label("Ready");
    private final Label workspaceLabel = new Label();
    private final Region workspaceSeparator = createSeparator();

    private final Label fileStateLabel = new Label();
    private final Region fileStateSeparator = createSeparator();

    private final Label caretLabel = new Label();
    private final Region caretSeparator = createSeparator();

    private final Label metricsLabel = new Label();
    private final Region metricsSeparator = createSeparator();

    private final Label indentLabel = new Label();
    private final Region indentSeparator = createSeparator();

    private final Label encodingLabel = new Label("UTF-8");
    private final Label lineEndingLabel = new Label();
    private final Region lineEndingSeparator = createSeparator();

    private final Button languageButton = new Button();
    private final Region languageSeparator = createSeparator();

    private final Label compilerLabel = new Label("Compiler: RKCC");
    private final Region compilerSeparator = createSeparator();

    private final Label durationLabel = new Label();
    private final Region durationSeparator = createSeparator();

    private final Label themeLabel = new Label(StudioMetadata.THEME_NAME);
    private Runnable onLanguageClicked;
    private final ProgressBar loadingBar = new ProgressBar(ProgressBar.INDETERMINATE_PROGRESS);
    private final Region themeSeparator = createSeparator();
    private final Map<Node, Boolean> logicalVisible = new HashMap<>();
    private final Set<Node> hiddenByWidth = new HashSet<>();

    public StatusBar() {
        getStyleClass().add("status-bar");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(8);

        statusDot.getStyleClass().add("status-dot-ready");
        statusMessageLabel.getStyleClass().add("status-item");
        statusMessageLabel.setMaxWidth(340);
        workspaceLabel.getStyleClass().add("status-item-accent");
        workspaceLabel.setMaxWidth(170);
        fileStateLabel.getStyleClass().add("status-item");
        caretLabel.getStyleClass().add("status-item");
        metricsLabel.getStyleClass().add("status-item");
        indentLabel.getStyleClass().add("status-item");
        encodingLabel.getStyleClass().add("status-item");
        lineEndingLabel.getStyleClass().add("status-item");
        languageButton.getStyleClass().add("status-clickable-button");
        languageButton.setMnemonicParsing(false);
        languageButton.setTooltip(new Tooltip("Click to select Language Mode"));
        languageButton.setOnAction(e -> {
            if (onLanguageClicked != null) {
                onLanguageClicked.run();
            }
        });
        themeLabel.getStyleClass().add("status-item-accent");

        for (Label fixed : new Label[]{
            fileStateLabel, caretLabel, metricsLabel, indentLabel,
            encodingLabel, lineEndingLabel, compilerLabel, durationLabel, themeLabel
        }) {
            fixed.setMinWidth(Region.USE_PREF_SIZE);
        }
        compilerLabel.getStyleClass().add("status-item");
        durationLabel.getStyleClass().add("status-item-accent");
        languageButton.setMinWidth(Region.USE_PREF_SIZE);

        setWorkspaceName(null);
        clearDocumentMetrics();
        setNodeVisible(durationLabel, durationSeparator, false);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        loadingBar.getStyleClass().add("status-loading-bar");
        loadingBar.setPrefSize(90, 8);
        loadingBar.setMinWidth(Region.USE_PREF_SIZE);
        loadingBar.setVisible(false);
        loadingBar.setManaged(false);
        widthProperty().addListener((obs, o, n) -> applyWidthPolicy());

        getChildren().addAll(
            statusDot,
            statusMessageLabel,
            loadingBar,
            workspaceSeparator,
            workspaceLabel,
            spacer,
            fileStateLabel,
            fileStateSeparator,
            caretLabel,
            caretSeparator,
            metricsLabel,
            metricsSeparator,
            indentLabel,
            indentSeparator,
            encodingLabel,
            lineEndingSeparator,
            lineEndingLabel,
            languageSeparator,
            languageButton,
            compilerSeparator,
            compilerLabel,
            durationSeparator,
            durationLabel,
            createSeparator(),
            themeLabel
        );
    }

    public void setOnLanguageClicked(Runnable handler) {
        this.onLanguageClicked = handler;
    }

    public void updateCompilerMetrics(String compilerSummary, String durationText) {
        compilerLabel.setText(compilerSummary != null && !compilerSummary.isBlank() ? compilerSummary : "Compiler: None");
        boolean hasDur = durationText != null && !durationText.isBlank();
        durationLabel.setText(hasDur ? durationText : "");
        setNodeVisible(durationLabel, durationSeparator, hasDur);
    }

    public void setStatus(StatusLevel level, String message) {
        statusDot.getStyleClass().removeAll("status-dot-ready", "status-dot-warning", "status-dot-error");
        switch (level) {
            case READY -> statusDot.getStyleClass().add("status-dot-ready");
            case WARNING -> statusDot.getStyleClass().add("status-dot-warning");
            case ERROR -> statusDot.getStyleClass().add("status-dot-error");
        }
        statusMessageLabel.setText(message != null ? message : "");
    }

    public void setWorkspaceName(String workspaceName) {
        boolean hasWorkspace = workspaceName != null && !workspaceName.isBlank();
        workspaceLabel.setText(hasWorkspace ? "Folder: " + workspaceName : "");
        setItemVisible(workspaceLabel, workspaceSeparator, hasWorkspace);
    }

    public void updateDocumentMetrics(
        DocumentModel doc,
        String languageDisplayName,
        int line,
        int column,
        int selectedChars,
        String indentationSummary
    ) {
        if (doc == null) {
            clearDocumentMetrics();
            return;
        }
        String dirtyText = doc.isDirty() ? " (Unsaved)" : "";
        fileStateLabel.setText(doc.displayName() + dirtyText);
        setItemVisible(fileStateLabel, fileStateSeparator, true);

        String selectionSuffix = selectedChars > 0 ? " (" + selectedChars + " selected)" : "";
        caretLabel.setText("Ln " + line + ", Col " + column + selectionSuffix);
        setItemVisible(caretLabel, caretSeparator, true);

        metricsLabel.setText(doc.lineCount() + " lines · " + doc.characterCount() + " chars");
        setItemVisible(metricsLabel, metricsSeparator, true);

        indentLabel.setText(indentationSummary);
        setItemVisible(indentLabel, indentSeparator, true);

        encodingLabel.setText(doc.encoding().name());

        lineEndingLabel.setText(doc.lineEnding().label());
        setItemVisible(lineEndingLabel, lineEndingSeparator, true);

        languageButton.setText(languageDisplayName != null ? languageDisplayName : doc.languageMode().displayName());
        setNodeVisible(languageButton, languageSeparator, true);
    }

    public void updateDocumentMetrics(
        DocumentModel doc,
        int line,
        int column,
        int selectedChars,
        String indentationSummary
    ) {
        updateDocumentMetrics(doc, doc != null ? doc.languageMode().displayName() : null, line, column, selectedChars, indentationSummary);
    }

    public void clearDocumentMetrics() {
        setItemVisible(fileStateLabel, fileStateSeparator, false);
        setItemVisible(caretLabel, caretSeparator, false);
        setItemVisible(metricsLabel, metricsSeparator, false);
        setItemVisible(indentLabel, indentSeparator, false);
        encodingLabel.setText("UTF-8");
        setItemVisible(lineEndingLabel, lineEndingSeparator, false);
        setNodeVisible(languageButton, languageSeparator, false);
    }

    private void setItemVisible(Label label, Region sep, boolean visible) {
        setNodeVisible(label, sep, visible);
    }

    private void setNodeVisible(Node node, Region sep, boolean visible) {
        logicalVisible.put(node, visible);
        logicalVisible.put(sep, visible);
        applyVisibility(node);
        applyVisibility(sep);
    }

    private void applyVisibility(Node n) {
        boolean v = logicalVisible.getOrDefault(n, true) && !hiddenByWidth.contains(n);
        n.setVisible(v);
        n.setManaged(v);
    }

/** Drops low-priority items on narrow windows so the important ones are never clipped. */
private void applyWidthPolicy() {
    double w = getWidth();
    hiddenByWidth.clear();
    if (w > 0 && w < 1300) { hiddenByWidth.add(themeLabel); hiddenByWidth.add(themeSeparator); }
    if (w > 0 && w < 1200) {
        hiddenByWidth.add(compilerLabel); hiddenByWidth.add(compilerSeparator);
        hiddenByWidth.add(durationLabel); hiddenByWidth.add(durationSeparator);
    }
    if (w > 0 && w < 1100) { hiddenByWidth.add(metricsLabel); hiddenByWidth.add(metricsSeparator); }
    if (w > 0 && w < 1050) { hiddenByWidth.add(indentLabel); hiddenByWidth.add(indentSeparator); }
    for (Node n : new Node[]{themeLabel, themeSeparator, compilerLabel, compilerSeparator,
        durationLabel, durationSeparator, metricsLabel, metricsSeparator, indentLabel, indentSeparator}) {
        applyVisibility(n);
    }
}

    private static Region createSeparator() {
        Region sep = new Region();
        sep.getStyleClass().add("status-separator");
        return sep;
    }

    /** Indeterminate on purpose: the file reader reports no real progress, so no percentage is invented. */
    public void showLoading(String fileName, long sizeBytes, boolean large) {
        loadingBar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
        loadingBar.setVisible(true);
        loadingBar.setManaged(true);
        String size = sizeBytes >= 0 ? String.format(java.util.Locale.ROOT, " (%.1f MB)", sizeBytes / 1_048_576.0) : "";
        setStatus(large ? StatusLevel.WARNING : StatusLevel.READY,
            "Loading " + fileName + size + "..." + (large ? " Large file detected. Please wait." : ""));
    }

    /** Call only with a real fraction (0..1). */
    public void setLoadingProgress(double fraction) {
        loadingBar.setProgress(fraction);
    }

    public void hideLoading() {
        loadingBar.setVisible(false);
        loadingBar.setManaged(false);
    }

    public void showLoadingError(String message) {
        hideLoading();
        setStatus(StatusLevel.ERROR, message);
    }
}
