package rkcc.studio.extensions;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe in-memory registry tracking extensions installed into RKCC Studio's own storage,
 * keeping installed/enabled/active states completely separate from discovered VS Code inventories.
 */
public final class InstalledExtensionRegistry {

    @FunctionalInterface
    public interface InstalledRegistryListener {
        void onInstalledChanged(List<InstalledExtension> installedExtensions);
    }

    private final List<InstalledRegistryListener> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, InstalledExtension> installedById = new LinkedHashMap<>();

    public synchronized List<InstalledExtension> allInstalled() {
        return List.copyOf(installedById.values());
    }

    public synchronized List<InstalledExtension> enabledExtensions() {
        return installedById.values().stream()
            .filter(InstalledExtension::enabled)
            .toList();
    }

    public synchronized List<InstalledExtension> disabledExtensions() {
        return installedById.values().stream()
            .filter(ext -> !ext.enabled())
            .toList();
    }

    public synchronized Optional<InstalledExtension> findById(String extensionId) {
        if (extensionId == null || extensionId.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(installedById.get(extensionId.trim().toLowerCase(Locale.ROOT)));
    }

    public synchronized Set<String> installedIds() {
        return Set.copyOf(installedById.keySet());
    }

    public synchronized Map<String, List<String>> dependencyGraph() {
        Map<String, List<String>> graph = new LinkedHashMap<>();
        for (InstalledExtension ext : installedById.values()) {
            graph.put(ext.extensionId(), ext.manifest().extensionDependencies());
        }
        return graph;
    }

    public synchronized void replaceAll(List<InstalledExtension> entries) {
        Objects.requireNonNull(entries, "entries must not be null");
        installedById.clear();
        for (InstalledExtension entry : entries) {
            installedById.put(entry.extensionId().toLowerCase(Locale.ROOT), entry);
        }
        notifyListeners();
    }

    public synchronized void put(InstalledExtension entry) {
        Objects.requireNonNull(entry, "entry must not be null");
        installedById.put(entry.extensionId().toLowerCase(Locale.ROOT), entry);
        notifyListeners();
    }

    public synchronized boolean remove(String extensionId) {
        if (extensionId == null || extensionId.isBlank()) {
            return false;
        }
        InstalledExtension removed = installedById.remove(extensionId.trim().toLowerCase(Locale.ROOT));
        if (removed != null) {
            notifyListeners();
            return true;
        }
        return false;
    }

    public synchronized List<ExtensionDescriptor> toDescriptors() {
        List<ExtensionDescriptor> list = new ArrayList<>(installedById.size());
        for (InstalledExtension ext : installedById.values()) {
            list.add(ext.toDescriptor());
        }
        return list;
    }

    public void addListener(InstalledRegistryListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        listeners.add(listener);
    }

    public void removeListener(InstalledRegistryListener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        List<InstalledExtension> snapshot = List.copyOf(installedById.values());
        for (InstalledRegistryListener listener : listeners) {
            listener.onInstalledChanged(snapshot);
        }
    }
}
