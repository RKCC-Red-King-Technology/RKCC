package rkcc.studio.editor;

import java.util.Objects;

/**
 * Engine-agnostic editor surface contract allowing future Neovim or alternate editor backends.
 */
public interface EditorSurface {

    void cut();

    void copy();

    void paste();

    void selectAll();

    void undo();

    void redo();

    boolean canUndo();

    boolean canRedo();

    boolean hasSelection();

    void indentSelectionOrLine();

    void unindentSelectionOrLine();

    void duplicateCurrentLine();

    void moveLineUp();

    void moveLineDown();

    void expandSelection();

    void shrinkSelection();

    void toggleLineComment();

    void toggleWordWrap();

    boolean isWordWrap();

    void setWordWrap(boolean wrap);

    void setEditorFontSize(double fontSize);

    void goToLine(int oneBasedLine, int oneBasedColumn);

    void selectRange(int startOffset, int endOffset);

    void replaceRange(int startOffset, int endOffset, String replacement);

    void highlightSearchMatches(java.util.List<SearchEngine.SearchMatch> matches, int activeIndex);

    void clearSearchHighlights();

    String text();

    int caretOffset();

    int selectionStart();

    int selectionEnd();

    void requestEditorFocus();

    default void reloadExternalContent(String newText) {
    }

    default void toggleBlockComment() {
    }

    default void deleteCurrentLine() {
    }

    default void insertLineAbove() {
    }

    default void insertLineBelow() {
    }

    default void jumpToMatchingBracket() {
    }

    default void foldCurrentBlock() {
    }

    default void unfoldCurrentBlock() {
    }

    default void foldAll() {
    }

    default void unfoldAll() {
    }

    default void trimTrailingWhitespace() {
    }

    default void convertIndentationToSpaces() {
    }

    default void convertIndentationToTabs() {
    }
}
