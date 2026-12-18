package rkcc.studio.ui.extensions;

import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.TextArea;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import rkcc.studio.marketplace.MarketplaceHttpClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure JavaFX script-free Markdown renderer for untrusted Open VSX README and CHANGELOG content.
 * Eliminates WebView JS/HTML injection, blocks unsafe URL schemes (file:, javascript:, data:),
 * ignores inline HTML tags, and loads bounded raster images asynchronously via MarketplaceIconLoader.
 */
public final class MarketplaceMarkdownRenderer {

    private static final int MAX_LINES = 1500;
    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern UNORDERED_LIST = Pattern.compile("^\\s{0,6}[-*+]\\s+(.*)$");
    private static final Pattern ORDERED_LIST = Pattern.compile("^\\s{0,6}(\\d+\\.)\\s+(.*)$");
    private static final Pattern IMAGE_LINE = Pattern.compile("^!\\[([^\\]]*)\\]\\(([^)\\s]+)(?:\\s+\"[^\"]*\")?\\)$");
    private static final Pattern INLINE_TOKEN = Pattern.compile(
        "`([^`]+)`|\\[([^\\]]+)\\]\\(([^)\\s]+)\\)|\\*\\*([^*]+)\\*\\*|__([^_]+)__|\\*([^*]+)\\*"
    );
    private static final Pattern STRIP_HTML_TAGS = Pattern.compile("<[^>]+>");

    private MarketplaceMarkdownRenderer() {
    }

    public static VBox render(
        String rawMarkdown,
        String emptyMessage,
        MarketplaceIconLoader iconLoader,
        Consumer<String> onLinkClicked
    ) {
        VBox container = new VBox(8);
        container.getStyleClass().add("marketplace-markdown");
        container.setPadding(new Insets(4, 2, 10, 2));

        if (rawMarkdown == null || rawMarkdown.isBlank()) {
            Label empty = new Label(emptyMessage == null || emptyMessage.isBlank()
                ? "Documentation is not available for this extension version."
                : emptyMessage);
            empty.getStyleClass().add("empty-state-body");
            empty.setWrapText(true);
            container.getChildren().add(empty);
            return container;
        }

        String sanitized = rawMarkdown.replace("\r\n", "\n").replace("\r", "\n");
        String[] lines = sanitized.split("\n", -1);
        int limit = Math.min(lines.length, MAX_LINES);

        boolean inFence = false;
        StringBuilder fenceBuf = new StringBuilder();
        StringBuilder paraBuf = new StringBuilder();

        int i = 0;
        while (i < limit) {
            String line = lines[i];
            String trimmed = line.trim();

            if (trimmed.startsWith("```")) {
                flushParagraph(container, paraBuf, onLinkClicked);
                if (!inFence) {
                    inFence = true;
                    fenceBuf.setLength(0);
                } else {
                    addCodeBlock(container, fenceBuf.toString());
                    inFence = false;
                    fenceBuf.setLength(0);
                }
                i++;
                continue;
            }

            if (inFence) {
                if (fenceBuf.length() > 0) {
                    fenceBuf.append('\n');
                }
                fenceBuf.append(line);
                i++;
                continue;
            }

            if (trimmed.isEmpty()) {
                flushParagraph(container, paraBuf, onLinkClicked);
                i++;
                continue;
            }

            // Table detection (header row + separator row)
            if (trimmed.startsWith("|") && i + 1 < limit && isTableSeparator(lines[i + 1].trim())) {
                flushParagraph(container, paraBuf, onLinkClicked);
                List<String> tableLines = new ArrayList<>();
                tableLines.add(trimmed);
                i += 2; // skip separator
                while (i < limit && lines[i].trim().startsWith("|")) {
                    tableLines.add(lines[i].trim());
                    i++;
                }
                addTable(container, tableLines, onLinkClicked);
                continue;
            }

            // Horizontal rule
            if (trimmed.equals("---") || trimmed.equals("***") || trimmed.equals("___")) {
                flushParagraph(container, paraBuf, onLinkClicked);
                container.getChildren().add(new Separator());
                i++;
                continue;
            }

            // Heading
            Matcher hm = HEADING.matcher(trimmed);
            if (hm.matches()) {
                flushParagraph(container, paraBuf, onLinkClicked);
                int level = hm.group(1).length();
                addHeading(container, level, cleanInlineHtml(hm.group(2)), onLinkClicked);
                i++;
                continue;
            }

            // Standalone image line
            Matcher im = IMAGE_LINE.matcher(trimmed);
            if (im.matches()) {
                flushParagraph(container, paraBuf, onLinkClicked);
                addImageOrAlt(container, im.group(1), im.group(2), iconLoader);
                i++;
                continue;
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                flushParagraph(container, paraBuf, onLinkClicked);
                String quoteText = cleanInlineHtml(trimmed.substring(1).trim());
                HBox quoteBox = new HBox();
                quoteBox.getStyleClass().add("marketplace-md-quote");
                quoteBox.setPadding(new Insets(4, 10, 4, 10));
                TextFlow flow = buildInlineFlow(quoteText, "marketplace-md-text", onLinkClicked);
                quoteBox.getChildren().add(flow);
                container.getChildren().add(quoteBox);
                i++;
                continue;
            }

            // Unordered list item
            Matcher ulm = UNORDERED_LIST.matcher(line);
            if (ulm.matches()) {
                flushParagraph(container, paraBuf, onLinkClicked);
                addListItem(container, "•", cleanInlineHtml(ulm.group(1)), onLinkClicked);
                i++;
                continue;
            }

            // Ordered list item
            Matcher olm = ORDERED_LIST.matcher(line);
            if (olm.matches()) {
                flushParagraph(container, paraBuf, onLinkClicked);
                addListItem(container, olm.group(1), cleanInlineHtml(olm.group(2)), onLinkClicked);
                i++;
                continue;
            }

            // Strip pure HTML comment/tag lines without executing or printing raw scripts
            if (trimmed.startsWith("<!--") || (trimmed.startsWith("<") && trimmed.endsWith(">"))) {
                i++;
                continue;
            }

            if (paraBuf.length() > 0) {
                paraBuf.append(' ');
            }
            paraBuf.append(cleanInlineHtml(trimmed));
            i++;
        }

        if (inFence && fenceBuf.length() > 0) {
            addCodeBlock(container, fenceBuf.toString());
        }
        flushParagraph(container, paraBuf, onLinkClicked);

        if (lines.length > MAX_LINES) {
            Label trunc = new Label("... Documentation truncated at " + MAX_LINES + " lines for responsiveness.");
            trunc.getStyleClass().add("empty-state-body");
            container.getChildren().add(trunc);
        }
        return container;
    }

    public static String sanitizeLinkUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return "";
        }
        String trimmed = rawUrl.trim();
        try {
            return MarketplaceHttpClient.validatePermittedUrl(trimmed, false).toString();
        } catch (Exception ex) {
            return "";
        }
    }

    private static void flushParagraph(VBox container, StringBuilder buf, Consumer<String> onLinkClicked) {
        if (buf.length() == 0) {
            return;
        }
        String text = buf.toString().trim();
        buf.setLength(0);
        if (!text.isEmpty()) {
            TextFlow flow = buildInlineFlow(text, "marketplace-md-text", onLinkClicked);
            container.getChildren().add(flow);
        }
    }

    private static void addHeading(VBox container, int level, String text, Consumer<String> onLinkClicked) {
        String cssClass = level <= 2 ? "marketplace-md-h1" : "marketplace-md-h2";
        TextFlow flow = buildInlineFlow(text, cssClass, onLinkClicked);
        flow.setPadding(new Insets(level == 1 ? 6 : 4, 0, 2, 0));
        container.getChildren().add(flow);
    }

    private static void addListItem(VBox container, String bullet, String text, Consumer<String> onLinkClicked) {
        Label marker = new Label(bullet);
        marker.getStyleClass().add("marketplace-md-bullet");
        marker.setMinWidth(18);
        TextFlow flow = buildInlineFlow(text, "marketplace-md-text", onLinkClicked);
        HBox row = new HBox(6, marker, flow);
        row.setPadding(new Insets(0, 0, 0, 8));
        HBox.setHgrow(flow, Priority.ALWAYS);
        container.getChildren().add(row);
    }

    private static void addCodeBlock(VBox container, String code) {
        TextArea area = new TextArea(code);
        area.setEditable(false);
        area.setWrapText(false);
        area.getStyleClass().add("ext-manifest-code");
        int rows = Math.min(18, Math.max(2, code.split("\n", -1).length));
        area.setPrefRowCount(rows);
        area.setMinHeight(rows * 17.5 + 14);
        area.setMaxHeight(340);
        container.getChildren().add(area);
    }

    private static void addImageOrAlt(
        VBox container,
        String alt,
        String rawUrl,
        MarketplaceIconLoader iconLoader
    ) {
        String safeUrl = sanitizeLinkUrl(rawUrl);
        Label caption = new Label((alt == null || alt.isBlank()) ? "[External image]" : "[Image: " + alt + "]");
        caption.getStyleClass().add("empty-state-body");
        if (safeUrl.isEmpty() || iconLoader == null) {
            container.getChildren().add(caption);
            return;
        }
        VBox holder = new VBox(4, caption);
        container.getChildren().add(holder);
        iconLoader.loadIconAsync(safeUrl, 160, (ImageView iv) -> {
            iv.setFitWidth(280);
            iv.setFitHeight(140);
            holder.getChildren().setAll(iv);
        });
    }

    private static void addTable(VBox container, List<String> rows, Consumer<String> onLinkClicked) {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("marketplace-md-table");
        grid.setHgap(10);
        grid.setVgap(5);
        grid.setPadding(new Insets(6));

        int maxCols = 0;
        for (int r = 0; r < rows.size(); r++) {
            String[] cells = splitTableRow(rows.get(r));
            maxCols = Math.max(maxCols, cells.length);
            for (int c = 0; c < cells.length; c++) {
                String cls = (r == 0) ? "marketplace-md-h2" : "marketplace-md-text";
                TextFlow cellFlow = buildInlineFlow(cleanInlineHtml(cells[c]), cls, onLinkClicked);
                grid.add(cellFlow, c, r);
            }
        }
        for (int c = 0; c < maxCols; c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setHgrow(Priority.SOMETIMES);
            grid.getColumnConstraints().add(cc);
        }
        container.getChildren().add(grid);
    }

    private static TextFlow buildInlineFlow(String text, String baseStyleClass, Consumer<String> onLinkClicked) {
        TextFlow flow = new TextFlow();
        Matcher m = INLINE_TOKEN.matcher(text);
        int cursor = 0;
        while (m.find()) {
            if (m.start() > cursor) {
                flow.getChildren().add(styledText(text.substring(cursor, m.start()), baseStyleClass));
            }
            if (m.group(1) != null) {
                // inline code
                flow.getChildren().add(styledText(m.group(1), "marketplace-md-inline-code"));
            } else if (m.group(2) != null && m.group(3) != null) {
                // markdown link
                String label = m.group(2);
                String safeHref = sanitizeLinkUrl(m.group(3));
                if (!safeHref.isEmpty() && onLinkClicked != null) {
                    Hyperlink link = new Hyperlink(label);
                    link.getStyleClass().add("marketplace-md-link");
                    link.setOnAction(e -> onLinkClicked.accept(safeHref));
                    flow.getChildren().add(link);
                } else {
                    flow.getChildren().add(styledText(label, baseStyleClass));
                }
            } else if (m.group(4) != null || m.group(5) != null) {
                String bold = m.group(4) != null ? m.group(4) : m.group(5);
                flow.getChildren().add(styledText(bold, "marketplace-md-bold"));
            } else if (m.group(6) != null) {
                flow.getChildren().add(styledText(m.group(6), "marketplace-md-italic"));
            }
            cursor = m.end();
        }
        if (cursor < text.length()) {
            flow.getChildren().add(styledText(text.substring(cursor), baseStyleClass));
        }
        return flow;
    }

    private static Text styledText(String raw, String styleClass) {
        Text t = new Text(raw);
        t.getStyleClass().add(styleClass);
        return t;
    }

    private static boolean isTableSeparator(String trimmed) {
        if (!trimmed.startsWith("|")) {
            return false;
        }
        String inner = trimmed.replace("|", "").replace(":", "").replace("-", "").trim();
        return inner.isEmpty() && trimmed.contains("-");
    }

    private static String[] splitTableRow(String trimmed) {
        String core = trimmed;
        if (core.startsWith("|")) {
            core = core.substring(1);
        }
        if (core.endsWith("|")) {
            core = core.substring(0, core.length() - 1);
        }
        String[] parts = core.split("\\|");
        for (int i = 0; i < parts.length; i++) {
            parts[i] = parts[i].trim();
        }
        return parts;
    }

    private static String cleanInlineHtml(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        // Strip raw inline HTML tags defensively while keeping plain readable content
        String stripped = STRIP_HTML_TAGS.matcher(raw).replaceAll("");
        return stripped
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'");
    }
}
