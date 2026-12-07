package extension;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Job: keep the extension list and handle capturing, saving, adding and removing. */
public class ExtensionManager {
    private final ExtensionCapture capture;
    private final ExtensionStore store;
    private final List<ExtensionInfo> extensions = new ArrayList<>();
    private String message = "Ready";

    public ExtensionManager(String jsonPath) {
        this.capture = new ExtensionCapture();
        this.store = new ExtensionStore(jsonPath);
    }

    public synchronized boolean loadSaved() {
        List<ExtensionInfo> saved = store.load();

        if (!store.isOk()) {
            message = store.getMessage();
            if (store.fileExists()) {
                backupFile();
            }
            return false;
        }
        extensions.clear();
        extensions.addAll(saved);
        message = store.getMessage();
        return true;
    }

    private void backupFile() {
        File file = new File(store.getFilePath());
        File backup = new File(store.getFilePath() + ".bak");

        try {
            Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
            message = message + " (backup saved as .bak)";
        }
        catch (IOException e) {
            message = message + " (backup failed)";
        }
    }

    public boolean refreshFromVsCode() {

        boolean captured = capture.capture();

        synchronized (this) {
            if (!captured) {
                message = capture.getMessage();
                return false;
            }
            List<ExtensionInfo> oldList = new ArrayList<>(extensions);
            extensions.clear();
            extensions.addAll(capture.getExtensions());

            if (!store.save(extensions)) {
                extensions.clear();
                extensions.addAll(oldList);
                message = store.getMessage();
                return false;
            }
            message = "Captured " + extensions.size() + " extensions from VS Code and saved them.";
            return true;
        }
    }

    public synchronized boolean add(String id, String version) {
        String cleanId = (id == null) ? "" : id.trim();
        String cleanVersion = (version == null) ? "" : version.trim();

        if (!isValidId(cleanId)) {
            message = "Invalid id. Use the form publisher.name, for example ms-python.python";
            return false;
        }

        if (!isValidVersion(cleanVersion)) {
            message = "Invalid version. Use letters, digits and . - + _ only, for example 1.2.3";
            return false;
        }

        if (indexOf(cleanId) != -1) {
            message = cleanId + " is already in the list.";
            return false;
        }

        ExtensionInfo info = new ExtensionInfo(cleanId, cleanVersion);
        extensions.add(info);

        if (!store.save(extensions)) {
            extensions.remove(info);
            message = store.getMessage();
            return false;
        }

        message = "Added " + cleanId;
        return true;
    }
    public synchronized boolean remove(String id) {
        int index = indexOf(id);

        if (index == -1) {
            message = "Extension not found: " + id;
            return false;
        }

        ExtensionInfo removed = extensions.remove(index);

        if (!store.save(extensions)) {
            extensions.add(index, removed);
            message = store.getMessage();
            return false;
        }

        message = "Removed " + removed.getId();
        return true;
    }

    public boolean isValidId(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]+(\\.[A-Za-z0-9_-]+)+");
    }

    public boolean isValidVersion(String version) {
        return version != null && version.matches("[A-Za-z0-9._+-]*");
    }

    private int indexOf(String id) {
        if (id == null) {
            return -1;
        }

        for (int i = 0; i < extensions.size(); i++) {
            if (extensions.get(i).getId().equalsIgnoreCase(id.trim())) {
                return i;
            }
        }
        return -1;
    }

    public synchronized List<ExtensionInfo> getExtensions() {
        return new ArrayList<>(extensions);
    }
    public synchronized int getCount() {
        return extensions.size();
    }
    public synchronized String getMessage() {
        return message;
    }
    public String getJsonPath() {
        return store.getFilePath();
    }
}
