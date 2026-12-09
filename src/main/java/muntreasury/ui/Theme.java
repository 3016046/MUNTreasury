package muntreasury.ui;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.themes.FlatMacLightLaf;

import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Font;
import java.util.prefs.Preferences;

/** Sets up the FlatLaf look and the app's colours, in light or dark mode. */
public final class Theme {
    private static final Preferences PREFS = Preferences.userNodeForPackage(Theme.class);
    private static final String DARK_KEY = "darkMode";

    private Theme() {
    }

    public static void setup(boolean dark) {
        if (dark) {
            FlatMacDarkLaf.setup();
        } else {
            FlatMacLightLaf.setup();
        }
        UIManager.put("Button.arc", 10);
        UIManager.put("Component.arc", 10);
        UIManager.put("TextComponent.arc", 10);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("Table.rowHeight", 28);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.intercellSpacing", new java.awt.Dimension(0, 1));
        UIManager.put("TabbedPane.tabHeight", 34);
        PREFS.putBoolean(DARK_KEY, dark);
    }

    /** Switches theme while the app is running. */
    public static void switchTo(boolean dark) {
        setup(dark);
        FlatLaf.updateUI();
    }

    public static boolean isDarkSaved() {
        return PREFS.getBoolean(DARK_KEY, false);
    }

    public static boolean isDark() {
        return FlatLaf.isLafDark();
    }

    public static Color income() {
        return isDark() ? new Color(0x4CC38A) : new Color(0x1E8E3E);
    }

    public static Color expense() {
        return isDark() ? new Color(0xF2726F) : new Color(0xC5221F);
    }

    public static Color muted() {
        Color c = UIManager.getColor("Label.disabledForeground");
        return c != null ? c : Color.GRAY;
    }

    public static Font scaled(Font base, float extra, int style) {
        return base.deriveFont(style, base.getSize2D() + extra);
    }
}
