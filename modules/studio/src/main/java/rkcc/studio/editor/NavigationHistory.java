package rkcc.studio.editor;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Browser-style back/forward history of editor locations. */
public final class NavigationHistory {

    public record Location(Path file, int line, int column) {
        public Location {
            Objects.requireNonNull(file, "file");
            file = file.toAbsolutePath().normalize();
        }
    }

    private static final int DEFAULT_MAX_SIZE = 100;

    private final List<Location> entries = new ArrayList<>();
    private final int maxSize;
    private int index = -1;

    public NavigationHistory() {
        this(DEFAULT_MAX_SIZE);
    }

    public NavigationHistory(int maxSize) {
        if (maxSize < 1) {
            throw new IllegalArgumentException("maxSize must be >= 1");
        }
        this.maxSize = maxSize;
    }

    /** Records a new location. Discards any forward history. Ignores duplicates of the current entry. */
    public void record(Location location) {
        Objects.requireNonNull(location, "location");
        if (location.equals(current().orElse(null))) {
            return;
        }
        if (index < entries.size() - 1) {
            entries.subList(index + 1, entries.size()).clear();
        }
        entries.add(location);
        index++;
        if (entries.size() > maxSize) {
            entries.remove(0);
            index--;
        }
    }

    /** Replaces the current entry (use to save the latest cursor position before jumping away). */
    public void updateCurrent(Location location) {
        Objects.requireNonNull(location, "location");
        if (index >= 0) {
            entries.set(index, location);
        } else {
            record(location);
        }
    }

    public Optional<Location> back() {
        if (!canGoBack()) {
            return Optional.empty();
        }
        index--;
        return current();
    }

    public Optional<Location> forward() {
        if (!canGoForward()) {
            return Optional.empty();
        }
        index++;
        return current();
    }

    public boolean canGoBack() {
        return index > 0;
    }

    public boolean canGoForward() {
        return index >= 0 && index < entries.size() - 1;
    }

    public Optional<Location> current() {
        return index >= 0 ? Optional.of(entries.get(index)) : Optional.empty();
    }

    public int size() {
        return entries.size();
    }

    public void clear() {
        entries.clear();
        index = -1;
    }
}