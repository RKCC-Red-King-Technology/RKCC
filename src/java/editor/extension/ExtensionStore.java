package extension;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;A
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Job: save the extension list to a JSON file and load it back. */
public class ExtensionStore {

    private final String filePath;
    private String message = "Nothing saved or loaded yet";
    private boolean ok = true;

    public ExtensionStore(String filePath) {
        this.filePath = filePath;
    }
    public boolean fileExists() {
        return new File(filePath).exists();
    }

    public boolean save(List<ExtensionInfo> list) {
        File file = new File(filePath);
        File folder = file.getParentFile();

        if (folder != null && !folder.exists()) {
            folder.mkdirs();
        }

        File temp = new File(filePath + ".tmp");

        try {
            try (BufferedWriter writer = Files.newBufferedWriter(temp.toPath(), StandardCharsets.UTF_8)) {
                writer.write("{\n");
                writer.write("  \"extensions\": [\n");

                for (int i = 0; i < list.size(); i++) {
                    ExtensionInfo e = list.get(i);

                    writer.write("    { \"id\": \"" + escape(e.getId()) + "\", \"version\": \"" + escape(e.getVersion()) + "\" }");
                    if (i < list.size() - 1) {
                        writer.write(",");
                    }
                    writer.write("\n");
                }
                writer.write("  ]\n");
                writer.write("}\n");
            }
            moveIntoPlace(temp, file);
        }
        catch (IOException e) {
            temp.delete();
            message = "Could not save " + filePath;
            ok = false;
            return false;
        }
        message = "Saved " + list.size() + " extensions.";
        ok = true;
        return true;
    }

    private void moveIntoPlace(File temp, File file) throws IOException {
        try {
            Files.move(temp.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (AtomicMoveNotSupportedException e) {

            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private String escape(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public List<ExtensionInfo> load() {
        List<ExtensionInfo> list = new ArrayList<>();
        File file = new File(filePath);

        if (!file.exists()) {
            message = "No saved file yet: " + filePath;
            ok = false;
            return list;
        }

        StringBuilder text = new StringBuilder();

        try (BufferedReader reader =
                     Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {

            String line;

            while ((line = reader.readLine()) != null) {
                text.append(line).append("\n");
            }
        }
        catch (IOException e) {
            message = "Could not read " + filePath;
            ok = false;
            return list;
        }

        int from = text.indexOf("[");

        if (from == -1) {
            message = "This is not a valid extensions file: " + filePath;
            ok = false;
            return list;
        }

        while (true) {
            int open = text.indexOf("{", from);

            if (open == -1) {
                break;
            }

            int close = findClose(text, open);

            if (close == -1) {
                message = "This is not a valid extensions file: " + filePath;
                ok = false;
                return new ArrayList<>();
            }

            String entry = text.substring(open, close + 1);
            String id = readValue(entry, "id");
            String version = readValue(entry, "version");

            if (id == null || id.trim().isEmpty()) {
                message = "This is not a valid extensions file: " + filePath;
                ok = false;
                return new ArrayList<>();
            }

            if (version == null) {
                version = "";
            }
            list.add(new ExtensionInfo(id, version));

            from = close + 1;
        }

        int end = text.indexOf("]", from);

        if (end == -1 || !text.substring(end + 1).trim().matches("\\}?")) {
            message = "This is not a valid extensions file: " + filePath;
            ok = false;
            return new ArrayList<>();
        }

        message = "Loaded " + list.size() + " extensions.";
        ok = true;
        return list;
    }

    private int findClose(StringBuilder text, int open) {
        boolean inText = false;

        for (int i = open + 1; i < text.length(); i++) {
            char c = text.charAt(i);

            if (inText) {
                if (c == '\\') {
                    i++;
                }
                else if (c == '"') {
                    inText = false;
                }
            }
            else if (c == '"') {
                inText = true;
            }
            else if (c == '}') {
                return i;
            }
        }
        return -1;
    }

    private String readValue(String entry, String key) {
        int keyPos = entry.indexOf("\"" + key + "\"");

        if (keyPos == -1) {
            return null;
        }

        int colon = entry.indexOf(':', keyPos);

        if (colon == -1) {
            return null;
        }

        int start = entry.indexOf('"', colon);

        if (start == -1) {
            return null;
        }

        StringBuilder value = new StringBuilder();

        for (int i = start + 1; i < entry.length(); i++) {
            char c = entry.charAt(i);

            if (c == '\\' && i + 1 < entry.length()) {
                i++;
                value.append(entry.charAt(i));
            }
            else if (c == '"') {
                return value.toString();
            }
            else {
                value.append(c);
            }
        }
        return null;
    }
    public String getFilePath() {
        return filePath;
    }
    public String getMessage() {
        return message;
    }
    public boolean isOk() {
        return ok;
    }
}
