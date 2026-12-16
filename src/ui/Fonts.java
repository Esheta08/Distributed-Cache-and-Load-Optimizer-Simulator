package ui;

import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Dashboard fonts with per-platform fallbacks. Each role lists its preferred family first
 * (the original Windows look), then close equivalents found on macOS and Linux, then Java's
 * logical SansSerif font, which always exists.
 */
final class Fonts {

    private static final String[] HEADING_FAMILIES = {
            "Bahnschrift",      // Windows
            "DIN Alternate",    // macOS: same DIN-style geometry as Bahnschrift
            "Helvetica Neue",
            "Arial",
            "DejaVu Sans",      // common on Linux
    };

    private static final String[] BODY_FAMILIES = {
            "Segoe UI",         // Windows
            "Helvetica Neue",   // macOS
            "Arial",
            "DejaVu Sans",
            "Noto Sans",
    };

    private static final String SEMIBOLD_FAMILY = "Segoe UI Semibold";

    private static final Set<String> INSTALLED = installedFamilies();
    private static final String HEADING = firstInstalled(HEADING_FAMILIES);
    private static final String BODY = firstInstalled(BODY_FAMILIES);

    private Fonts() {
    }

    /** Bold display font for titles and big numbers. */
    static Font heading(int size) {
        return new Font(HEADING, Font.BOLD, size);
    }

    /** Regular text. */
    static Font body(int size) {
        return new Font(BODY, Font.PLAIN, size);
    }

    /** Small caps-style labels and buttons: Segoe UI Semibold where available, else bold body text. */
    static Font label(int size) {
        return INSTALLED.contains(SEMIBOLD_FAMILY)
                ? new Font(SEMIBOLD_FAMILY, Font.PLAIN, size)
                : new Font(BODY, Font.BOLD, size);
    }

    private static Set<String> installedFamilies() {
        try {
            return new HashSet<>(Arrays.asList(
                    GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
        } catch (RuntimeException e) {
            return Set.of();
        }
    }

    private static String firstInstalled(String[] families) {
        for (String family : families) {
            if (INSTALLED.contains(family)) {
                return family;
            }
        }
        return Font.SANS_SERIF;
    }
}
