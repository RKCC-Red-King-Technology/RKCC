package rkcc.studio.ui.editor;

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import rkcc.studio.settings.EditorPreferences;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mouse-transparent lightweight overlay drawing indentation guides, column ruler,
 * and visible whitespace indicators for ONLY visible viewport paragraphs.
 */
public final class EditorGuideCanvas extends Canvas {

    private static final Color GUIDE_COLOR = Color.web("#303441", 0.72);
    private static final Color RULER_COLOR = Color.web("#303441", 0.65);
    private static final Color WS_COLOR = Color.web("#585D70", 0.75);

    private final CodeArea codeArea;
    private final VirtualizedScrollPane<CodeArea> scrollPane;
    private final EditorPreferences preferences;
    private final AtomicBoolean redrawScheduled = new AtomicBoolean(false);

    private double charWidth = 8.0;
    private double lineHeight = 19.0;

    public EditorGuideCanvas(
        CodeArea codeArea,
        VirtualizedScrollPane<CodeArea> scrollPane,
        EditorPreferences preferences
    ) {
        this.codeArea = Objects.requireNonNull(codeArea, "codeArea must not be null");
        this.scrollPane = Objects.requireNonNull(scrollPane, "scrollPane must not be null");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");

        setMouseTransparent(true);
        setManaged(false);

        recomputeFontMetrics();
        preferences.fontFamilyProperty().addListener((o, a, b) -> {
            recomputeFontMetrics();
            redraw();
        });
        preferences.fontSizeProperty().addListener((o, a, b) -> {
            recomputeFontMetrics();
            redraw();
        });
        preferences.indentGuidesEnabledProperty().addListener((o, a, b) -> redraw());
        preferences.whitespaceModeProperty().addListener((o, a, b) -> redraw());
        preferences.columnRulerProperty().addListener((o, a, b) -> redraw());
        preferences.tabWidthProperty().addListener((o, a, b) -> redraw());

        scrollPane.estimatedScrollYProperty().addListener((o, a, b) -> redraw());
        scrollPane.estimatedScrollXProperty().addListener((o, a, b) -> redraw());
    }

    public void recomputeFontMetrics() {
        Text sample = new Text("M");
        sample.setFont(Font.font(preferences.fontFamily(), preferences.fontSize()));
        Bounds bounds = sample.getLayoutBounds();
        charWidth = Math.max(5.0, bounds.getWidth());
        lineHeight = Math.max(12.0, bounds.getHeight());
    }

    public void resizeAndRedraw(double width, double height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        setWidth(width);
        setHeight(height);
        relocate(0, 0);
        redraw();
    }

    public void redraw() {
        if (redrawScheduled.compareAndSet(false, true)) {
            Platform.runLater(() -> {
                redrawScheduled.set(false);
                paintNow();
            });
        }
    }

    private void paintNow() {
        double w = getWidth();
        double h = getHeight();
        if (w <= 0 || h <= 0 || getScene() == null || getScene().getWindow() == null || !getScene().getWindow().isShowing()) {
            return;
        }
        if (codeArea.localToScreen(0, 0) == null) {
            return;
        }

        GraphicsContext gc = getGraphicsContext2D();
        gc.clearRect(0, 0, w, h);

        boolean drawGuides = preferences.isIndentGuidesEnabled();
        EditorPreferences.WhitespaceMode wsMode = preferences.whitespaceMode();
        int rulerCol = preferences.columnRuler();
        if (!drawGuides && wsMode == EditorPreferences.WhitespaceMode.NONE && rulerCol <= 0) {
            return;
        }

        var visiblePars = codeArea.getVisibleParagraphs();
        if (visiblePars.isEmpty()) {
            return;
        }

        double gutterOffset = resolveGutterWidth(codeArea.visibleParToAllParIndex(0));
        double scrollX = scrollPane.estimatedScrollXProperty().getValue() != null
            ? scrollPane.estimatedScrollXProperty().getValue()
            : 0.0;
        double textOriginX = gutterOffset - scrollX;

        if (rulerCol > 0) {
            double rulerX = Math.floor(textOriginX + rulerCol * charWidth) + 0.5;
            if (rulerX > gutterOffset && rulerX < w) {
                gc.setStroke(RULER_COLOR);
                gc.setLineWidth(1.0);
                gc.strokeLine(rulerX, 0, rulerX, h);
            }
        }

        int tabWidth = Math.max(2, preferences.tabWidth());
        for (int visIdx = 0; visIdx < visiblePars.size(); visIdx++) {
            int parIdx = codeArea.visibleParToAllParIndex(visIdx);
            Bounds screenBounds;
            try {
                screenBounds = codeArea.getVisibleParagraphBoundsOnScreen(visIdx);
            } catch (RuntimeException ex) {
                continue;
            }
            if (screenBounds == null) {
                continue;
            }
            Bounds localBounds = screenToLocal(screenBounds);
            if (localBounds == null || localBounds.getHeight() <= 1.0) {
                continue;
            }
            String line = codeArea.getParagraph(parIdx).getText();
            double topY = localBounds.getMinY();
            double bottomY = localBounds.getMaxY();
            double midY = topY + Math.min(localBounds.getHeight() * 0.5, lineHeight * 0.55);

            if (drawGuides) {
                int leadingCols = countLeadingColumns(line, tabWidth);
                gc.setStroke(GUIDE_COLOR);
                gc.setLineWidth(1.0);
                for (int col = tabWidth; col <= leadingCols; col += tabWidth) {
                    double gx = Math.floor(textOriginX + (col - tabWidth) * charWidth) + 0.5;
                    if (gx >= gutterOffset && gx < w) {
                        gc.strokeLine(gx, topY, gx, bottomY);
                    }
                }
            }

            if (wsMode != EditorPreferences.WhitespaceMode.NONE && !line.isEmpty()) {
                int trailingStart = trailingWhitespaceStart(line);
                gc.setFill(WS_COLOR);
                gc.setStroke(WS_COLOR);
                int col = 0;
                int limit = Math.min(line.length(), 400);
                for (int i = 0; i < limit; i++) {
                    char ch = line.charAt(i);
                    boolean showHere = wsMode == EditorPreferences.WhitespaceMode.ALL || i >= trailingStart;
                    if (ch == ' ') {
                        if (showHere) {
                            double px = textOriginX + col * charWidth + charWidth * 0.42;
                            if (px >= gutterOffset && px < w) {
                                gc.fillOval(px, midY - 1.0, 2.0, 2.0);
                            }
                        }
                        col++;
                    } else if (ch == '\t') {
                        int advance = tabWidth - (col % tabWidth);
                        if (showHere) {
                            double sx = textOriginX + col * charWidth + 2.0;
                            double ex = textOriginX + (col + advance) * charWidth - 3.0;
                            if (ex > gutterOffset && sx < w && ex > sx + 2) {
                                gc.setLineWidth(1.0);
                                gc.strokeLine(sx, midY, ex, midY);
                                gc.strokeLine(ex - 3, midY - 2.5, ex, midY);
                                gc.strokeLine(ex - 3, midY + 2.5, ex, midY);
                            }
                        }
                        col += advance;
                    } else {
                        col++;
                    }
                }
            }
        }
    }

    private double resolveGutterWidth(int firstParIdx) {
        try {
            Node graphic = codeArea.getParagraphGraphic(firstParIdx);
            if (graphic != null && graphic.getBoundsInParent().getWidth() > 0) {
                return graphic.getBoundsInParent().getWidth();
            }
        } catch (RuntimeException ignored) {
        }
        return 46.0;
    }

    private static int countLeadingColumns(String line, int tabWidth) {
        int cols = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == ' ') {
                cols++;
            } else if (c == '\t') {
                cols += tabWidth - (cols % tabWidth);
            } else {
                break;
            }
        }
        return cols;
    }

    private static int trailingWhitespaceStart(String line) {
        int end = line.length();
        while (end > 0 && (line.charAt(end - 1) == ' ' || line.charAt(end - 1) == '\t')) {
            end--;
        }
        return end;
    }
}
