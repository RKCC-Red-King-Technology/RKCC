package extension;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/** Job: the capture script. Asks VS Code for its extensions and saves extensions.txt and extensions.json. */
public class CaptureScript {

    public static void main(String[] args) {

        String folder = (args.length > 0) ? args[0] : "data";
        String textPath = folder + "/extensions.txt";
        String jsonPath = folder + "/extensions.json";

        ExtensionCapture capture = new ExtensionCapture();

        if (!capture.capture()) {
            System.err.println(capture.getMessage());
            System.exit(1);
        }

        List<ExtensionInfo> list = capture.getExtensions();

        if (!saveNames(list, textPath)) {
            System.err.println("Could not write " + textPath);
            System.exit(2);
        }

        ExtensionStore store = new ExtensionStore(jsonPath);

        if (!store.save(list)) {
            System.err.println(store.getMessage());
            System.exit(2);
        }

        System.out.println(capture.getMessage());
        System.out.println("Names saved in  " + textPath);
        System.out.println("JSON saved in   " + jsonPath);
    }

    private static boolean saveNames(List<ExtensionInfo> list, String path) {
        File file = new File(path);
        File folder = file.getParentFile();

        if (folder != null && !folder.exists()) {
            folder.mkdirs();
        }

        try (BufferedWriter writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {

            for (ExtensionInfo info : list) {
                writer.write(info.getId());
                writer.newLine();
            }
        }
        catch (IOException e) {
            return false;
        }
        return true;
    }
}