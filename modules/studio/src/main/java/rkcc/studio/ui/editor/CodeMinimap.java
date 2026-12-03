package rkcc.studio.ui.editor;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import rkcc.studio.language.SyntaxStyleToken;
import rkcc.studio.language.SyntaxTokenSpan;
import rkcc.studio.settings.EditorPreferences;

import java.util.List;
import java.util.Objects;

/**
 * Lightweight Canvas-based interactive minimap synchronized with the RichTextFX viewport.
 * Uses strided line sampling so large files render smoothly without allocating per-line JavaFX nodes.
 */
public final class CodeMinimap extends Region {

    private static final Color BG_COLOR = Color.web("#14161D");
    private static final Color VIEWPORT_FILL = Color.web("#A78BFA", 0.14);
    private static final Color VIEWPORT_BORDER = Color.web("#A78BFA", 0.45);

    private final CodeArea codeArea;
    private final VirtualizedScrollPane<CodeArea> scrollPane;
    private final EditorPreferences preferences;
    private final Canvas canvas = new Canvas();

    private String cachedText = "";
    private List<SyntaxTokenSpan> cachedSpans = List.of();
    private boolean dragging = false;

    public CodeMinimap(
        CodeArea codeArea,
        VirtualizedScrollPane<CodeArea> scrollPane,
        EditorPreferences preferences
    ) {
        this.codeArea = Objects.requireNonNull(codeArea, "codeArea must not be null");
        this.scrollPane = Objects.requireNonNull(scrollPane, "scrollPane must not be null");
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");

        getStyleClass().add("editor-minimap-pane");
        getChildren().add(canvas);

        applyPreferences();
        preferences.minimapEnabledProperty().addListener((obs, o, n) -> applyPreferences());
        preferences.minimapWidthProperty().addListener((obs, o, n) -> applyPreferences());

        scrollPane.estimatedScrollYProperty().addListener((obs, o, n) -> redraw());
        scrollPane.totalHeightEstimateProperty().addListener((obs, o, n) -> redraw());

        canvas.setOnMousePressed(this::handleMouseScroll);
        canvas.setOnMouseDragged(e -> {
            dragging = true;
            handleMouseScroll(e);
        });
        canvas.setOnMouseReleased(e -> dragging = false);
    }

    public void updateContent(String text, List<SyntaxTokenSpan> spans) {
        this.cachedText = text != null ? text : "";
        this.cachedSpans = spans != null ? spans : List.of();
        redraw();
    }

    private void applyPreferences() {
        boolean visible = preferences.isMinimapEnabled();
        double w = preferences.minimapWidth();
        setVisible(visible);
        setManaged(visible);
        setMinWidth(visible ? w : 0);
        setPrefWidth(visible ? w : 0);
        setMaxWidth(visible ? w : 0);
        requestLayout();
        redraw();
    }

    @Override
    protected void layoutChildren() {
        double w = getWidth();
        double h = getHeight();
        if (w > 0 && h > 0) {
            canvas.setWidth(w);
            canvas.setHeight(h);
            canvas.relocate(0, 0);
            redraw();
        }
    }

    private void handleMouseScroll(MouseEvent event) {
        if (!preferences.isMinimapEnabled() || canvas.getHeight() <= 0) {
            return;
        }
        Double totalHeight = scrollPane.totalHeightEstimateProperty().getValue();
        double viewportHeight = Math.max(1.0, codeArea.getHeight());
        if (totalHeight == null || totalHeight <= viewportHeight) {
            return;
        }
        int totalLines = Math.max(1, codeArea.getParagraphs().size());
        double lineStep = Math.min(3.0, Math.max(1.0, canvas.getHeight() / totalLines));
        double contentDrawHeight = Math.min(canvas.getHeight(), totalLines * lineStep);
        if (contentDrawHeight <= 0) {
            return;
        }
        double ratio = Math.max(0.0, Math.min(1.0, event.getY() / contentDrawHeight));
        double targetY = Math.max(0.0, (ratio * totalHeight) - (viewportHeight * 0.4));
        double maxScroll = Math.max(0.0, totalHeight - viewportHeight);
        scrollPane.scrollYToPixel(Math.min(maxScroll, targetY));
    }

    public void redraw() {
        if (!preferences.isMinimapEnabled()) {
            return;
        }
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        if (width <= 2 || height <= 2) {
            return;
        }

        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setFill(BG_COLOR);
        gc.fillRect(0, 0, width, height);

        int totalLines = Math.max(1, codeArea.getParagraphs().size());
        int maxRows = Math.max(1, (int) (height / 2.0));
        int stride = Math.max(1, (int) Math.ceil((double) totalLines / maxRows));
        double rowStep = Math.min(3.0, height / Math.max(1.0, Math.ceil((double) totalLines / stride)));

        // Draw compact syntax-colored line glyphs using bounded sampling
        String[] lines = cachedText.isEmpty() ? new String[0] : cachedText.split("\n", -1);
        int lineOffset = 0;
        int spanCursor = 0;
        double maxChars = Math.max(20.0, (width - 10.0) / 1.2);

        for (int lineIdx = 0; lineIdx < lines.length; lineIdx++) {
            String line = lines[lineIdx];
            if (lineIdx % stride == 0) {
                double y = ((double) lineIdx / stride) * rowStep + 2.0;
                if (y >= height - 2.0) {
                    break;
                }
                while (spanCursor < cachedSpans.size() && cachedSpans.get(spanCursor).end() <= lineOffset) {
                    spanCursor++;
                }
                drawMinimapLine(gc, line, lineOffset, y, width, maxChars, spanCursor);
            }
            lineOffset += line.length() + 1;
        }

        // Viewport lens indicator
        Double totalEst = scrollPane.totalHeightEstimateProperty().getValue();
        Double scrollYObj = scrollPane.estimatedScrollYProperty().getValue();
        double viewportH = Math.max(1.0, codeArea.getHeight());
        double totalH = (totalEst != null && totalEst > viewportH) ? totalEst : viewportH;
        double scrollY = scrollYObj != null ? Math.max(0.0, scrollYObj) : 0.0;

        double drawnContentH = Math.min(height, Math.ceil((double) totalLines / stride) * rowStep);
        double lensTop = (scrollY / totalH) * drawnContentH;
        double lensHeight = Math.max(18.0, (viewportH / totalH) * drawnContentH);
        if (lensTop + lensHeight > height) {
            lensTop = Math.max(0.0, height - lensHeight);
        }

        gc.setFill(VIEWPORT_FILL);
        gc.fillRect(0, lensTop, width, lensHeight);
        gc.setStroke(dragging ? Color.web("#C4B5FD", 0.75) : VIEWPORT_BORDER);
        gc.setLineWidth(1.0);
        gc.strokeRect(0.5, lensTop + 0.5, width - 1.0, Math.max(4.0, lensHeight - 1.0));
    }

    private void drawMinimapLine(
        GraphicsContext gc,
        String line,
        int lineStartOffset,
        double y,
        double width,
        double maxChars,
        int startSpanIdx
    ) {
        if (line.isBlank()) {
            return;
        }
        int lineLen = Math.min(line.length(), (int) maxChars);
        int leading = 0;
        while (leading < lineLen && Character.isWhitespace(line.charAt(leading))) {
            leading++;
        }
        if (leading >= lineLen) {
            return;
        }
        Color dominant = Color.web("#9296A5", 0.75);
        int spanIdx = startSpanIdx;
        int lineEndOffset = lineStartOffset + line.length();
        while (spanIdx < cachedSpans.size()) {
            SyntaxTokenSpan s = cachedSpans.get(spanIdx);
            if (s.start() >= lineEndOffset) {
                break;
            }
            if (s.end() > lineStartOffset && s.token() != SyntaxStyleToken.PLAIN) {
                dominant = colorForToken(s.token());
                break;
            }
            spanIdx++;
        }

        double x = Math.min(width - 8.0, 4.0 + leading * 1.15);
        double barLen = Math.min(width - x - 4.0, Math.max(3.0, (lineLen - leading) * 1.15));
        if (barLen > 0) {
            gc.setFill(dominant);
            gc.fillRect(x, y, barLen, 1.8);
        }
    }

    private static Color colorForToken(SyntaxStyleToken token) {
        return switch (token) {
            case KEYWORD, TAG, HEADING -> Color.web("#C4B5FD", 0.85);
            case STRING, CHAR -> Color.web("#7DD3A5", 0.85);
            case NUMBER, BOOLEAN, ANNOTATION, ESCAPE -> Color.web("#F6C177", 0.85);
            case FUNCTION, ATTRIBUTE, JSON_KEY -> Color.web("#82AAFF", 0.85);
            case TYPE, CLASS_NAME -> Color.web("#67D4D1", 0.85);
            case COMMENT -> Color.web("#858B9C", 0.65);
            case ERROR -> Color.web("#F87171", 0.90);
            default -> Color.web("#E4E4E7", 0.75);
        };
    }
}
