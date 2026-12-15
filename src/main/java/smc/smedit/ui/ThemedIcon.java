package smc.smedit.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;

import javax.swing.Icon;
import javax.swing.UIManager;

import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.swing.FontIcon;

import com.formdev.flatlaf.FlatLaf;

/**
 * An Ikonli glyph icon that picks its tint from the current theme every time it
 * paints, so it has a light-mode and a dark-mode variant without being rebuilt.
 * A plain {@link FontIcon} bakes its colour in at creation, which leaves glyphs
 * made under one theme near-invisible after a live switch to the other.
 */
public final class ThemedIcon implements Icon {

    /** Glyph tint on light themes: a soft near-black, so icons don't shout next to text. */
    private static final Color LIGHT_FG = new Color(0x3C, 0x40, 0x46);
    /** Fallbacks if the look-and-feel provides no colours. */
    private static final Color DARK_FG = new Color(0xB8, 0xB8, 0xB8);
    private static final Color LIGHT_DISABLED = new Color(0xA8, 0xAC, 0xB2);
    private static final Color DARK_DISABLED = new Color(0x6E, 0x72, 0x78);

    private final FontIcon icon;

    private ThemedIcon(Ikon glyph, int size) {
        icon = FontIcon.of(glyph, size, foreground());
    }

    public static ThemedIcon of(Ikon glyph, int size) {
        return new ThemedIcon(glyph, size);
    }

    /** Whether the installed look-and-feel is a dark theme. */
    public static boolean isDark() {
        return FlatLaf.isLafDark();
    }

    /** The current theme's glyph colour (dark on light themes, light on dark). */
    public static Color foreground() {
        if (!isDark()) {
            return LIGHT_FG;
        }
        Color fg = UIManager.getColor("Button.foreground");
        return fg != null ? fg : DARK_FG;
    }

    /** The current theme's colour for a disabled glyph. */
    public static Color disabledForeground() {
        Color c = UIManager.getColor("Button.disabledText");
        if (c != null) {
            return c;
        }
        return isDark() ? DARK_DISABLED : LIGHT_DISABLED;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        icon.setIconColor(c == null || c.isEnabled() ? foreground() : disabledForeground());
        icon.paintIcon(c, g, x, y);
    }

    @Override
    public int getIconWidth() {
        return icon.getIconWidth();
    }

    @Override
    public int getIconHeight() {
        return icon.getIconHeight();
    }
}
