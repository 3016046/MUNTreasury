package muntreasury;

import muntreasury.data.DataException;
import muntreasury.data.DatabaseManager;
import muntreasury.logic.Ledger;
import muntreasury.ui.MainWindow;
import muntreasury.ui.Theme;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.nio.file.Path;

/**
 * Starts the MUN Treasury app.
 * Optional argument: the path of the database file to use (handy for testing with a separate file).
 */
public class App {
    public static void main(String[] args) {
        System.setProperty("apple.awt.application.name", "MUN Treasury");
        System.setProperty("apple.laf.useScreenMenuBar", "true");
        Path dataFile = args.length > 0 ? Path.of(args[0]) : DatabaseManager.defaultLocation();

        SwingUtilities.invokeLater(() -> {
            Theme.setup(Theme.isDarkSaved());
            try {
                DatabaseManager db = new DatabaseManager(dataFile);
                Ledger ledger = new Ledger(db);
                MainWindow window = new MainWindow(ledger);
                Runtime.getRuntime().addShutdownHook(new Thread(db::close));
                window.setVisible(true);
            } catch (DataException e) {
                String cause = e.getCause() != null ? "\n\n" + e.getCause().getMessage() : "";
                JOptionPane.showMessageDialog(null, e.getMessage() + cause, "MUN Treasury",
                        JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }
}
