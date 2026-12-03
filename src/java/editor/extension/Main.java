package extension;
import javax.swing.SwingUtilities;
import editor.ThemeInstaller;

/** Job: open the extension screen on its own and exit when it is closed. */
public class Main {

    public static void main(String[] args) {
        ThemeInstaller.install();
        SwingUtilities.invokeLater(() -> {

            ExtensionManager manager = new ExtensionManager("data/extensions.json");

            ExtensionDialog dialog = new ExtensionDialog(null, manager);
            dialog.setVisible(true);

            System.out.println("Closed. " + manager.getCount() + " extensions saved in " + manager.getJsonPath());
            System.exit(0);
        });
    }
}