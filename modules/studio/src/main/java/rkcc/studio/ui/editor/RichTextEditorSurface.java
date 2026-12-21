package rkcc.studio.ui.editor;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import javafx.stage.Popup;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.event.MouseOverTextEvent;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.util.UndoUtils;
import org.kordamp.ikonli.codicons.Codicons;
import org.kordamp.ikonli.javafx.FontIcon;
import rkcc.studio.commands.CommandRegistry;
import rkcc.studio.commands.StudioCommands;
import rkcc.studio.compiler.diagnostics.CompilerDiagnostic;
import rkcc.studio.compiler.diagnostics.DiagnosticSeverity;
import rkcc.studio.editor.DocumentModel;
import rkcc.studio.editor.EditorSurface;
import rkcc.studio.editor.LineEnding;
import rkcc.studio.editor.SearchEngine;
import rkcc.studio.editor.TextEditOperations;
import rkcc.studio.language.AutoClosingEditHelper;
import rkcc.studio.language.BracketMatcher;
import rkcc.studio.language.CodeSnippet;
import rkcc.studio.language.FoldingEngine;
import rkcc.studio.language.HighlightingService;
import rkcc.studio.language.LanguageDefinition;
import rkcc.studio.language.LanguageDetector;
import rkcc.studio.language.LanguageRegistry;
import rkcc.studio.language.SnippetRegistry;
import rkcc.studio.language.SyntaxTokenSpan;
import rkcc.studio.settings.EditorPreferences;

import java.time.Duration;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * RichTextFX-backed implementation of {@link EditorSurface} combining background lexical
 * syntax highlighting, bracket matching, auto-closing pairs, gutter folding, minimap,
 * visual guides, sticky scroll, and shared multi-view {@link DocumentModel} sync.
 */
public final class RichTextEditorSurface implements EditorSurface {

    private final DocumentModel document;
    private final EditorPreferences preferences;
    private final LanguageDetector languageDetector;
    private final HighlightingService highlightingService;
    private final SnippetRegistry snippetRegistry;

    private final CodeArea codeArea = new CodeArea();
    private final VirtualizedScrollPane<CodeArea> scrollPane = new VirtualizedScrollPane<>(codeArea);
    private final EditorGuideCanvas guideCanvas;
    private final StickyScrollHeader stickyScrollHeader;
    private final CodeMinimap minimap;
    private final BorderPane rootPane = new BorderPane();

    private final BooleanProperty hasSelectionProp = new SimpleBooleanProperty(false);
    private final BooleanProperty undoAvailableProp = new SimpleBooleanProperty(false);
    private final BooleanProperty redoAvailableProp = new SimpleBooleanProperty(false);

    private final AtomicLong highlightVersion = new AtomicLong(0);
    private final Consumer<DocumentModel.TextSyncEvent> documentSyncListener;

    private volatile LanguageDefinition activeLanguage;
    private volatile List<SyntaxTokenSpan> latestSyntaxSpans = List.of();
    private volatile List<FoldingEngine.FoldRegion> latestFoldRegions = List.of();
    private volatile Map<Integer, FoldingEngine.FoldRegion> foldByStartLine = Collections.emptyMap();
    private List<SearchEngine.SearchMatch> activeSearchMatches = List.of();
    private int activeSearchIndex = -1;
    private volatile List<DiagnosticMarkerHelper.DiagnosticMarker> activeDiagnostics = List.of();
    private final Popup diagnosticPopup = new Popup();
    private final Label diagnosticPopupLabel = new Label();

    private boolean applyingExternalSync = false;
    private int expandLevel;
    private int savedBeforeExpandAnchor;
    private int savedBeforeExpandCaret;

    public RichTextEditorSurface(
        DocumentModel document,
        EditorPreferences preferences,
        CommandRegistry commandRegistry,
        Runnable onStateChanged,
        Runnable onFocusLost
    ) {
        this(
            document,
            preferences,
            commandRegistry,
            new LanguageDetector(new LanguageRegistry()),
            new HighlightingService(),
            new SnippetRegistry(),
            onStateChanged,
            onFocusLost
        );
    }

    public RichTextEditorSurface(
        DocumentModel document,
        EditorPreferences preferences,
        CommandRegistry commandRegistry,
        LanguageDetector languageDetector,
        HighlightingService highlightingService,
        SnippetRegistry snippetRegistry,
        Runnable onStateChanged,
        Runnable onFocusLost
    ) {
        this.document = Objects.requireNonNull(document, "document must not be null");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        Objects.requireNonNull(commandRegistry, "commandRegistry must not be null");
        this.languageDetector = Objects.requireNonNull(languageDetector, "languageDetector must not be null");
        this.highlightingService = Objects.requireNonNull(highlightingService, "highlightingService must not be null");
        this.snippetRegistry = Objects.requireNonNull(snippetRegistry, "snippetRegistry must not be null");

        this.activeLanguage = document.resolveLanguage(languageDetector);

        codeArea.getStyleClass().add("studio-code-area");
        applyCurrentLineHighlightClass(preferences.isHighlightCurrentLine());
        codeArea.setParagraphGraphicFactory(this::buildGutterRow);

        @SuppressWarnings("unchecked")
        var plainUndo = (org.fxmisc.undo.UndoManager<List<org.fxmisc.richtext.model.RichTextChange<Collection<String>, String, Collection<String>>>>)
            (org.fxmisc.undo.UndoManager<?>) UndoUtils.plainTextUndoManager(codeArea);
        codeArea.setUndoManager(plainUndo);

        if (!document.currentText().isEmpty()) {
            codeArea.replaceText(document.currentText());
        }
        codeArea.getUndoManager().forgetHistory();

        int safeAnchor = Math.min(document.anchorOffset(), codeArea.getLength());
        int safeCaret = Math.min(document.caretOffset(), codeArea.getLength());
        codeArea.selectRange(safeAnchor, safeCaret);

        this.guideCanvas = new EditorGuideCanvas(codeArea, scrollPane, preferences);
        this.stickyScrollHeader = new StickyScrollHeader(preferences, this::jumpToZeroBasedLine);
        this.minimap = new CodeMinimap(codeArea, scrollPane, preferences);

        StackPane editorLayer = new StackPane(scrollPane, guideCanvas) {
            @Override
            protected void layoutChildren() {
                super.layoutChildren();
                guideCanvas.resizeAndRedraw(getWidth(), getHeight());
            }
        };
        rootPane.setTop(stickyScrollHeader);
        rootPane.setCenter(editorLayer);
        rootPane.setRight(minimap);

        applyFontAndSpacingStyle();
        codeArea.setWrapText(preferences.isWordWrap());

        bindPreferenceListeners();
        bindDocumentAndViewportListeners(onStateChanged, onFocusLost);

        this.documentSyncListener = event -> {
            if (event.source() == this) {
                return;
            }
            Platform.runLater(() -> syncFromSharedDocument(event.text()));
        };
        document.addTextSyncListener(documentSyncListener);

        installEditingKeyHandlers();
        installContextMenu(commandRegistry);
        installDiagnosticHoverTooltip();

        scheduleSyntaxAnalysis(true);
    }

    private void bindPreferenceListeners() {
        preferences.fontFamilyProperty().addListener((obs, o, n) -> applyFontAndSpacingStyle());
        preferences.fontSizeProperty().addListener((obs, o, n) -> applyFontAndSpacingStyle());
        preferences.lineSpacingProperty().addListener((obs, o, n) -> applyFontAndSpacingStyle());
        preferences.wordWrapProperty().addListener((obs, o, n) -> codeArea.setWrapText(n));
        preferences.highlightCurrentLineProperty().addListener((obs, o, n) -> applyCurrentLineHighlightClass(n));
        preferences.showLineNumbersProperty().addListener((obs, o, n) -> rebuildGutter());
        preferences.relativeLineNumbersProperty().addListener((obs, o, n) -> rebuildGutter());
        preferences.codeFoldingEnabledProperty().addListener((obs, o, n) -> {
            if (!Boolean.TRUE.equals(n)) {
                unfoldAll();
            }
            rebuildGutter();
        });
        preferences.bracketMatchingEnabledProperty().addListener((obs, o, n) -> applyMergedSpans());
        preferences.bracketColorizationEnabledProperty().addListener((obs, o, n) -> applyMergedSpans());
        preferences.whitespaceModeProperty().addListener((obs, o, n) -> applyMergedSpans());
        preferences.stickyScrollEnabledProperty().addListener((obs, o, n) -> updateStickyScrollHeader());
    }

    private void bindDocumentAndViewportListeners(Runnable onStateChanged, Runnable onFocusLost) {
        codeArea.textProperty().addListener((obs, oldText, newText) -> {
            if (!applyingExternalSync) {
                document.updateText(newText, this);
                if (!activeDiagnostics.isEmpty()) {
                    activeDiagnostics = List.of();
                    diagnosticPopup.hide();
                    rebuildGutter();
                }
            }
            expandLevel = 0;
            scheduleSyntaxAnalysis(false);
            if (onStateChanged != null) {
                onStateChanged.run();
            }
        });

        codeArea.selectionProperty().addListener((obs, oldSel, newSel) -> {
            hasSelectionProp.set(newSel != null && newSel.getLength() > 0);
            document.updateSelection(codeArea.getAnchor(), codeArea.getCaretPosition());
            if (onStateChanged != null) {
                onStateChanged.run();
            }
        });

        codeArea.caretPositionProperty().addListener((obs, oldPos, newPos) -> {
            document.updateSelection(codeArea.getAnchor(), codeArea.getCaretPosition());
            if (preferences.isBracketMatchingEnabled()) {
                applyMergedSpans();
            }
            if (preferences.isRelativeLineNumbers()) {
                rebuildGutter();
            }
            guideCanvas.redraw();
            if (onStateChanged != null) {
                onStateChanged.run();
            }
        });

        scrollPane.estimatedScrollYProperty().addListener((obs, o, n) -> {
            diagnosticPopup.hide();
            updateStickyScrollHeader();
            guideCanvas.redraw();
        });

        codeArea.getUndoManager().undoAvailableProperty().addListener((obs, o, n) -> {
            undoAvailableProp.set(Boolean.TRUE.equals(n));
            if (onStateChanged != null) {
                onStateChanged.run();
            }
        });
        codeArea.getUndoManager().redoAvailableProperty().addListener((obs, o, n) -> {
            redoAvailableProp.set(Boolean.TRUE.equals(n));
            if (onStateChanged != null) {
                onStateChanged.run();
            }
        });

        codeArea.focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (Boolean.FALSE.equals(isFocused) && onFocusLost != null) {
                onFocusLost.run();
            }
        });
    }

    public DocumentModel document() {
        return document;
    }

    public BorderPane viewNode() {
        return rootPane;
    }

    public CodeArea codeArea() {
        return codeArea;
    }

    public LanguageDefinition activeLanguage() {
        return activeLanguage;
    }

    public void refreshLanguageDetection() {
        LanguageDefinition updated = document.resolveLanguage(languageDetector);
        this.activeLanguage = updated;
        scheduleSyntaxAnalysis(true);
    }

    public boolean isEditorFocused() {
        return codeArea.isFocused();
    }

    public int currentLine() {
        return codeArea.getCurrentParagraph() + 1;
    }

    public int currentColumn() {
        return codeArea.getCaretColumn() + 1;
    }

    public int selectedCharacterCount() {
        return codeArea.getSelection().getLength();
    }

    public void dispose() {
        diagnosticPopup.hide();
        document.removeTextSyncListener(documentSyncListener);
        highlightVersion.incrementAndGet();
    }

    public void setDiagnostics(List<CompilerDiagnostic> diagnostics) {
        List<DiagnosticMarkerHelper.DiagnosticMarker> computed =
            DiagnosticMarkerHelper.computeMarkers(codeArea.getText(), diagnostics);
        if (computed.equals(this.activeDiagnostics)) {
            return;
        }
        this.activeDiagnostics = computed;
        diagnosticPopup.hide();
        applyMergedSpans();
        rebuildGutter();
    }

    public void clearDiagnostics() {
        if (this.activeDiagnostics.isEmpty()) {
            return;
        }
        this.activeDiagnostics = List.of();
        diagnosticPopup.hide();
        applyMergedSpans();
        rebuildGutter();
    }

    public List<DiagnosticMarkerHelper.DiagnosticMarker> activeDiagnostics() {
        return activeDiagnostics;
    }

    private void installDiagnosticHoverTooltip() {
        diagnosticPopup.setAutoHide(true);
        diagnosticPopupLabel.getStyleClass().add("diagnostic-hover-tooltip");
        diagnosticPopupLabel.setWrapText(true);
        diagnosticPopupLabel.setMaxWidth(460);
        diagnosticPopup.getContent().add(diagnosticPopupLabel);

        codeArea.setMouseOverTextDelay(Duration.ofMillis(300));
        codeArea.addEventHandler(MouseOverTextEvent.MOUSE_OVER_TEXT_BEGIN, event -> {
            Optional<String> tip = DiagnosticMarkerHelper.tooltipAtOffset(
                activeDiagnostics, event.getCharacterIndex());
            if (tip.isEmpty() || codeArea.getScene() == null || codeArea.getScene().getWindow() == null) {
                diagnosticPopup.hide();
                return;
            }
            diagnosticPopupLabel.setText(tip.get());
            diagnosticPopupLabel.getStyleClass().removeAll(
                "diagnostic-hover-error", "diagnostic-hover-warning", "diagnostic-hover-info");
            DiagnosticSeverity sev = DiagnosticMarkerHelper.severityAtOffset(
                activeDiagnostics, event.getCharacterIndex()).orElse(DiagnosticSeverity.ERROR);
            switch (sev) {
                case ERROR -> diagnosticPopupLabel.getStyleClass().add("diagnostic-hover-error");
                case WARNING -> diagnosticPopupLabel.getStyleClass().add("diagnostic-hover-warning");
                case INFO -> diagnosticPopupLabel.getStyleClass().add("diagnostic-hover-info");
            }
            diagnosticPopup.show(
                codeArea.getScene().getWindow(),
                event.getScreenPosition().getX() + 12,
                event.getScreenPosition().getY() + 16
            );
        });
        codeArea.addEventHandler(MouseOverTextEvent.MOUSE_OVER_TEXT_END, event -> diagnosticPopup.hide());
        codeArea.setOnMouseExited(event -> diagnosticPopup.hide());
    }

    private void syncFromSharedDocument(String newText) {
        if (Objects.equals(codeArea.getText(), newText)) {
            return;
        }
        applyingExternalSync = true;
        try {
            if (!activeDiagnostics.isEmpty()) {
                activeDiagnostics = List.of();
                diagnosticPopup.hide();
            }
            int caret = Math.max(0, Math.min(codeArea.getCaretPosition(), newText.length()));
            codeArea.replaceText(newText);
            codeArea.moveTo(caret);
            scheduleSyntaxAnalysis(true);
        } finally {
            applyingExternalSync = false;
        }
    }

    private void scheduleSyntaxAnalysis(boolean immediateIfSmall) {
        String textSnapshot = codeArea.getText();
        LanguageDefinition lang = document.resolveLanguage(languageDetector);
        this.activeLanguage = lang;
        long version = highlightVersion.incrementAndGet();

        if (immediateIfSmall && textSnapshot.length() <= 60_000) {
            List<SyntaxTokenSpan> spans = highlightingService.highlightSynchronous(lang, textSnapshot);
            applyAnalysisResult(version, textSnapshot, lang, spans);
            return;
        }

        highlightingService.highlightAsync(lang, textSnapshot, version, highlightVersion)
            .thenAccept(result -> Platform.runLater(() -> {
                if (highlightVersion.get() != result.version()) {
                    return;
                }
                applyAnalysisResult(result.version(), textSnapshot, lang, result.spans());
            }));
    }

    private void applyAnalysisResult(
        long version,
        String textSnapshot,
        LanguageDefinition lang,
        List<SyntaxTokenSpan> spans
    ) {
        if (highlightVersion.get() != version || !Objects.equals(codeArea.getText(), textSnapshot)) {
            return;
        }
        this.latestSyntaxSpans = spans;
        this.latestFoldRegions = FoldingEngine.computeFoldRegions(textSnapshot, lang, spans);
        Map<Integer, FoldingEngine.FoldRegion> byStart = new HashMap<>();
        for (FoldingEngine.FoldRegion region : latestFoldRegions) {
            byStart.put(region.startLine(), region);
        }
        this.foldByStartLine = byStart;

        applyMergedSpans();
        minimap.updateContent(textSnapshot, spans);
        updateStickyScrollHeader();
        guideCanvas.redraw();
        rebuildGutter();
    }

    private void applyMergedSpans() {
        String text = codeArea.getText();
        int length = text.length();
        if (length == 0) {
            return;
        }
        BracketMatcher.MatchResult bracketMatch = preferences.isBracketMatchingEnabled()
            ? BracketMatcher.findMatchAtCaret(text, codeArea.getCaretPosition(), activeLanguage, latestSyntaxSpans)
            : BracketMatcher.MatchResult.NONE;

        List<BracketMatcher.ColoredBracket> bracketColors = List.of();
        if (preferences.isBracketColorizationEnabled()) {
            int start = Math.max(0, codeArea.getCaretPosition() - 4000);
            int end = Math.min(length, codeArea.getCaretPosition() + 4000);
            bracketColors = BracketMatcher.colorizeRange(text, start, end, activeLanguage, latestSyntaxSpans);
        }

        boolean highlightTrailing = preferences.whitespaceMode() == EditorPreferences.WhitespaceMode.TRAILING
            || preferences.whitespaceMode() == EditorPreferences.WhitespaceMode.ALL;

        StyleSpans<Collection<String>> merged = StyleSpanMerger.buildMergedSpans(
            length,
            text,
            latestSyntaxSpans,
            bracketMatch,
            bracketColors,
            highlightTrailing,
            activeSearchMatches,
            activeSearchIndex,
            activeDiagnostics
        );
        codeArea.setStyleSpans(0, merged);
    }

    private Node buildGutterRow(int paragraphIndex) {
        HBox row = new HBox(4);
        row.setAlignment(Pos.CENTER_RIGHT);
        row.getStyleClass().add("editor-gutter-row");

        Label lineNumLabel = new Label();
        lineNumLabel.getStyleClass().add("editor-gutter-lineno");
        if (!preferences.isShowLineNumbers()) {
            lineNumLabel.setVisible(false);
            lineNumLabel.setManaged(false);
        } else {
            int activePar = codeArea.getCurrentParagraph();
            int displayNumber = (preferences.isRelativeLineNumbers() && paragraphIndex != activePar)
                ? Math.abs(paragraphIndex - activePar)
                : (paragraphIndex + 1);
            int digits = Math.max(3, String.valueOf(Math.max(1, codeArea.getParagraphs().size())).length());
            lineNumLabel.setText(String.format("%" + digits + "d", displayNumber));
            if (paragraphIndex == activePar) {
                lineNumLabel.getStyleClass().add("editor-gutter-lineno-active");
            }
        }

        Button foldBtn = new Button();
        foldBtn.getStyleClass().add("editor-fold-toggle");
        foldBtn.setFocusTraversable(false);
        foldBtn.setMinWidth(14);
        foldBtn.setPrefWidth(14);
        foldBtn.setMaxWidth(14);

        FoldingEngine.FoldRegion region = preferences.isCodeFoldingEnabled()
            ? foldByStartLine.get(paragraphIndex)
            : null;
        if (region != null) {
            boolean folded = isRegionFolded(region);
            foldBtn.setGraphic(new FontIcon(folded ? Codicons.CHEVRON_RIGHT : Codicons.CHEVRON_DOWN));
            if (folded) {
                foldBtn.getStyleClass().add("editor-fold-toggle-collapsed");
            }
            foldBtn.setOnAction(e -> {
                toggleFoldRegion(region);
                codeArea.requestFocus();
            });
        } else {
            foldBtn.setMouseTransparent(true);
            foldBtn.setVisible(false);
        }

        Optional<DiagnosticSeverity> lineDiagSeverity = DiagnosticMarkerHelper.highestSeverityForLine(
            activeDiagnostics, paragraphIndex);
        if (lineDiagSeverity.isPresent()) {
            Circle diagDot = new Circle(3.5);
            String dotClass = switch (lineDiagSeverity.get()) {
                case HINT -> "editor-gutter-diag-hint";
                case ERROR -> "editor-gutter-diag-error";
                case WARNING -> "editor-gutter-diag-warning";
                default -> "editor-gutter-diag-info";
            };
            diagDot.getStyleClass().add(dotClass);
            row.getChildren().add(diagDot);
            DiagnosticMarkerHelper.tooltipForLine(activeDiagnostics, paragraphIndex)
                .ifPresent(tip -> Tooltip.install(row, new Tooltip(tip)));
        }

        row.getChildren().addAll(lineNumLabel, foldBtn);
        return row;
    }

    private void rebuildGutter() {
        codeArea.setParagraphGraphicFactory(this::buildGutterRow);
    }

    private boolean isRegionFolded(FoldingEngine.FoldRegion region) {
        int nextLine = region.startLine() + 1;
        return nextLine < codeArea.getParagraphs().size() && codeArea.isFolded(nextLine);
    }

    private void toggleFoldRegion(FoldingEngine.FoldRegion region) {
        if (region == null) {
            return;
        }
        int start = region.startLine();
        int end = Math.min(region.endLine(), codeArea.getParagraphs().size() - 1);
        if (end <= start) {
            return;
        }
        if (isRegionFolded(region)) {
            codeArea.unfoldParagraphs(start);
        } else {
            codeArea.foldParagraphs(start, end);
        }
        rebuildGutter();
        guideCanvas.redraw();
        minimap.redraw();
    }

    private void updateStickyScrollHeader() {
        if (!preferences.isStickyScrollEnabled() || codeArea.getVisibleParagraphs().isEmpty()) {
            stickyScrollHeader.hide();
            return;
        }
        int topVisible = codeArea.visibleParToAllParIndex(0);
        stickyScrollHeader.update(codeArea.getText(), topVisible, activeLanguage);
    }

    private void jumpToZeroBasedLine(int lineIndex) {
        goToLine(lineIndex + 1, 1);
    }

    private void installEditingKeyHandlers() {
        codeArea.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.TAB && !event.isControlDown() && !event.isAltDown()) {
                if (event.isShiftDown()) {
                    unindentSelectionOrLine();
                } else {
                    indentSelectionOrLine();
                }
                event.consume();
                return;
            }
            if (event.getCode() == KeyCode.BACK_SPACE && !event.isControlDown() && !event.isAltDown() && !event.isShiftDown()) {
                var sel = codeArea.getSelection();
                var action = AutoClosingEditHelper.handleBackspacePairDelete(
                    codeArea.getText(),
                    sel.getStart(),
                    sel.getEnd(),
                    activeLanguage,
                    preferences.isAutoCloseBracketsEnabled()
                );
                if (action.handled()) {
                    codeArea.replaceText(action.replaceStart(), action.replaceEnd(), action.replacement());
                    codeArea.selectRange(action.newSelectionStart(), action.newSelectionEnd());
                    codeArea.requestFollowCaret();
                    event.consume();
                    return;
                }
            }
            if (event.getCode() == KeyCode.ENTER && !event.isControlDown() && !event.isAltDown() && !event.isShiftDown()) {
                if (!preferences.isAutoIndentEnabled()) {
                    return;
                }
                String text = codeArea.getText();
                int caret = codeArea.getSelection().getStart();
                var increaseSuffixes = activeLanguage.languageConfiguration().indentIncreaseSuffixes();
                String baseIndent = TextEditOperations.computeAutoIndentForNewline(
                    text,
                    caret,
                    preferences.tabWidth(),
                    preferences.isInsertSpaces(),
                    increaseSuffixes
                );
                if (preferences.isAutoCloseBracketsEnabled()
                    && AutoClosingEditHelper.isBetweenOpeningAndClosingBrace(text, caret, activeLanguage)
                    && codeArea.getSelection().getLength() == 0) {
                    String unit = preferences.isInsertSpaces() ? " ".repeat(Math.max(1, preferences.tabWidth())) : "\t";
                    String closingIndent = leadingSpacesOnCurrentLine(text, caret);
                    String innerIndent = closingIndent + unit;
                    String insert = "\n" + innerIndent + "\n" + closingIndent;
                    codeArea.replaceSelection(insert);
                    codeArea.moveTo(caret + 1 + innerIndent.length());
                    codeArea.requestFollowCaret();
                    event.consume();
                    return;
                }
                codeArea.replaceSelection("\n" + baseIndent);
                codeArea.requestFollowCaret();
                event.consume();
            }
        });

        codeArea.addEventFilter(KeyEvent.KEY_TYPED, event -> {
            if (event.isControlDown() || event.isAltDown() || event.isMetaDown()) {
                return;
            }
            String ch = event.getCharacter();
            if (ch == null || ch.length() != 1) {
                return;
            }
            var sel = codeArea.getSelection();
            var action = AutoClosingEditHelper.handleTypedCharacter(
                codeArea.getText(),
                sel.getStart(),
                sel.getEnd(),
                ch,
                activeLanguage,
                latestSyntaxSpans,
                preferences.isAutoCloseBracketsEnabled()
            );
            if (action.handled()) {
                if (!action.replacement().isEmpty() || action.replaceEnd() > action.replaceStart()) {
                    codeArea.replaceText(action.replaceStart(), action.replaceEnd(), action.replacement());
                }
                codeArea.selectRange(action.newSelectionStart(), action.newSelectionEnd());
                codeArea.requestFollowCaret();
                event.consume();
            }
        });
    }

    private static String leadingSpacesOnCurrentLine(String text, int caret) {
        int start = TextEditOperations.lineStart(text, caret);
        int i = start;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return text.substring(start, i);
    }

    private void installContextMenu(CommandRegistry registry) {
        ContextMenu menu = new ContextMenu();
        menu.getStyleClass().add("studio-context-menu");

        MenuItem undoItem = menuItem("Undo", Codicons.DISCARD, () -> registry.execute(StudioCommands.UNDO));
        undoItem.disableProperty().bind(undoAvailableProp.not());

        MenuItem redoItem = menuItem("Redo", Codicons.REDO, () -> registry.execute(StudioCommands.REDO));
        redoItem.disableProperty().bind(redoAvailableProp.not());

        MenuItem cutItem = menuItem("Cut", Codicons.DIFF_REMOVED, () -> registry.execute(StudioCommands.CUT));
        cutItem.disableProperty().bind(hasSelectionProp.not());

        MenuItem copyItem = menuItem("Copy", Codicons.FILES, () -> registry.execute(StudioCommands.COPY));
        copyItem.disableProperty().bind(hasSelectionProp.not());

        MenuItem pasteItem = menuItem("Paste", Codicons.CLIPPY, () -> registry.execute(StudioCommands.PASTE));

        MenuItem selectAllItem = menuItem("Select All", Codicons.LIST_SELECTION, () -> registry.execute(StudioCommands.SELECT_ALL));
        selectAllItem.disableProperty().bind(Bindings.createBooleanBinding(
            () -> codeArea.getLength() == 0, codeArea.lengthProperty()));

        MenuItem lineCommentItem = menuItem("Toggle Line Comment", Codicons.COMMENT, () -> registry.execute(StudioCommands.TOGGLE_LINE_COMMENT));
        MenuItem blockCommentItem = menuItem("Toggle Block Comment", Codicons.COMMENT_DISCUSSION, () -> registry.execute(StudioCommands.TOGGLE_BLOCK_COMMENT));
        MenuItem snippetItem = menuItem("Insert Snippet...", Codicons.SYMBOL_SNIPPET, () -> registry.execute(StudioCommands.INSERT_SNIPPET));
        MenuItem jumpBracketItem = menuItem("Jump to Matching Bracket", Codicons.CODE, () -> registry.execute(StudioCommands.JUMP_TO_BRACKET));
        MenuItem findItem = menuItem("Find", Codicons.SEARCH, () -> registry.execute(StudioCommands.FIND));
        MenuItem replaceItem = menuItem("Replace", Codicons.REPLACE, () -> registry.execute(StudioCommands.REPLACE));
        MenuItem goToLineItem = menuItem("Go to Line...", Codicons.ARROW_RIGHT, () -> registry.execute(StudioCommands.GO_TO_LINE));
        MenuItem wordWrapItem = menuItem("Toggle Word Wrap", Codicons.WORD_WRAP, () -> registry.execute(StudioCommands.TOGGLE_WORD_WRAP));

        menu.setOnShowing(e -> {
            Clipboard clipboard = Clipboard.getSystemClipboard();
            pasteItem.setDisable(!clipboard.hasString() || clipboard.getString() == null || clipboard.getString().isEmpty());
            blockCommentItem.setDisable(!activeLanguage.commentConfiguration().supportsBlockComment());
            lineCommentItem.setDisable(!activeLanguage.commentConfiguration().supportsLineComment());
        });

        menu.getItems().addAll(
            undoItem, redoItem, new SeparatorMenuItem(),
            cutItem, copyItem, pasteItem, new SeparatorMenuItem(),
            selectAllItem, new SeparatorMenuItem(),
            lineCommentItem, blockCommentItem, snippetItem, jumpBracketItem, new SeparatorMenuItem(),
            findItem, replaceItem, goToLineItem, new SeparatorMenuItem(),
            wordWrapItem
        );

        codeArea.setContextMenu(menu);
        codeArea.setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.SECONDARY) {
                codeArea.requestFocus();
            }
        });
    }

    private static MenuItem menuItem(String label, Codicons icon, Runnable action) {
        MenuItem item = new MenuItem(label);
        FontIcon graphic = new FontIcon(icon);
        graphic.getStyleClass().add("menu-icon");
        item.setGraphic(graphic);
        item.setOnAction(e -> action.run());
        return item;
    }

    @Override
    public void cut() {
        String selected = codeArea.getSelectedText();
        if (selected == null || selected.isEmpty()) {
            return;
        }
        writeSystemClipboard(selected);
        codeArea.replaceSelection("");
        codeArea.requestFollowCaret();
    }

    @Override
    public void copy() {
        String selected = codeArea.getSelectedText();
        if (selected == null || selected.isEmpty()) {
            return;
        }
        writeSystemClipboard(selected);
    }

    @Override
    public void paste() {
        Clipboard clipboard = Clipboard.getSystemClipboard();
        if (!clipboard.hasString()) {
            return;
        }
        String raw = clipboard.getString();
        if (raw == null || raw.isEmpty()) {
            return;
        }
        String normalized = LineEnding.normalizeToLf(raw);
        codeArea.replaceSelection(normalized);
        codeArea.requestFollowCaret();
    }

    private static void writeSystemClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    @Override
    public void selectAll() {
        codeArea.selectAll();
    }

    @Override
    public void undo() {
        if (canUndo()) {
            codeArea.undo();
            codeArea.requestFollowCaret();
        }
    }

    @Override
    public void redo() {
        if (canRedo()) {
            codeArea.redo();
            codeArea.requestFollowCaret();
        }
    }

    @Override
    public boolean canUndo() {
        return codeArea.isUndoAvailable();
    }

    @Override
    public boolean canRedo() {
        return codeArea.isRedoAvailable();
    }

    @Override
    public boolean hasSelection() {
        return codeArea.getSelection().getLength() > 0;
    }

    @Override
    public void indentSelectionOrLine() {
        var sel = codeArea.getSelection();
        var result = TextEditOperations.indentLines(
            codeArea.getText(),
            sel.getStart(),
            sel.getEnd(),
            preferences.tabWidth(),
            preferences.isInsertSpaces()
        );
        applyWholeTextOperation(result);
    }

    @Override
    public void unindentSelectionOrLine() {
        var sel = codeArea.getSelection();
        var result = TextEditOperations.unindentLines(
            codeArea.getText(),
            sel.getStart(),
            sel.getEnd(),
            preferences.tabWidth()
        );
        applyWholeTextOperation(result);
    }

    @Override
    public void duplicateCurrentLine() {
        var result = TextEditOperations.duplicateLine(codeArea.getText(), codeArea.getCaretPosition());
        applyWholeTextOperation(result);
    }

    @Override
    public void moveLineUp() {
        var result = TextEditOperations.moveLineUp(codeArea.getText(), codeArea.getCaretPosition());
        applyWholeTextOperation(result);
    }

    @Override
    public void moveLineDown() {
        var result = TextEditOperations.moveLineDown(codeArea.getText(), codeArea.getCaretPosition());
        applyWholeTextOperation(result);
    }

    @Override
    public void deleteCurrentLine() {
        var sel = codeArea.getSelection();
        var result = TextEditOperations.deleteLines(codeArea.getText(), sel.getStart(), sel.getEnd());
        applyWholeTextOperation(result);
    }

    @Override
    public void insertLineAbove() {
        var result = TextEditOperations.insertLineAbove(codeArea.getText(), codeArea.getCaretPosition());
        applyWholeTextOperation(result);
    }

    @Override
    public void insertLineBelow() {
        var result = TextEditOperations.insertLineBelow(
            codeArea.getText(),
            codeArea.getCaretPosition(),
            preferences.tabWidth(),
            preferences.isInsertSpaces(),
            activeLanguage.languageConfiguration().indentIncreaseSuffixes()
        );
        applyWholeTextOperation(result);
    }

    @Override
    public void expandSelection() {
        var sel = codeArea.getSelection();
        String text = codeArea.getText();
        if (text.isEmpty()) {
            return;
        }
        if (expandLevel == 0) {
            savedBeforeExpandAnchor = codeArea.getAnchor();
            savedBeforeExpandCaret = codeArea.getCaretPosition();
            if (sel.getLength() == 0) {
                codeArea.selectWord();
                expandLevel = 1;
                return;
            }
        }
        int lineStart = TextEditOperations.lineStart(text, sel.getStart());
        int lineEnd = TextEditOperations.lineEnd(text, sel.getEnd());
        if (sel.getStart() > lineStart || sel.getEnd() < lineEnd) {
            codeArea.selectRange(lineStart, lineEnd);
            expandLevel = 2;
            return;
        }
        codeArea.selectAll();
        expandLevel = 3;
    }

    @Override
    public void shrinkSelection() {
        if (expandLevel <= 0) {
            return;
        }
        if (expandLevel == 3) {
            String text = codeArea.getText();
            int lineStart = TextEditOperations.lineStart(text, savedBeforeExpandCaret);
            int lineEnd = TextEditOperations.lineEnd(text, savedBeforeExpandCaret);
            codeArea.selectRange(lineStart, lineEnd);
            expandLevel = 2;
        } else if (expandLevel == 2) {
            codeArea.selectRange(savedBeforeExpandAnchor, savedBeforeExpandCaret);
            codeArea.selectWord();
            expandLevel = 1;
        } else {
            codeArea.selectRange(savedBeforeExpandAnchor, savedBeforeExpandCaret);
            expandLevel = 0;
        }
    }

    @Override
    public void toggleLineComment() {
        String prefix = activeLanguage.commentConfiguration().lineCommentPrefix();
        if (prefix == null || prefix.isBlank()) {
            return;
        }
        var sel = codeArea.getSelection();
        var result = TextEditOperations.toggleLineComment(
            codeArea.getText(),
            sel.getStart(),
            sel.getEnd(),
            prefix
        );
        applyWholeTextOperation(result);
    }

    @Override
    public void toggleBlockComment() {
        var comments = activeLanguage.commentConfiguration();
        if (!comments.supportsBlockComment()) {
            return;
        }
        var sel = codeArea.getSelection();
        var result = TextEditOperations.toggleBlockComment(
            codeArea.getText(),
            sel.getStart(),
            sel.getEnd(),
            comments.blockCommentStart(),
            comments.blockCommentEnd()
        );
        applyWholeTextOperation(result);
    }

    @Override
    public void trimTrailingWhitespace() {
        var result = TextEditOperations.trimTrailingWhitespace(codeArea.getText(), codeArea.getCaretPosition());
        applyWholeTextOperation(result);
    }

    @Override
    public void convertIndentationToSpaces() {
        var result = TextEditOperations.convertIndentationToSpaces(codeArea.getText(), preferences.tabWidth());
        applyWholeTextOperation(result);
    }

    @Override
    public void convertIndentationToTabs() {
        var result = TextEditOperations.convertIndentationToTabs(codeArea.getText(), preferences.tabWidth());
        applyWholeTextOperation(result);
    }

    @Override
    public void jumpToMatchingBracket() {
        var target = BracketMatcher.jumpTargetForCaret(
            codeArea.getText(),
            codeArea.getCaretPosition(),
            activeLanguage,
            latestSyntaxSpans
        );
        if (target.isPresent()) {
            codeArea.moveTo(target.getAsInt());
            codeArea.requestFollowCaret();
        }
    }

    @Override
    public void foldCurrentBlock() {
        if (!preferences.isCodeFoldingEnabled() || codeArea.getWidth() <= 0) {
            return;
        }
        int caretLine = codeArea.getCurrentParagraph();
        findEnclosingRegion(caretLine).ifPresent(region -> {
            int end = Math.min(region.endLine(), codeArea.getParagraphs().size() - 1);
            if (end > region.startLine()) {
                codeArea.foldParagraphs(region.startLine(), end);
                rebuildGutter();
                guideCanvas.redraw();
                minimap.redraw();
            }
        });
    }

    @Override
    public void unfoldCurrentBlock() {
        if (codeArea.getWidth() <= 0) {
            return;
        }
        int caretLine = codeArea.getCurrentParagraph();
        findEnclosingRegion(caretLine).ifPresent(region -> {
            codeArea.unfoldParagraphs(region.startLine());
            rebuildGutter();
            guideCanvas.redraw();
            minimap.redraw();
        });
    }

    @Override
    public void foldAll() {
        if (!preferences.isCodeFoldingEnabled() || codeArea.getWidth() <= 0) {
            return;
        }
        int maxPar = codeArea.getParagraphs().size() - 1;
        for (FoldingEngine.FoldRegion region : latestFoldRegions) {
            int end = Math.min(region.endLine(), maxPar);
            if (end > region.startLine()) {
                codeArea.foldParagraphs(region.startLine(), end);
            }
        }
        rebuildGutter();
        guideCanvas.redraw();
        minimap.redraw();
    }

    @Override
    public void unfoldAll() {
        for (FoldingEngine.FoldRegion region : latestFoldRegions) {
            if (region.startLine() < codeArea.getParagraphs().size()) {
                codeArea.unfoldParagraphs(region.startLine());
            }
        }
        rebuildGutter();
        guideCanvas.redraw();
        minimap.redraw();
    }

    private Optional<FoldingEngine.FoldRegion> findEnclosingRegion(int lineIndex) {
        FoldingEngine.FoldRegion best = null;
        for (FoldingEngine.FoldRegion r : latestFoldRegions) {
            if (lineIndex >= r.startLine() && lineIndex <= r.endLine()) {
                if (best == null || r.startLine() >= best.startLine()) {
                    best = r;
                }
            }
        }
        return Optional.ofNullable(best);
    }

    public void insertSnippet(CodeSnippet snippet) {
        if (snippet == null) {
            return;
        }
        String text = codeArea.getText();
        int selStart = codeArea.getSelection().getStart();
        int selEnd = codeArea.getSelection().getEnd();
        String lineIndent = leadingSpacesOnCurrentLine(text, selStart);
        SnippetRegistry.ExpandedSnippet expanded = snippetRegistry.expand(snippet, lineIndent);

        codeArea.getUndoManager().preventMerge();
        codeArea.replaceText(selStart, selEnd, expanded.text());
        int absStart = Math.min(selStart + expanded.selectionStartOffset(), codeArea.getLength());
        int absEnd = Math.min(selStart + expanded.selectionEndOffset(), codeArea.getLength());
        codeArea.selectRange(absStart, absEnd);
        codeArea.requestFollowCaret();
        codeArea.getUndoManager().preventMerge();
        codeArea.requestFocus();
    }

    private void applyWholeTextOperation(TextEditOperations.TextChangeResult result) {
        if (Objects.equals(result.text(), codeArea.getText())) {
            return;
        }
        codeArea.getUndoManager().preventMerge();
        codeArea.replaceText(0, codeArea.getLength(), result.text());
        int safeStart = Math.min(result.selectionStart(), codeArea.getLength());
        int safeEnd = Math.min(result.selectionEnd(), codeArea.getLength());
        codeArea.selectRange(safeStart, safeEnd);
        codeArea.requestFollowCaret();
        codeArea.getUndoManager().preventMerge();
    }

    @Override
    public void toggleWordWrap() {
        setWordWrap(!isWordWrap());
    }

    @Override
    public boolean isWordWrap() {
        return codeArea.isWrapText();
    }

    @Override
    public void setWordWrap(boolean wrap) {
        preferences.setWordWrap(wrap);
        codeArea.setWrapText(wrap);
    }

    @Override
    public void setEditorFontSize(double fontSize) {
        preferences.setFontSize(fontSize);
        applyFontAndSpacingStyle();
    }

    private void applyCurrentLineHighlightClass(boolean enabled) {
        codeArea.getStyleClass().remove("caret-line-highlight");
        if (enabled) {
            codeArea.getStyleClass().add("caret-line-highlight");
        }
    }

    private void applyFontAndSpacingStyle() {
        String family = preferences.fontFamily().replace("\"", "");
        double size = preferences.fontSize();
        codeArea.setStyle(
            "-fx-font-family: \"" + family + "\", \"JetBrains Mono\", \"Consolas\", \"Monospaced\";"
                + " -fx-font-size: " + size + "px;"
        );
        guideCanvas.recomputeFontMetrics();
        guideCanvas.redraw();
    }

    @Override
    public void goToLine(int oneBasedLine, int oneBasedColumn) {
        int zeroLine = Math.max(0, Math.min(oneBasedLine - 1, codeArea.getParagraphs().size() - 1));
        if (codeArea.isFolded(zeroLine)) {
            unfoldAll();
        }
        int targetOffset = TextEditOperations.offsetForLineColumn(
            codeArea.getText(), oneBasedLine, oneBasedColumn);
        codeArea.moveTo(targetOffset);
        codeArea.requestFollowCaret();
        codeArea.requestFocus();
    }

    @Override
    public void selectRange(int startOffset, int endOffset) {
        int safeStart = Math.max(0, Math.min(startOffset, codeArea.getLength()));
        int safeEnd = Math.max(safeStart, Math.min(endOffset, codeArea.getLength()));
        codeArea.selectRange(safeStart, safeEnd);
        codeArea.requestFollowCaret();
    }

    @Override
    public void replaceRange(int startOffset, int endOffset, String replacement) {
        int safeStart = Math.max(0, Math.min(startOffset, codeArea.getLength()));
        int safeEnd = Math.max(safeStart, Math.min(endOffset, codeArea.getLength()));
        codeArea.getUndoManager().preventMerge();
        codeArea.replaceText(safeStart, safeEnd, replacement != null ? replacement : "");
        codeArea.getUndoManager().preventMerge();
    }

    @Override
    public void highlightSearchMatches(List<SearchEngine.SearchMatch> matches, int activeIndex) {
        this.activeSearchMatches = matches != null ? List.copyOf(matches) : List.of();
        this.activeSearchIndex = activeIndex;
        applyMergedSpans();
    }

    @Override
    public void clearSearchHighlights() {
        if (!activeSearchMatches.isEmpty()) {
            this.activeSearchMatches = List.of();
            this.activeSearchIndex = -1;
            applyMergedSpans();
        }
    }

    @Override
    public String text() {
        return codeArea.getText();
    }

    @Override
    public int caretOffset() {
        return codeArea.getCaretPosition();
    }

    @Override
    public int selectionStart() {
        return codeArea.getSelection().getStart();
    }

    @Override
    public int selectionEnd() {
        return codeArea.getSelection().getEnd();
    }

    @Override
    public void requestEditorFocus() {
        Platform.runLater(codeArea::requestFocus);
    }

    @Override
    public void reloadExternalContent(String newText) {
        String safeText = newText != null ? newText : "";
        int previousCaret = Math.max(0, Math.min(codeArea.getCaretPosition(), safeText.length()));
        applyingExternalSync = true;
        try {
            codeArea.replaceText(safeText);
            codeArea.getUndoManager().forgetHistory();
            codeArea.getUndoManager().mark();
            codeArea.moveTo(previousCaret);
            codeArea.requestFollowCaret();
            scheduleSyntaxAnalysis(true);
        } finally {
            applyingExternalSync = false;
        }
    }

    public void markSavedSnapshot() {
        codeArea.getUndoManager().mark();
    }
}
