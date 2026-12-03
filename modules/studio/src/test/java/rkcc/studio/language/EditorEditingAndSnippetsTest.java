package rkcc.studio.language;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import rkcc.studio.editor.TextEditOperations;
import rkcc.studio.settings.EditorPreferences;
import rkcc.studio.settings.SessionPersistenceService;
import rkcc.studio.settings.SessionState;
import rkcc.studio.settings.StudioSettings;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class EditorEditingAndSnippetsTest {

    @Test
    void performsBlockCommentsLineDeleteInsertTrimAndIndentationConversion() {
        var block = TextEditOperations.toggleBlockComment("int x = 1;", 0, 10, "/*", "*/");
        assertEquals("/* int x = 1; */", block.text());
        var unblock = TextEditOperations.toggleBlockComment(block.text(), 0, block.text().length(), "/*", "*/");
        assertEquals("int x = 1;", unblock.text());

        var deleted = TextEditOperations.deleteLines("a\nb\nc", 2, 2);
        assertEquals("a\nc", deleted.text());

        var above = TextEditOperations.insertLineAbove("    line1\nline2", 6);
        assertEquals("    \n    line1\nline2", above.text());

        var below = TextEditOperations.insertLineBelow("if (x) {\n}", 8, 4, true, java.util.Set.of("{"));
        assertEquals("if (x) {\n    \n}", below.text());

        var trimmed = TextEditOperations.trimTrailingWhitespace("foo   \nbar\t\n", 3);
        assertEquals("foo\nbar\n", trimmed.text());

        var toSpaces = TextEditOperations.convertIndentationToSpaces("\t\thello", 2);
        assertEquals("    hello", toSpaces.text());

        var toTabs = TextEditOperations.convertIndentationToTabs("    hello", 4);
        assertEquals("\thello", toTabs.text());
    }

    @Test
    void expandsBuiltInLanguageSnippetsWithIndentationAndTabStops() {
        SnippetRegistry registry = new SnippetRegistry();
        assertFalse(registry.snippetsForLanguage("java").isEmpty());
        assertFalse(registry.snippetsForLanguage("python").isEmpty());
        assertFalse(registry.snippetsForLanguage("c").isEmpty());
        assertFalse(registry.snippetsForLanguage("cpp").isEmpty());
        assertFalse(registry.snippetsForLanguage("html").isEmpty());

        CodeSnippet main = registry.searchSnippets("java", "main").get(0);
        SnippetRegistry.ExpandedSnippet expanded = registry.expand(main, "    ");
        assertTrue(expanded.text().contains("public static void main"));
        assertTrue(expanded.text().contains("\n    "));
        assertTrue(expanded.selectionEndOffset() >= expanded.selectionStartOffset());
    }

    @Test
    void persistsAndRestoresMilestone04EditorPreferencesAndSupportsDefaultsReset(@TempDir Path tempDir) throws Exception {
        EditorPreferences prefs = new EditorPreferences();
        prefs.setFontFamily("JetBrains Mono");
        prefs.setLineSpacing(1.5);
        prefs.setShowLineNumbers(false);
        prefs.setRelativeLineNumbers(true);
        prefs.setColumnRuler(100);
        prefs.setMinimapEnabled(false);
        prefs.setMinimapWidth(128);
        prefs.setCodeFoldingEnabled(false);
        prefs.setBracketColorizationEnabled(false);
        prefs.setWhitespaceMode(EditorPreferences.WhitespaceMode.ALL);
        prefs.setStickyScrollEnabled(false);

        SessionPersistenceService persistence = new SessionPersistenceService(tempDir.resolve("session.properties"));
        persistence.save(new SessionState(
            List.of(), List.of(), null, Map.of(),
            true, 270.0, false, 1440.0, 900.0, false,
            15.0, true, 2, false, true, true,
            SessionState.EditorPreferenceSnapshot.from(prefs)
        ));

        SessionState restored = persistence.load(StudioSettings.defaults());
        assertEquals("JetBrains Mono", restored.editorPrefs().fontFamily());
        assertEquals(1.5, restored.editorPrefs().lineSpacing());
        assertFalse(restored.editorPrefs().showLineNumbers());
        assertTrue(restored.editorPrefs().relativeLineNumbers());
        assertEquals(100, restored.editorPrefs().columnRuler());
        assertFalse(restored.editorPrefs().minimapEnabled());
        assertEquals(128, restored.editorPrefs().minimapWidth());
        assertFalse(restored.editorPrefs().codeFoldingEnabled());
        assertFalse(restored.editorPrefs().bracketColorizationEnabled());
        assertEquals(EditorPreferences.WhitespaceMode.ALL, restored.editorPrefs().whitespaceMode());
        assertFalse(restored.editorPrefs().stickyScrollEnabled());

        prefs.restoreDefaults();
        assertEquals(EditorPreferences.DEFAULT_FONT_FAMILY, prefs.fontFamily());
        assertTrue(prefs.isMinimapEnabled());
        assertEquals(EditorPreferences.WhitespaceMode.NONE, prefs.whitespaceMode());
    }
}
