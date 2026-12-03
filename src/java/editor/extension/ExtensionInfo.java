package extension;
/** Job: hold the id and version of one extension. */
public class ExtensionInfo {

    private final String id;
    private final String version;

    public ExtensionInfo(String id, String version) {
        this.id = id.trim();
        this.version = version.trim();
    }
    public String getId() {
        return id;
    }
    public String getVersion() {
        return version;
    }

    public String getPublisher() {
        int dot = id.indexOf('.');

        if (dot == -1) {
            return "";
        }
        return id.substring(0, dot);
    }

    public String getName() {
        int dot = id.indexOf('.');

        if (dot == -1) {
            return id;
        }
        return id.substring(dot + 1);
    }

    @Override
    public String toString() {
        if (version.isEmpty()) {
            return id;
        }
        return id + "  (" + version + ")";
    }
}