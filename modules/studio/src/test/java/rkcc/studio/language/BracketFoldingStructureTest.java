package rkcc.studio.language;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BracketFoldingStructureTest {

    @Test
    void matchesBracketsIgnoresCommentsStringsAndDetectsUnmatched() {
        LanguageDefinition java = new LanguageRegistry().getOrPlainText("java");
        String code = """
            class A {
                String s = "({["; // }
                void f(int x) { }
            }
            """;
        var spans = java.tokenizer().tokenize(code);
        int openClassBrace = code.indexOf('{');
        int closeClassBrace = code.lastIndexOf('}');

        BracketMatcher.MatchResult match = BracketMatcher.findMatchAtCaret(code, openClassBrace + 1, java, spans);
        assertTrue(match.matched());
        assertEquals(openClassBrace, match.primaryOffset());
        assertEquals(closeClassBrace, match.partnerOffset());

        var jump = BracketMatcher.jumpTargetForCaret(code, openClassBrace + 1, java, spans);
        assertTrue(jump.isPresent());
        assertEquals(closeClassBrace, jump.getAsInt());

        String broken = "void f( {";
        BracketMatcher.MatchResult unmatched = BracketMatcher.findMatchAtCaret(broken, broken.indexOf('(') + 1, java, List.of());
        assertFalse(unmatched.matched());
        assertEquals(broken.indexOf('('), unmatched.unmatchedOffset());
    }

    @Test
    void autoClosesPairsWrapsSelectionsSkipsClosersAndDeletesEmptyPairs() {
        LanguageDefinition java = new LanguageRegistry().getOrPlainText("java");

        var openParen = AutoClosingEditHelper.handleTypedCharacter("", 0, 0, "(", java, List.of(), true);
        assertTrue(openParen.handled());
        assertEquals("()", openParen.replacement());
        assertEquals(1, openParen.newSelectionStart());

        var wrapSel = AutoClosingEditHelper.handleTypedCharacter("hello", 0, 5, "\"", java, List.of(), true);
        assertTrue(wrapSel.handled());
        assertEquals("\"hello\"", wrapSel.replacement());

        var skipClose = AutoClosingEditHelper.handleTypedCharacter("()", 1, 1, ")", java, List.of(), true);
        assertTrue(skipClose.handled());
        assertEquals("", skipClose.replacement());
        assertEquals(2, skipClose.newSelectionStart());

        var backspacePair = AutoClosingEditHelper.handleBackspacePairDelete("{}", 1, 1, java, true);
        assertTrue(backspacePair.handled());
        assertEquals("", backspacePair.replacement());
        assertEquals(0, backspacePair.replaceStart());
        assertEquals(2, backspacePair.replaceEnd());

        // Apostrophe inside English contraction must not auto-close
        var contraction = AutoClosingEditHelper.handleTypedCharacter("don", 3, 3, "'", java, List.of(), true);
        assertFalse(contraction.handled());
    }

    @Test
    void detectsBraceIndentationAndMarkdownFoldRegionsAndStickyScopes() {
        LanguageRegistry reg = new LanguageRegistry();

        LanguageDefinition java = reg.getOrPlainText("java");
        String javaSrc = """
            public class Engine {
                void compile() {
                    int x = 1;
                    int y = 2;
                }
            }
            """;
        var javaFolds = FoldingEngine.computeFoldRegions(javaSrc, java, java.tokenizer().tokenize(javaSrc));
        assertEquals(2, javaFolds.size());
        assertEquals(0, javaFolds.get(0).startLine());
        assertEquals(5, javaFolds.get(0).endLine());

        var scopes = StructureNavigator.enclosingScopesAtLine(javaSrc, 3, java);
        assertEquals(2, scopes.size());
        assertTrue(scopes.get(0).label().contains("class Engine"));
        assertTrue(scopes.get(1).label().contains("void compile()"));

        LanguageDefinition python = reg.getOrPlainText("python");
        String pySrc = """
            class Analyzer:
                def run(self):
                    x = 1
                    return x
            """;
        var pyFolds = FoldingEngine.computeFoldRegions(pySrc, python, List.of());
        assertEquals(2, pyFolds.size());
        assertEquals(2, StructureNavigator.enclosingScopesAtLine(pySrc, 3, python).size());

        LanguageDefinition md = reg.getOrPlainText("markdown");
        String mdSrc = "# Chapter\nintro\n## Section\nbody\n";
        var mdFolds = FoldingEngine.computeFoldRegions(mdSrc, md, List.of());
        assertEquals(2, mdFolds.size());

        assertTrue(StructureNavigator.enclosingScopesAtLine("{\"a\": 1}", 0, reg.getOrPlainText("json")).isEmpty());
    }
}
