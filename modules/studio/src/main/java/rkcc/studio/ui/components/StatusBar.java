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

        getChildren().addAll(
            statusDot,
            statusMessageLabel,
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

    private static void setItemVisible(Label label, Region sep, boolean visible) {
        setNodeVisible(label, sep, visible);
    }

    private static void setNodeVisible(javafx.scene.Node node, Region sep, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
        sep.setVisible(visible);
        sep.setManaged(visible);
    }

    private static Region createSeparator() {
        Region sep = new Region();
        sep.getStyleClass().add("status-separator");
        return sep;
    }
}
