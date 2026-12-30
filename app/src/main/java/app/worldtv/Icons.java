package app.worldtv;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.LruCache;

import androidx.core.graphics.PathParser;

import java.util.Arrays;

/**
 * WorldTV's icons, from one table on the TV and on the companion website. Labels stay plain text with an emoji in
 * front ("🔍  Search & browse"); what shows them (ArrowText, GlyphDrawable, the website) draws the emoji's icon in
 * its place: lines as the logo has, in the text's colour, with one detail in ice blue (owner, 2026-12-29). Each is
 * drawn in a 24×24 box, the lines first and then the detail ("" for none).
 * An emoji that isn't here, such as a country's flag, is shown as it is. Drawn on the UI thread only.
 */
final class Icons {
    private Icons() {
    }

    /** An icon's width and height in text, for text of size 1: its picture is then a little taller than a capital. */
    static final float EM = 1.25f;
    /** The width and height the paths are drawn in. */
    static final int BOX = 24;
    /** How wide the lines are drawn in that box; their ends and corners are round. */
    static final float LINE = 2;
    /** After an emoji, asks for its colour picture: part of it. */
    private static final char COLOUR = '\uFE0F';

    /** Each emoji (without COLOUR) and its path, in the emojis' order (Unicode), which find() relies on. */
    static final String[][] TABLE = {
            {"ℹ", "M21 12a9 9 0 1 1-18 0a9 9 0 0 1 18 0", "M12 11.5v5M12 7.6v.1"}, // info
            {"▀", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M6.5 8.5h11"}, // a screen with a band along its top: captions at the top
            {"▄", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M6.5 15.5h11"}, // along its bottom
            {"▬", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M6.5 12h11"}, // across its middle
            {"◧", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2zM14.5 4.5v15", "M14.5 12H22"}, // a large pane and two small ones: Focus
            {"◫", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M12 4.5v15"}, // two panes side by side
            {"◰", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M6 8.5h5.5v3.5H6z"}, // a screen with its top left corner filled
            {"◱", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M6 12h5.5v3.5H6z"}, // bottom left
            {"◲", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M12.5 12H18v3.5h-5.5z"}, // bottom right
            {"◳", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M12.5 8.5H18v3.5h-5.5z"}, // top right
            {"☐", "M5.5 3.5h13a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", ""}, // check_box_outline_blank
            {"☑", "M5.5 3.5h13a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M8 12.3l2.8 2.8L16.2 9.5"}, // check_box
            {"⚙", "M10.3 3h3.4l.5 2.7 1.7 1 2.6-.9 1.7 2.9-2.1 1.8v2l2.1 1.8-1.7 2.9-2.6-.9-1.7 1-.5 2.7h-3.4l-.5-2.7-1.7-1-2.6.9-1.7-2.9 2.1-1.8v-2L3.8 8.7l1.7-2.9 2.6.9 1.7-1z", "M14.5 11.5a2.5 2.5 0 1 1-5 0a2.5 2.5 0 0 1 5 0"}, // settings
            {"⚠", "M12 3.5L21.5 20h-19z", "M12 10v4.2M12 17v.1"}, // warning
            {"✏", "M4 20l1-4.5L15.5 5l3.5 3.5L8.5 19z", "M13 7.5l3.5 3.5"}, // edit
            {"✕", "M6.5 6.5l11 11M17.5 6.5l-11 11", ""}, // clear the filters, take out of a list
            {"✨", "M10 4l1.9 5.1L17 11l-5.1 1.9L10 18l-1.9-5.1L3 11l5.1-1.9z", "M19 3v4M17 5h4M18.5 17v4M16.5 19h4"}, // auto_awesome: your year
            {"➕", "M5.5 3.5h13a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M12 8v8M8 12h8"}, // add
            {"➖", "M5.5 3.5h13a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M8 12h8"}, // remove
            {"⬒", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M2 12h20"}, // two panes, one above the other
            {"⭐", "M12 3l2.7 5.7 6.3.8-4.6 4.3 1.2 6.2L12 17l-5.6 3 1.2-6.2L3 9.5l6.3-.8z", ""}, // star
            {"🆕", "M12 2.5l2.4 2.3 3.3-.4.5 3.3 2.9 1.6-1.5 2.9 1.5 2.9-2.9 1.6-.5 3.3-3.3-.4L12 22l-2.4-2.4-3.3.4-.5-3.3-2.9-1.6 1.5-2.9-1.5-2.9 2.9-1.6.5-3.3 3.3.4z", "M12 8.5v7M8.5 12h7"}, // fiber_new: Recently added
            {"🌇", "M2.5 17h19M7 21h10", "M6.5 17a5.5 5.5 0 0 1 11 0M12 4v3.5M4.5 8.5l2 2M19.5 8.5l-2 2"}, // the sun going down: Prime time
            {"🌍", "M21 12a9 9 0 1 1-18 0a9 9 0 0 1 18 0", "M3 12h18M12 3c4.7 5.2 4.7 12.8 0 18c-4.7-5.2-4.7-12.8 0-18"}, // public
            {"🌐", "M9 5H3M6 3v2M8.5 5c-.7 4-2.7 7-5.5 9M4.5 8.5c1 2.3 2.8 4.2 5 5.5", "M11.5 21l4.5-11 4.5 11M13 17.5h6"}, // language
            {"🌙", "M20 14.5A8.5 8.5 0 0 1 9.5 4a8.5 8.5 0 1 0 10.5 10.5z", "M15.5 4h4.5l-4.5 5H20"}, // dark_mode: Sleep timer
            {"🎚", "M3 7.5h8.5M17.5 7.5H21M3 16.5h3.5M12.5 16.5H21", "M17.5 7.5a3 3 0 1 1-6 0a3 3 0 0 1 6 0M12.5 16.5a3 3 0 1 1-6 0a3 3 0 0 1 6 0"}, // sliders: Settings' General
            {"🎦", "M3 8.5V6a2 2 0 0 1 2-2h3M16 4h3a2 2 0 0 1 2 2v2.5M21 15.5V18a2 2 0 0 1-2 2h-3M8 20H5a2 2 0 0 1-2-2v-2.5", "M8.5 9.5h7v5h-7z"}, // fullscreen
            {"🎬", "M3 9.5h18V18a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM3 9.5V6a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v3.5", "M8.5 4L6.5 9.5M14 4l-2 5.5M19.5 4l-2 5.5"}, // movie: Playback
            {"🎲", "M5.5 3.5h13a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M8.2 8.2v.1M15.8 8.2v.1M12 12v.1M8.2 15.8v.1M15.8 15.8v.1"}, // casino: Random
            {"🏷", "M3.5 5v6.5L12.5 20.5a1.5 1.5 0 0 0 2 0l6-6a1.5 1.5 0 0 0 0-2L11.5 3.5H5A1.5 1.5 0 0 0 3.5 5z", "M8 8v.1"}, // local_offer: Category
            {"💬", "M4 4h16a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H8l-5 4V6a2 2 0 0 1 1-2z", "M7.5 8.5h9M7.5 12.5h5.5"}, // chat
            {"💻", "M13 18H2M4 15V6.5a2 2 0 0 1 2-2h13", "M17 9h4a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1h-4a1 1 0 0 1-1-1v-9a1 1 0 0 1 1-1z"}, // a computer and a phone: the companion website
            {"💾", "M5.5 3.5h11l4 4v11a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M8 3.5v4.5h7V3.5M14.5 15a2.5 2.5 0 1 1-5 0a2.5 2.5 0 0 1 5 0"}, // save
            {"📁", "M4 4.5h5l2.5 3H20a2 2 0 0 1 2 2V17.5a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M6.5 12.5h11"}, // folder
            {"📅", "M5.5 5h13a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM8 2.5v4M16 2.5v4M3.5 10h17", "M8 14h3M8 17.5h7"}, // calendar_month
            {"📊", "M5 20v-7M19 20v-10", "M12 20V4"}, // equalizer
            {"📋", "M11.5 7.5h9M11.5 16.5h9", "M4 4.8h4.5v5.4H4zM4 13.8h4.5v5.4H4z"}, // a list with its logos: Settings' Browsing
            {"📍", "M12 21.5c4.5-4.8 7-8.5 7-12a7 7 0 1 0-14 0c0 3.5 2.5 7.2 7 12z", "M14.5 9.5a2.5 2.5 0 1 1-5 0a2.5 2.5 0 0 1 5 0"}, // place
            {"📡", "M12 10L7.5 21M12 10l4.5 11M9.3 17h5.4", "M8.5 11.5a4.5 4.5 0 0 1 0-5.5M15.5 6a4.5 4.5 0 0 1 0 5.5M5.3 14a9 9 0 0 1 0-10.5M18.7 3.5a9 9 0 0 1 0 10.5"}, // cell_tower: Switch stream
            {"📤", "M4 16v3a1.5 1.5 0 0 0 1.5 1.5h13A1.5 1.5 0 0 0 20 19v-3", "M12 15.5V4M7.5 8.5L12 4l4.5 4.5"}, // file_upload
            {"📥", "M4 16v3a1.5 1.5 0 0 0 1.5 1.5h13A1.5 1.5 0 0 0 20 19v-3", "M12 4v11.5M7.5 11l4.5 4.5 4.5-4.5"}, // file_download
            {"📶", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M6.5 9v6M10.5 9v6M6.5 12h4M14 9v6h1a3 3 0 0 0 0-6z"}, // high_quality: Quality
            {"📺", "M4 4h16a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M8 21h8"}, // tv
            {"📻", "M4.5 8.5h15a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2zM5.5 8.5L17.5 3.5", "M10.5 14.5a2 2 0 1 1-4 0a2 2 0 0 1 4 0M15 12.5h3M15 16.5h3"}, // radio, 1 up: its antenna makes it sit low
            {"🔀", "M8 20V4M4 8l4-4 4 4", "M16 4v16M12 16l4 4 4-4"}, // swap_vert: move a row
            {"🔃", "M4 6.5h16", "M4 12h11M4 17.5h6"}, // sort: a group's order
            {"🔄", "M20 11a8 8 0 0 0-14.3-4L4 9M4 13a8 8 0 0 0 14.3 4L20 15", "M4 4v5h5M20 20v-5h-5"}, // refresh
            {"🔇", "M11.5 5L7 9H3.5v6H7l4.5 4z", "M16 9.5l5 5M21 9.5l-5 5"}, // volume_off
            {"🔊", "M11.5 5L7 9H3.5v6H7l4.5 4z", "M15 9.5a3.5 3.5 0 0 1 0 5M18 6.5a8 8 0 0 1 0 11"}, // volume_up
            {"🔍", "M17 10.5a6.5 6.5 0 1 1-13 0a6.5 6.5 0 0 1 13 0", "M15.3 15.3L20.5 20.5"}, // search
            {"🔎", "M3 6h5M3 12h3.5M3 18h6", "M19.5 11.5a4.8 4.8 0 1 1-9.6 0a4.8 4.8 0 0 1 9.6 0M18.2 15l3.3 3.8"}, // manage_search: Search & browse
            {"🔒", "M6 10.5h12a1.5 1.5 0 0 1 1.5 1.5v7.5A1.5 1.5 0 0 1 18 21H6a1.5 1.5 0 0 1-1.5-1.5V12A1.5 1.5 0 0 1 6 10.5zM8 10.5V7a4 4 0 0 1 8 0v3.5", "M12 14.5v2.5"}, // lock
            {"🔙", "M4 9h10.5a5.5 5.5 0 0 1 0 11H9", "M8.5 4.5L4 9l4.5 4.5"}, // undo: Previous channel
            {"🔥", "M12 21.5a7 7 0 0 0 7-7c0-4-3-5.5-4-8-.3-1.3-.5-2.5-1-4-3 1.5-4.5 4-4.5 7-1-.5-1.5-1.5-1.7-2.5C6 9 5 11.5 5 14.5a7 7 0 0 0 7 7z", "M12 17.8a2.6 2.6 0 0 0 2.6-2.6c0-1.4-1-2-1.6-3.2-1.8.9-3.6 1.8-3.6 3.4A2.5 2.5 0 0 0 12 17.8z"}, // local_fire_department
            {"🔲", "M4 4h6v6H4zM14 14h6v6h-6zM4 14h6v6H4z", "M14 4h6v6h-6z"}, // grid_view: Layout
            {"🕒", "M21 12a9 9 0 1 1-18 0a9 9 0 0 1 18 0", "M12 7v5l3.5 2"}, // schedule: Time zones on the globe
            {"🕘", "M3.5 9.5a9 9 0 1 1-.4 4M3 4v5.5h5.5", "M12 7.5V12l3.5 2"}, // history
            {"🖥", "M7.5 5.5h9a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM9 2.5v3M15 2.5v3M9 18.5v3M15 18.5v3M2.5 9h3M2.5 15h3M18.5 9h3M18.5 15h3", "M10 10h4v4h-4z"}, // memory: Device status (as in Rewind)
            {"🗄", "M4 3.5h16v5H4zM4 15.5h16v5H4z", "M4 8.5v7M20 8.5v7M7.5 6v.1M7.5 18v.1M7.5 12h9"}, // data
            {"🗑", "M5.5 7l1 12a2 2 0 0 0 2 2h7a2 2 0 0 0 2-2l1-12M3.5 7h17M9 7V4.5A1.5 1.5 0 0 1 10.5 3h3A1.5 1.5 0 0 1 15 4.5V7", "M10 11v6M14 11v6"}, // delete
            {"🗣", "M12.5 8.5a3.5 3.5 0 1 1-7 0a3.5 3.5 0 0 1 7 0M2.5 20v-1a4.5 4.5 0 0 1 4.5-4.5h4a4.5 4.5 0 0 1 4.5 4.5v1", "M16 6a4 4 0 0 1 0 5M19 3.5a8 8 0 0 1 0 10"}, // record_voice_over: Broadcast language
            {"🚩", "M5.5 21.5V3.5M5.5 4.5c4.3-2.4 8.7 2.4 13 0v9.5c-4.3 2.4-8.7-2.4-13 0", "M9 9.2c2-.2 4 1 6 .8"}, // a flag
            {"🩺", "M4 4.5h16a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2z", "M5.5 12H9l1.8-3.5 2.7 6.5L15 12h3.5"}, // monitor_heart: the website's Diagnostics
    };

    private static final int[] CODES = new int[TABLE.length];

    static {
        for (int i = 0; i < CODES.length; i++) CODES[i] = TABLE[i][0].codePointAt(0);
    }

    /** Parsed when first drawn, once per icon. */
    private static final Path[][] PATHS = new Path[TABLE.length][];

    /** The icon for the emoji at a place in a text, or -1 when there is none. Quick for any other character. */
    static int find(CharSequence text, int at) {
        char c = text.charAt(at);
        if (c < CODES[0]) return -1; // letters of most alphabets
        int code = Character.codePointAt(text, at);
        int i = Arrays.binarySearch(CODES, code);
        return i < 0 ? -1 : i;
    }

    /** Where the emoji that find() found at a place ends. */
    static int end(CharSequence text, int at) {
        int end = at + Character.charCount(Character.codePointAt(text, at));
        return end < text.length() && text.charAt(end) == COLOUR ? end + 1 : end;
    }

    /** The detail's colour beside lines in this colour: as dim as they are, and as white on a blue tile (pure white text). */
    static int detail(int lines) {
        return lines == Color.WHITE ? lines : lines == Palette.MUTED ? Palette.alpha(Palette.ACCENT, 0xA0) : Palette.ACCENT;
    }

    /** The largest picture kept, in pixels; one larger (a page's own, drawn once) is drawn from its lines. */
    private static final int KEPT = 128;

    /** What drawing needs, made with the first icon drawn: the website's icons and labels need none of it. */
    private static final class Ink {
        /** What is kept of all the pictures together: some 60 of a list's or menu's. */
        static final int ROOM = 512 * 1024;
        /** An icon's lines and its detail at one size, each as a mask any colour can be drawn through. */
        static final LruCache<Integer, Bitmap[]> MASKS = new LruCache<Integer, Bitmap[]>(ROOM) {
            @Override
            protected int sizeOf(Integer key, Bitmap[] masks) {
                return masks[0].getByteCount() * (masks[1] == null ? 1 : 2);
            }
        };
        static final Paint LINES = new Paint(Paint.ANTI_ALIAS_FLAG), STAMP = new Paint(Paint.FILTER_BITMAP_FLAG);

        static {
            LINES.setStyle(Paint.Style.STROKE);
            LINES.setStrokeCap(Paint.Cap.ROUND);
            LINES.setStrokeJoin(Paint.Join.ROUND);
            LINES.setStrokeWidth(LINE);
        }
    }

    /**
     * Draws an icon around a middle, size wide and high, its lines in the paint's colour. Its lines are worked out once for
     * each size: from their paths the TV's drawing thread did it again for every icon in every frame, a quarter of its work
     * while going through a list (found 2026-12-30).
     */
    static void draw(Canvas canvas, Paint paint, int icon, float middleX, float middleY, float size) {
        int color = paint.getColor(), wide = (int) Math.ceil(size) + 2;
        if (wide > KEPT) {
            for (int part = 0; part < 2; part++) lines(canvas, icon, part, middleX, middleY, size, part == 0 ? color : detail(color));
            return;
        }
        Integer key = icon << 16 | Math.round(size * 64); // KEPT * 64 fits in 16 bits
        Bitmap[] masks = Ink.MASKS.get(key);
        if (masks == null) Ink.MASKS.put(key, masks = new Bitmap[]{mask(icon, 0, wide, size), TABLE[icon][2].isEmpty() ? null : mask(icon, 1, wide, size)});
        float left = Math.round(middleX - wide / 2f), top = Math.round(middleY - wide / 2f); // on whole pixels: sharp
        Ink.STAMP.setColor(color);
        canvas.drawBitmap(masks[0], left, top, Ink.STAMP);
        if (masks[1] == null) return;
        Ink.STAMP.setColor(detail(color));
        canvas.drawBitmap(masks[1], left, top, Ink.STAMP);
    }

    private static Bitmap mask(int icon, int part, int wide, float size) {
        Bitmap b = Bitmap.createBitmap(wide, wide, Bitmap.Config.ALPHA_8);
        lines(new Canvas(b), icon, part, wide / 2f, wide / 2f, size, Color.BLACK);
        return b;
    }

    private static void lines(Canvas canvas, int icon, int part, float middleX, float middleY, float size, int color) {
        if (TABLE[icon][part + 1].isEmpty()) return;
        if (PATHS[icon] == null) PATHS[icon] = new Path[2];
        if (PATHS[icon][part] == null) PATHS[icon][part] = PathParser.createPathFromPathData(TABLE[icon][part + 1]);
        Ink.LINES.setColor(color);
        canvas.save();
        canvas.translate(middleX - size / 2, middleY - size / 2);
        canvas.scale(size / BOX, size / BOX);
        canvas.drawPath(PATHS[icon][part], Ink.LINES);
        canvas.restore();
    }

    /** These emojis' paths for the website's script: {"📁":["M4 4.5h5…","M6.5 12.5h11"],…}. */
    static String script(String emojis) {
        StringBuilder b = new StringBuilder("{");
        for (int at = 0; at < emojis.length(); at = end(emojis, at)) {
            String[] icon = TABLE[find(emojis, at)];
            b.append(b.length() > 1 ? "," : "").append('"').append(icon[0]).append("\":[\"").append(icon[1]).append("\",\"").append(icon[2]).append("\"]");
        }
        return b.append('}').toString();
    }
}
