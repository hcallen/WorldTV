package app.worldtv;

/**
 * How long a stream has really played since it was loaded: only while its picture and sound go on. Not while it buffers
 * or is loaded again, and not while another app has the sound, whether that began before its first picture or after
 * (found by the review of 2026-12-29: a stream that stood still for a minute counted as one that works, and one that
 * lost the sound while it loaded could have played for less than nothing).
 */
final class PlayClock {
    private boolean began;
    private long ms;
    private long since = -1; // when it went on last, or -1 while it stands still

    /** Another stream, or this one from anew: nothing of it has played. */
    void reset() {
        began = false;
        ms = 0;
        since = -1;
    }

    /** It is ready to play for the first time since it was loaded, or again. */
    void begin() {
        began = true;
    }

    /** Whether it was ever ready since it was loaded. */
    boolean began() {
        return began;
    }

    /** The player says whether it plays on; told the same twice, it changes nothing. */
    void playing(boolean on, long now) {
        if (on == since >= 0) return;
        if (!on) ms += now - since;
        since = on ? now : -1;
    }

    /**
     * The player said that it played on, but for this long nothing had moved: that is no time it played.
     *
     * @return how much was left out: no more than the time since it went on last
     */
    long stoodStill(long still, long now) {
        if (since < 0) return 0;
        long out = Math.min(still, now - since);
        ms -= out;
        return out;
    }

    long playedMs(long now) {
        return since < 0 ? ms : ms + now - since;
    }
}
