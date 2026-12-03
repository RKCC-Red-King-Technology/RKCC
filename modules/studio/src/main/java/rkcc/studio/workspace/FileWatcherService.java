package rkcc.studio.workspace;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Debounced background {@link WatchService} monitor for expanded directories and open files.
 */
public final class FileWatcherService implements Closeable {

    public record WatchBatch(
        Set<Path> affectedDirectories,
        Set<Path> structuralChanges,
        Set<Path> modifiedFiles
    ) {
    }

    private final long debounceMillis;
    private final Consumer<WatchBatch> onBatch;
    private final WatchService watchService;
    private final Map<WatchKey, Path> keyToDir = new ConcurrentHashMap<>();
    private final Map<Path, WatchKey> dirToKey = new ConcurrentHashMap<>();
    private final ScheduledExecutorService debouncer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "rkcc-watch-debouncer");
        t.setDaemon(true);
        return t;
    });
    private final Thread pollerThread;

    private final Object batchLock = new Object();
    private final Set<Path> pendingDirs = new LinkedHashSet<>();
    private final Set<Path> pendingStructural = new LinkedHashSet<>();
    private final Set<Path> pendingModified = new LinkedHashSet<>();
    private ScheduledFuture<?> pendingFlush;
    private volatile boolean closed;

    public FileWatcherService(Consumer<WatchBatch> onBatch) throws IOException {
        this(250L, onBatch);
    }

    public FileWatcherService(long debounceMillis, Consumer<WatchBatch> onBatch) throws IOException {
        this.debounceMillis = Math.max(25L, debounceMillis);
        this.onBatch = Objects.requireNonNull(onBatch, "onBatch must not be null");
        this.watchService = FileSystems.getDefault().newWatchService();
        this.pollerThread = new Thread(this::pollLoop, "rkcc-file-watcher");
        this.pollerThread.setDaemon(true);
        this.pollerThread.start();
    }

    public void watchDirectory(Path directory) {
        if (closed || directory == null) {
            return;
        }
        Path normalized = directory.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalized) || dirToKey.containsKey(normalized)) {
            return;
        }
        try {
            WatchKey key = normalized.register(
                watchService,
                StandardWatchEventKinds.ENTRY_CREATE,
                StandardWatchEventKinds.ENTRY_DELETE,
                StandardWatchEventKinds.ENTRY_MODIFY
            );
            keyToDir.put(key, normalized);
            dirToKey.put(normalized, key);
        } catch (IOException ignored) {
            // Inaccessible directories are ignored safely without disrupting explorer usage
        }
    }

    public void unwatchDirectory(Path directory) {
        if (directory == null) {
            return;
        }
        Path normalized = directory.toAbsolutePath().normalize();
        WatchKey key = dirToKey.remove(normalized);
        if (key != null) {
            keyToDir.remove(key);
            key.cancel();
        }
    }

    public void clearWatches() {
        for (WatchKey key : new HashMap<>(keyToDir).keySet()) {
            key.cancel();
        }
        keyToDir.clear();
        dirToKey.clear();
    }

    public int watchedDirectoryCount() {
        return dirToKey.size();
    }

    private void pollLoop() {
        while (!closed) {
            WatchKey key;
            try {
                key = watchService.take();
            } catch (InterruptedException | ClosedWatchServiceException ex) {
                break;
            }
            Path dir = keyToDir.get(key);
            if (dir != null) {
                for (WatchEvent<?> event : key.pollEvents()) {
                    WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        recordEvent(dir, dir, true);
                        continue;
                    }
                    Object ctx = event.context();
                    if (ctx instanceof Path rel) {
                        Path fullPath = dir.resolve(rel).toAbsolutePath().normalize();
                        boolean structural = kind == StandardWatchEventKinds.ENTRY_CREATE
                            || kind == StandardWatchEventKinds.ENTRY_DELETE;
                        recordEvent(dir, fullPath, structural);
                    }
                }
            }
            boolean valid = key.reset();
            if (!valid && dir != null) {
                keyToDir.remove(key);
                dirToKey.remove(dir);
            }
        }
    }

    private void recordEvent(Path dir, Path target, boolean structural) {
        synchronized (batchLock) {
            pendingDirs.add(dir);
            if (structural) {
                pendingStructural.add(target);
            } else {
                pendingModified.add(target);
            }
            if (pendingFlush != null) {
                pendingFlush.cancel(false);
            }
            pendingFlush = debouncer.schedule(this::flushBatch, debounceMillis, TimeUnit.MILLISECONDS);
        }
    }

    private void flushBatch() {
        WatchBatch batch;
        synchronized (batchLock) {
            if (closed || (pendingDirs.isEmpty() && pendingModified.isEmpty())) {
                return;
            }
            batch = new WatchBatch(
                Collections.unmodifiableSet(new LinkedHashSet<>(pendingDirs)),
                Collections.unmodifiableSet(new LinkedHashSet<>(pendingStructural)),
                Collections.unmodifiableSet(new LinkedHashSet<>(pendingModified))
            );
            pendingDirs.clear();
            pendingStructural.clear();
            pendingModified.clear();
            pendingFlush = null;
        }
        onBatch.accept(batch);
    }

    @Override
    public void close() {
        closed = true;
        clearWatches();
        try {
            watchService.close();
        } catch (IOException ignored) {
        }
        debouncer.shutdownNow();
        pollerThread.interrupt();
    }
}
