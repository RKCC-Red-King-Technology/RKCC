package rkcc.studio.ui.editor;

import javafx.scene.control.Button;
import javafx.scene.layout.VBox;
import rkcc.studio.language.LanguageDefinition;
import rkcc.studio.language.StructureNavigator;
import rkcc.studio.settings.EditorPreferences;

import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Lightweight Sticky Scroll bar pinning enclosing lexical class, method, or Markdown
 * section headers when scrolled into nested code blocks.
 */
public final class StickyScrollHeader extends VBox {

    private final EditorPreferences preferences;
    private final IntConsumer onJumpToLineZeroBased;

    private List<StructureNavigator.StickyScope> lastRendered = List.of();

    public StickyScrollHeader(EditorPreferences preferences, IntConsumer onJumpToLineZeroBased) {
        this.preferences = Objects.requireNonNull(preferences, "preferences must not be null");
        this.onJumpToLineZeroBased = Objects.requireNonNull(onJumpToLineZeroBased, "onJumpToLineZeroBased must not be null");

        getStyleClass().add("sticky-scroll-header");
        setFillWidth(true);
        hide();
    }

    public void update(String text, int topVisibleLine, LanguageDefinition language) {
        if (!preferences.isStickyScrollEnabled() || topVisibleLine <= 0 || !StructureNavigator.supportsStructure(language)) {
            hide();
            return;
        }
        List<StructureNavigator.StickyScope> scopes = StructureNavigator.enclosingScopesAtLine(text, topVisibleLine, language);
        if (scopes.isEmpty()) {
            hide();
            return;
        }
        if (scopes.equals(lastRendered) && isVisible()) {
            return;
        }
        lastRendered = scopes;
        getChildren().clear();
        for (int i = 0; i < scopes.size(); i++) {
            StructureNavigator.StickyScope scope = scopes.get(i);
            String indentPrefix = "  ".repeat(i);
            Button row = new Button(indentPrefix + scope.label());
            row.setMnemonicParsing(false);
            row.setMaxWidth(Double.MAX_VALUE);
            row.getStyleClass().add("sticky-scope-row");
            row.setOnAction(e -> onJumpToLineZeroBased.accept(scope.lineIndex()));
            getChildren().add(row);
        }
        setVisible(true);
        setManaged(true);
    }

    public void hide() {
        if (!lastRendered.isEmpty()) {
            lastRendered = List.of();
        }
        getChildren().clear();
        setVisible(false);
        setManaged(false);
    }
}
