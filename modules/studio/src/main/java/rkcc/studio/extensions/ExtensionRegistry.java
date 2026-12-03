package rkcc.studio.extensions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe registry holding captured and inspected extensions alongside inventory provenance,
 * preserving multiple installed versions cleanly and keeping runtime installation separated.
 */
public final class ExtensionRegistry {

    @FunctionalInterface
    public interface RegistryListener {
        void onInventoryChanged(ExtensionInventory inventory);
    }

    private final List<RegistryListener> listeners = new CopyOnWriteArrayList<>();
    private ExtensionInventory activeInventory = ExtensionInventory.empty();
    private final Map<String, ExtensionDescriptor> descriptorsByInstanceKey = new LinkedHashMap<>();

    public synchronized ExtensionInventory currentInventory() {
        return activeInventory;
    }

    public synchronized List<ExtensionDescriptor> allExtensions() {
        return List.copyOf(descriptorsByInstanceKey.values());
    }

    public synchronized List<ExtensionDescriptor> installedExtensions() {
        return descriptorsByInstanceKey.values().stream()
            .filter(ExtensionDescriptor::installedInRkcc)
            .toList();
    }

    public synchronized Optional<ExtensionDescriptor> findByInstanceKey(String instanceKey) {
        if (instanceKey == null || instanceKey.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(descriptorsByInstanceKey.get(instanceKey));
    }

    public synchronized List<ExtensionDescriptor> findByExtensionId(String extensionId) {
        if (extensionId == null || extensionId.isBlank()) {
            return List.of();
        }
        String needle = extensionId.trim().toLowerCase(java.util.Locale.ROOT);
        List<ExtensionDescriptor> matches = new ArrayList<>();
        for (ExtensionDescriptor d : descriptorsByInstanceKey.values()) {
            if (d.extensionId().equalsIgnoreCase(needle)) {
                matches.add(d);
            }
        }
        return Collections.unmodifiableList(matches);
    }

    public synchronized void replaceInventory(ExtensionInventory inventory) {
        Objects.requireNonNull(inventory, "inventory must not be null");
        this.activeInventory = inventory;
        descriptorsByInstanceKey.clear();
        for (ExtensionDescriptor ext : inventory.extensions()) {
            descriptorsByInstanceKey.put(ext.instanceKey(), ext);
        }
        notifyListeners(inventory);
    }

    public synchronized void clear() {
        replaceInventory(ExtensionInventory.empty());
    }

    public void addListener(RegistryListener listener) {
        Objects.requireNonNull(listener, "listener must not be null");
        listeners.add(listener);
    }

    public void removeListener(RegistryListener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners(ExtensionInventory snapshot) {
        for (RegistryListener listener : listeners) {
            listener.onInventoryChanged(snapshot);
        }
    }
}
