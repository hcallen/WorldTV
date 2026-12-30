package app.worldtv;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import java.text.DateFormat;
import java.util.Date;

/**
 * One channel's programs on the Guide's time line, or (as a header) the times above them. Drawn in one go:
 * a view for every program would be far too many for a TV to scroll smoothly.
 */
final class GuideTimeline extends View {
    /** How much time is on screen. */
    static final long SPAN = 2 * Util.HOUR_MS;

    private static final int PANEL = Palette.PANEL, PANEL2 = Palette.PANEL2, ACCENT = Palette.ACCENT,
            TEXT = Palette.TEXT, MUTED = Palette.MUTED;

    private final boolean header;
    private final DateFormat clock;
    private final float dp;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG), small = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Date date = new Date();
    /** How often the clock's format or time zone changed, and the change the times kept here were written after. */
    private static int clockChanges;
    private int writtenAfter = clockChanges;

    private Guide.Program[] programs;
    private String message = "";
    private long from, now, cursor;
    /** The times last drawn: a new time is drawn only when it looks different (see {@link #times}). */
    private long shownFrom = Long.MIN_VALUE, shownNow, shownCursor;
    /**
     * Each program's title, shortened to fit its block: worked out again only when its room changes. Its times aren't
     * said in the block: the times above tell them, and the highlighted one's details do (owner, 2026-12-29).
     */
    private final GuideDrawing titles = new GuideDrawing(), gap = new GuideDrawing(),
            times = new GuideDrawing();
    private final GuideDrawing.Fit fitTitle = (i, room) -> fit(programs[i].title, title, room),
            fitGap = (i, room) -> fit(message, small, room);

    GuideTimeline(Context context, boolean header, DateFormat clock) {
        super(context);
        this.header = header;
        this.clock = clock;
        dp = getResources().getDisplayMetrics().density;
        float sp = getResources().getDisplayMetrics().scaledDensity;
        title.setColor(TEXT);
        title.setTextSize(14 * sp);
        small.setColor(MUTED);
        small.setTextSize(11 * sp);
        line.setStyle(Paint.Style.STROKE);
        // The highlight is the channel lists' ice blue, in a bright ring: a slate one was too much like the programs on
        // now (owner, 2026-12-29: "I can't tell what I have selected").
        line.setStrokeWidth(2 * dp);
        line.setColor(ACCENT);
    }

    /** The clock given to the time lines writes times another way from now on: each writes its own again when it is drawn. */
    static void clockChanged() {
        clockChanges++;
    }

    /** The programs, by start time; the message shows when there are none. */
    void programs(Guide.Program[] p, String message) {
        if (programs == p && this.message.equals(message)) return;
        if (programs != p) {
            titles.forget();
        }
        programs = p;
        this.message = message;
        invalidate();
    }

    /**
     * The time at the left edge, the time now, and the time whose program is highlighted in the selected row.
     * Drawn again only when that looks different: the time moves on with every refresh, mostly by less than a pixel.
     * @return whether it is drawn again
     */
    boolean times(long from, long now, long cursor) {
        if (this.from == from && this.now == now && this.cursor == cursor) return false;
        this.from = from;
        this.now = now;
        this.cursor = cursor;
        if (from != shownFrom || GuideDrawing.nowMoved(programs, from, SPAN, getWidth(), shownNow, now)
                || GuideDrawing.cursorMoved(programs, isSelected(), shownCursor, cursor)) {
            invalidate();
            return true;
        }
        return false;
    }

    /** Draws the line for the time now down a gap between two rows, so it runs through them all; {@code left}: where the time line starts there. */
    void drawNowBetween(Canvas c, float left, float top, float bottom) {
        if (!nowInView()) return;
        fill.setColor(Palette.NOW);
        drawNowLine(c, left, top, bottom);
    }

    private void drawNowLine(Canvas c, float left, float top, float bottom) {
        // On whole pixels and by the minute: each row has the time of when it was filled, and pieces a few seconds apart, blurred
        // over a pixel, stood beside each other (found 2026-12-30).
        float x = left + nowLeft();
        c.drawRect(x, top, x + GuideDrawing.nowWide(dp), bottom, fill);
    }

    /**
     * The line for the time now down a row, under these words: there it is only a trace of itself, as it would look like a
     * stroke through them, being nearly as light (owner, 2026-12-30, the Guide's titles "Police Inter|ceptors").
     */
    private void drawNowUnder(Canvas c, String words, float at, TextPaint paint) {
        if (!nowInView()) return;
        if (words == null || !GuideDrawing.nowCrosses(nowLeft(), at, at + paint.measureText(words), dp)) {
            drawNowBetween(c, 0, 0, getHeight());
            return;
        }
        float base = middle(paint), top = base + paint.ascent(), bottom = base + paint.descent();
        drawNowBetween(c, 0, 0, top);
        drawNowBetween(c, 0, bottom, getHeight());
        fill.setColor(NOW_FAINT);
        drawNowLine(c, 0, top, bottom);
    }

    private int nowLeft() {
        return GuideDrawing.nowLeft(from, SPAN, getWidth(), now, dp);
    }

    private static final int NOW_FAINT = Palette.alpha(Palette.NOW, 0x38);

    private boolean nowInView() {
        return now >= from && now < from + SPAN;
    }

    private float x(long t) {
        return GuideDrawing.x(from, SPAN, getWidth(), t);
    }

    private static String fit(String text, TextPaint paint, float room) {
        return TextUtils.ellipsize(text, paint, room, TextUtils.TruncateAt.END).toString();
    }

    private String clock(long t) {
        date.setTime(t);
        return clock.format(date);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (writtenAfter != clockChanges) {
            writtenAfter = clockChanges;
            times.forget();
        }
        shownFrom = from;
        shownNow = now;
        shownCursor = cursor;
        if (header) {
            drawNowBetween(c, 0, getHeight() / 2f + (small.descent() - small.ascent()) / 2, getHeight()); // under the times, not through them
            drawTimes(c);
        } else {
            drawPrograms(c);
        }
    }

    private void drawTimes(Canvas c) {
        float base = middle(small);
        String[] labels = times.labels(from, (int) (SPAN / Guide.HALF_HOUR), Guide.HALF_HOUR, this::clock);
        for (int i = 0; i < labels.length; i++) c.drawText(labels[i], x(from + i * Guide.HALF_HOUR) + 4 * dp, base, small);
    }

    private void drawPrograms(Canvas c) {
        boolean drawn = GuideDrawing.anyInView(programs, from, SPAN);
        Guide.Program at = drawn && isSelected() ? Guide.now(programs, cursor) : null; // the highlighted one
        if (drawn) {
            for (Guide.Program p : programs) {
                if (p.stop <= from) continue;
                if (p.start >= from + SPAN) break;
                fill.setColor(p == at ? Palette.GLOW : p.start <= now && p.stop > now ? PANEL2 : PANEL);
                block(c, x(p.start), x(p.stop) - 2 * dp, p == at);
            }
        }
        if (!drawn) {
            fill.setColor(isSelected() ? Palette.GLOW : PANEL);
            block(c, 0, getWidth() - 2 * dp, isSelected());
        } else if (isSelected() && at == null) { // nothing listed then: the gap
            long start = from, stop = from + SPAN;
            for (Guide.Program p : programs) {
                if (p.stop <= cursor) start = Math.max(start, p.stop);
                else if (p.start > cursor) stop = Math.min(stop, p.start);
            }
            fill.setColor(Palette.GLOW);
            block(c, x(start), x(stop) - 2 * dp, true);
        }
        if (drawn) {
            Guide.Program on = Guide.now(programs, GuideDrawing.minute(now)); // the one the line stands on, which one that began since isn't
            int i = on == null ? -1 : java.util.Arrays.asList(programs).indexOf(on);
            drawNowUnder(c, i < 0 ? null : titleShown(i, on == at), i < 0 ? 0 : titleAt(on), title);
            for (i = 0; i < programs.length; i++) {
                Guide.Program p = programs[i];
                if (p.start >= from + SPAN) break;
                String words = p.stop > from ? titleShown(i, p == at) : null;
                if (words != null) c.drawText(words, titleAt(p), middle(title), title);
            }
        } else {
            String words = gap.fitted(message, 1, 0, getWidth() - 16 * dp, fitGap);
            drawNowUnder(c, words, 8 * dp, small);
            c.drawText(words, 8 * dp, middle(small), small);
        }
    }

    /** Where words are written to stand in the middle of the row's height. */
    private float middle(Paint words) {
        return getHeight() / 2f - (words.ascent() + words.descent()) / 2;
    }

    /** A block as wide as its program is long, in the color set; the highlighted one with its edge. */
    private void block(Canvas c, float l, float r, boolean edge) {
        if (r - l < dp) return;
        float round = GuideDrawing.CARD_RADIUS * dp, in = dp; // the edge's middle, half its width inside the block
        c.drawRoundRect(l, 0, r, getHeight(), round, round, fill);
        if (edge && r - l > 4 * dp) c.drawRoundRect(l + in, in, r - in, getHeight() - in, round - in, round - in, line);
    }

    /** What a program's block says: as much of its title as fits, or nothing where that would be a stub, but in the highlighted one. */
    private String titleShown(int i, boolean highlighted) {
        Guide.Program p = programs[i];
        float room = x(p.stop) - 2 * dp - x(p.start) - 16 * dp;
        if (room < 14 * dp) return null;
        String words = titles.fitted(programs, programs.length, i, room, fitTitle);
        return highlighted || !GuideDrawing.stub(p.title, words) ? words : null;
    }

    private float titleAt(Guide.Program p) {
        return x(p.start) + 9 * dp;
    }
}
