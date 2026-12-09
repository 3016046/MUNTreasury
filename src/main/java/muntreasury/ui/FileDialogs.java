package muntreasury.ui;

import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Component;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** Helper for picking where to save a CSV file. */
final class FileDialogs {
    private FileDialogs() {
    }

    /** Returns the chosen file, or null if the user cancelled. */
    static Path chooseCsv(Component parent, String suggestedName) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export CSV");
        chooser.setFileFilter(new FileNameExtensionFilter("CSV files", "csv"));
        chooser.setSelectedFile(new File(System.getProperty("user.home"), suggestedName));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) {
            return null;
        }
        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase().endsWith(".csv")) {
            file = new File(file.getParentFile(), file.getName() + ".csv");
        }
        Path path = file.toPath();
        if (Files.exists(path)) {
            int answer = JOptionPane.showConfirmDialog(parent, file.getName() + " already exists. Replace it?",
                    "Export CSV", JOptionPane.YES_NO_OPTION);
            if (answer != JOptionPane.YES_OPTION) {
                return null;
            }
        }
        return path;
    }
}
