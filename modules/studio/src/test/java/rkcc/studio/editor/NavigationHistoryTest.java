package rkcc.studio.editor;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import rkcc.studio.editor.NavigationHistory.Location;

class NavigationHistoryTest {

    private static Location loc(String file, int line, int col) {
        return new Location(Path.of(file), line, col);
    }

    @Test
    void emptyHistoryHasNothingToNavigate() {
        NavigationHistory h = new NavigationHistory();
        assertFalse(h.canGoBack());
        assertFalse(h.canGoForward());
        assertTrue(h.back().isEmpty());
        assertTrue(h.forward().isEmpty());
        assertTrue(h.current().isEmpty());
    }

    @Test
    void singleEntryCannotGoBack() {
        NavigationHistory h = new NavigationHistory();
        h.record(loc("Main.java", 10, 5));
        assertFalse(h.canGoBack());
        assertTrue(h.back().isEmpty());
    }

    @Test
    void backReturnsPreviousLocation() {
        NavigationHistory h = new NavigationHistory();
        h.record(loc("Main.java", 10, 5));
        h.record(loc("Main.java", 50, 2));
        assertEquals(loc("Main.java", 10, 5), h.back().orElseThrow());
        assertTrue(h.canGoForward());
    }

    @Test
    void forwardReturnsNextLocation() {
        NavigationHistory h = new NavigationHistory();
        h.record(loc("Main.java", 10, 5));
        h.record(loc("Main.java", 50, 2));
        h.back();
        assertEquals(loc("Main.java", 50, 2), h.forward().orElseThrow());
        assertFalse(h.canGoForward());
        assertTrue(h.forward().isEmpty());
    }

    @Test
    void newNavigationAfterBackDiscardsForwardHistory() {
        NavigationHistory h = new NavigationHistory();
        h.record(loc("Main.java", 10, 5));
        h.record(loc("Main.java", 50, 2));
        h.record(loc("Main.java", 85, 8));
        h.back();
        h.back();
        h.record(loc("Calculator.java", 20, 1));
        assertFalse(h.canGoForward());
        assertEquals(2, h.size());
    }

    @Test
    void duplicateOfCurrentIsIgnored() {
        NavigationHistory h = new NavigationHistory();
        h.record(loc("Main.java", 10, 5));
        h.record(loc("Main.java", 10, 5));
        assertEquals(1, h.size());
    }

    @Test
    void updateCurrentReplacesLatestEntry() {
        NavigationHistory h = new NavigationHistory();
        h.record(loc("Main.java", 10, 5));
        h.updateCurrent(loc("Main.java", 12, 1));
        assertEquals(1, h.size());
        assertEquals(loc("Main.java", 12, 1), h.current().orElseThrow());
    }

    @Test
    void oldestEntriesAreDroppedWhenFull() {
        NavigationHistory h = new NavigationHistory(3);
        for (int i = 1; i <= 5; i++) {
            h.record(loc("Main.java", i, 1));
        }
        assertEquals(3, h.size());
        h.back();
        h.back();
        assertEquals(loc("Main.java", 3, 1), h.current().orElseThrow());
        assertFalse(h.canGoBack());
    }
}