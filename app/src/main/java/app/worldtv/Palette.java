package app.worldtv;

/**
 * The app's colours, in one place for every screen and view. Kept out of MainActivity, which uses
 * media3's unstable API: lint won't let other classes read its fields.
 */
final class Palette {
    private Palette() {}

    /** The page: near black, with the panels at its left in slate, each a step lighter (owner, 2026-12-29: slate with ice accents). */
    static final int BG = 0xFF0A0C0F,
            /** The menu on the left: the darkest slate, and its open entry's shade (Settings' open section has that shade too, on a lighter panel). */
            MENU = 0xFF10141A,
            /** Counts and notes in the menu. */
            /** A chosen pill, tile or button: ice, deep enough for white icons and text. */
            PILL_ON = 0xFF2469B0,
            /** A row's or card's fill; PANEL2 the open entry's shade and a highlighted pill's fill. */
            PANEL = 0xFF161B21, PANEL2 = 0xFF222A35,
            /** Ice: the bar beside the open entry, rings on fields and streams, the signal in the logo. */
            ACCENT = 0xFF74BEFF,
            /** The outline of a channel's card in the Guide, black as the page: a light grey (owner, 2026-12-30). */
            GUIDE_EDGE = 0xFF5D6875,
            /** The Guide's line for the time now: the palest ice, well apart from the highlight's (owner, 2026-12-30, mock-up 9). */
            NOW = 0xFFCDE6FF,
            /** Full screen's info fades from the first, at the bottom, over the second to the picture: dark enough up to the name for white words over a white picture. */
            INFO_LOW = 0xF2000000, INFO_NAME = 0xD9000000,
            /** Ice for words: a setting's value, a link, a chosen item's mark. */
            VALUE = 0xFFA3D4FF,
            TEXT = 0xFFF2F4F5, MUTED = 0xFF98A2AE, LOGO_BG = 0xFFDCE1E8,
            /** The tile behind a logo too pale for LOGO_BG (LogoShade): apart from the rows' fills, so the tile still shows. */
            LOGO_DARK_BG = 0xFF3A4556,
            /** The tile behind a logo in pale and middling colours alike, which LOGO_DARK_BG would lose too (LogoShade). */
            LOGO_DEEP_BG = 0xFF1F242C,
            /** TV in Stats' charts (the companion website draws them the same). */
            TV = 0xFF4A9FE3,
            /**
             * Radio in Stats' charts, beside TV, prime time's clocks on the globe and the countries you've played
             * something from on Stats' globe: a soft teal (owner, 2026-12-29).
             */
            RADIO = 0xFF5CC9B5,
            /** The highlighted row: a lighter slate (opaque; a list draws it behind its rows, so logos and text stay clean) in a thin, paler ring. */
            FOCUS_FILL = 0xFF26303D, FOCUS_EDGE = 0xFF465569,
            /**
             * The highlighted row of the channel and station lists: ice, deep at the logo and fading into slate, in a ring
             * of ice (owner, 2026-12-29: "a color that compliments the theme"); GLOW_NOTE its second line, light enough to read on it.
             */
            GLOW = 0xFF24517A, GLOW_MID = 0xFF1F3247, GLOW_END = 0xFF1B2430, GLOW_EDGE = 0xFF4D86B5, GLOW_NOTE = 0xFFDCE6EF,
            /** A value on the highlight: VALUE would sink into its blue. */
            GLOW_VALUE = 0xFFD6ECFF,
            /** The light a side panel's edge catches: the menu's, and that of Settings' sections. */
            MENU_EDGE = 0xFF2A323D, PANEL_EDGE = 0xFF2E3742,
            /** The faint border of a label over the picture (badges), so it holds its shape on a bright one. */
            EDGE = alpha(ACCENT, 0x55),
            /** Dims the screen behind a pop-up. */
            SCRIM = 0xB3000000,
            /**
             * The fill of every panel (opaque, so nothing shows between its words; the globe's cards let it through): slate, a step
             * lighter than the menu. Blue was tried for an evening (owner, 2026-12-30: "too blue, just put them back").
             */
            POPUP = 0xFF171C23;

    /** Corner radii, in dp: cards, rows, tiles, fields and the highlight; pop-ups and side panels; pills (chips, tabs, buttons), fully round. */
    static final int RADIUS = 12, RADIUS_LG = 18;

    /**
     * Text sizes, in sp, by role: one size per kind of text on every screen, Settings' and the menus' as in Sidestream (owner, 2026-12-29). TITLE WorldTV's name over
     * the menu and what a page opened from Settings is called (the menu's own pages have no title), POPUP_TITLE a pop-up's or side panel's, SONG the song on a station's full-screen page, HEADING a column's heading, MENU
     * the left menu's and Settings' section list's entries, ROW a row's title, VALUE the value at a row's right,
     * NOTE what is told of a channel beside its picture, and filters and badges, HINT the hints under a title and the key hints, SUB a row's second line and the small headings over rows.
     */
    static final int TITLE_SP = 22, POPUP_TITLE_SP = 20, SONG_SP = 30, HEADING_SP = 18, MENU_SP = 17, ROW_SP = 17, VALUE_SP = 16,
            NOTE_SP = 14, HINT_SP = 13, SUB_SP = 13;

    /** The menus' icons for text of size 1, 24 dp beside their entries, and the room added before the name: as in Sidestream (owner, 2026-12-29). */
    static final float MENU_ICON_EM = 24f / MENU_SP;
    static final int MENU_ICON_ROOM_DP = 8;

    /** The one typeface of titles, headings, row titles and menu entries (body text stays regular): bold, and the menus' size 17, as in Sidestream (owner, 2026-12-29). */
    static final class Type {
        private Type() {}

        static final android.graphics.Typeface STRONG = android.graphics.Typeface.DEFAULT_BOLD;
    }

    /** A colour with another opacity (0–255). */
    static int alpha(int color, int alpha) {
        return (alpha << 24) | (color & 0xFFFFFF);
    }

    /** A colour laid over another, as the screen shows it (a see-through top over an opaque bottom gives an opaque colour). */
    static int over(int top, int under) {
        int ta = top >>> 24, ua = under >>> 24;
        int a = ta + ua * (255 - ta) / 255;
        if (a == 0) return 0;
        int out = a << 24;
        for (int shift = 0; shift <= 16; shift += 8) {
            int t = top >> shift & 0xFF, u = under >> shift & 0xFF;
            out |= Math.round((t * ta + u * ua * (255 - ta) / 255f) / a) << shift;
        }
        return out;
    }

    /** A colour for a web page's CSS, such as #3B82F6. */
    static String css(int color) {
        return String.format("#%06X", color & 0xFFFFFF);
    }
}
