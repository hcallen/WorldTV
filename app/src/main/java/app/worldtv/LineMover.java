package app.worldtv;

import android.os.SystemClock;
import android.view.View;

/**
 * Moves a view up through a text too tall for it and back to its start, at LineScroll's times: a program's lines
 * under the preview (ArrowText.scrollLines) and the release notes in the update pop-up (owner, 2026-12-25). The view
 * says how tall its text and its lines are; whoever owns it starts it when it comes into sight and stops it when it
 * goes, so nothing ticks on a hidden screen.
 */
abstract class LineMover implements Runnable {
    /** What over() says while the text isn't laid out. */
    static final int NOT_YET = Integer.MIN_VALUE;
    private final View view;
    /** When the text set off, in uptime; -1 before it has. */
    private long from = -1;
    /** The wait at its start the first time through. */
    private long first = LineScroll.START_MS;

    LineMover(View view) {
        this.view = view;
    }

    /** How much taller the text is than its window, in pixels (0 or less: it fits); NOT_YET before it is laid out. */
    abstract int over();

    /** The height of a line of it, in pixels. */
    abstract int line();

    /** Back at its start for good: it fits (tooLong false), or has gone by as often as it does. */
    void rests(boolean tooLong) {
    }

    void waitsFirst(long ms) {
        first = ms;
    }

    /** From its start again, if it is in sight. */
    void restart() {
        stop();
        from = -1;
        if (view.getScrollY() != 0) view.scrollTo(0, 0);
        if (view.isShown()) view.post(this);
    }

    /** Where it is, it stays. */
    void stop() {
        view.removeCallbacks(this);
    }

    @Override
    public void run() {
        if (!view.isShown()) return;
        int over = over();
        if (over == NOT_YET) { // once it is laid out
            view.postOnAnimation(this);
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (from < 0) from = now + first - LineScroll.START_MS; // still to come with a longer wait: LineScroll stands at the start until then
        int at = LineScroll.offset(now - from, over, line());
        if (at < 0) {
            if (view.getScrollY() != 0) view.scrollTo(0, 0);
            rests(over > 0);
            return;
        }
        if (at != view.getScrollY()) view.scrollTo(0, at);
        view.postDelayed(this, LineScroll.untilNextMs(now - from, over, line()));
    }
}
