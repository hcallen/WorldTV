package app.worldtv;

import java.util.ArrayDeque;

/**
 * Decides what to do when a stream buffers or breaks. Buffering is checked about once a second: waiting
 * stops early when nothing new arrives. A stream that has already played is reloaded a few times (live
 * feeds often stall or stop updating their playlist for a moment) before it is given up. While it plays, it
 * is watched for a picture that stands still.
 */
final class StallWatch {
    enum Step { WAIT, RELOAD, FAIL }

    /** Shortest wait with no new data before acting, once a stream has sent some of its picture or sound. */
    static final long QUIET_MS = 12_000;
    /** At most this many reloads within {@link #RELOAD_WINDOW_MS}; after that the stream fails over. */
    static final int MAX_RELOADS = 3;
    static final long RELOAD_WINDOW_MS = 180_000;
    /**
     * And at most this many within {@link #LONG_WINDOW_MS}: a stream that stalls every minute or so, playing in
     * between, would otherwise never use up the short budget and be reloaded for ever instead of failing over.
     */
    static final int MAX_RELOADS_LONG = 6;
    static final long LONG_WINDOW_MS = 600_000;
    /** Pause before reloading after an error, times the reloads already made in the window. */
    static final long RETRY_STEP_MS = 2_000;

    /** A picture that stands still this long, while the player says it plays, has frozen. */
    static final long FROZEN_MS = 8_000;
    /** Fewer pictures than this since the start: a still image with sound, which is meant to stand still. */
    static final int MOVING_PICTURES = 100;

    private static final long NONE = Long.MIN_VALUE;
    private boolean buffering, played, sent;
    private long since, lastProgressAt, lastBuffered = NONE, lastSeen;
    private boolean waitedLongest;
    private final ArrayDeque<Long> reloads = new ArrayDeque<>();

    /** A new stream (or backup stream) starts loading. */
    void start(long now) {
        played = sent = false;
        decoderRetried = false;
        decoderRenewed = false;
        noPictureSince = NONE;
        frozenSeen = NONE;
        moved = 0;
        reloads.clear();
        buffering = false;
        buffering(now);
    }

    void buffering(long now) {
        // Checks come every second; a longer gap means the player was stopped or swapped meanwhile, and an
        // old start time would give up on the stream at once.
        boolean fresh = !buffering || now - lastSeen > 3_000;
        lastSeen = now;
        if (!fresh) return;
        restart(now);
    }

    /** The wait starts over: a reload is under way. */
    void restart(long now) {
        buffering = true;
        since = now;
        lastProgressAt = now;
        lastBuffered = NONE;
        lastSeen = now;
    }

    void ready() {
        buffering = false;
        played = true;
    }

    private long frozenSeen = NONE, position, pictureAt, positionAt;
    private int pictures, moved;
    private long stoodStillMs;

    /**
     * How long nothing at all had moved, picture nor sound, when {@link #playing} last found it frozen; 0 when the
     * sound went on behind the still picture.
     */
    long stoodStillMs() {
        return stoodStillMs;
    }

    /**
     * The player says it is playing, checked about once a second. A video decoder can stop while the sound goes
     * on, and nothing reports it.
     *
     * @param pictures how many pictures have come out of the decoder so far, or -1 without video; any change counts
     * @param position the playback position
     * @return RELOAD when it has frozen. FAIL only when nothing moves at all and reloading hasn't helped: with the
     *     sound still going, the stream stays.
     */
    Step playing(long now, int pictures, long position) {
        boolean fresh = frozenSeen == NONE || now - frozenSeen > 3_000;
        frozenSeen = now;
        if (fresh || position != this.position) positionAt = now;
        if (fresh || pictures != this.pictures) {
            if (!fresh) moved += Math.max(0, pictures - this.pictures);
            pictureAt = now;
        }
        this.pictures = pictures;
        this.position = position;
        boolean stopped = now - positionAt >= FROZEN_MS;
        boolean pictureStopped = pictures >= 0 && moved >= MOVING_PICTURES && now - pictureAt >= FROZEN_MS;
        if (!stopped && !pictureStopped) return Step.WAIT;
        stoodStillMs = stopped ? now - positionAt : 0;
        frozenSeen = NONE; // what follows is timed from here
        if (takeReload(now)) return Step.RELOAD;
        return stopped ? Step.FAIL : Step.WAIT;
    }

    /** Takes one reload from the budget, or returns false when the stream has used it up. */
    private boolean takeReload(long now) {
        return played && retryLiveEdge(now);
    }

    /** Behind the live window can occur even before the first picture. Share the same retry budget. */
    boolean retryLiveEdge(long now) {
        while (!reloads.isEmpty() && now - reloads.peekFirst() >= LONG_WINDOW_MS) reloads.pollFirst();
        if (recentReloads(now) >= MAX_RELOADS || reloads.size() >= MAX_RELOADS_LONG) return false;
        reloads.addLast(now);
        return true;
    }

    /** Reloads within {@link #RELOAD_WINDOW_MS}. */
    private int recentReloads(long now) {
        int n = 0;
        for (long t : reloads) if (now - t < RELOAD_WINDOW_MS) n++;
        return n;
    }

    /**
     * A playback error. A stream that never played fails over at once; one that played is reloaded after
     * the returned pause (2, 4, 6 s), until the budget runs out.
     *
     * @return the pause in ms before reloading, or -1 to give up
     */
    long retryAfterError(long now) {
        if (!takeReload(now)) return -1;
        return RETRY_STEP_MS * recentReloads(now);
    }

    /** Pause before a stream that hasn't played yet is started once more after the TV's decoder failed on it. */
    static final long DECODER_RETRY_MS = 500;
    private boolean decoderRetried;

    /**
     * The TV's decoder failed (it couldn't be started, or stopped working). That is as often the TV's doing as the
     * stream's: a decoder still being handed over from the channel before, or one another app just took. So a stream
     * that never played is started once more before it is given up (found in a TV's diagnostics, 2026-12-26: a
     * channel that had played hours earlier was "not working" a second after it was chosen); one that played goes
     * by {@link #retryAfterError}.
     *
     * @return the pause in ms before reloading, or -1 to give up
     */
    long retryAfterDecoderError(long now) {
        if (played) return retryAfterError(now);
        if (decoderRetried) return -1;
        decoderRetried = true;
        return DECODER_RETRY_MS;
    }

    /** A stream that played this long did work: what stops it after that isn't taken as the stream not working. */
    static final long PLAYED_A_WHILE_MS = 60_000;

    /** What to do with a stream that came to its end. */
    static final class End {
        /** The pause in ms before loading it again, or -1 to leave it. */
        final long reloadIn;
        /** Left, and it is the stream's fault: it never played, or only for a moment. */
        final boolean blame;

        End(long reloadIn, boolean blame) {
            this.reloadIn = reloadIn;
            this.blame = blame;
        }
    }

    /**
     * The stream came to its end. One that had played for a while (a station whose server closed the connection, a
     * recording at its last picture) is loaded again like after an error, with the same pauses and from the same
     * budget; when that is used up it is left, without blame: it did play. One that ends before that doesn't work:
     * it never played, or it is a short clip shown in place of a channel that is off the air.
     *
     * @param playedMs how long it has played in all ({@link PlayClock}); 0 when it never did
     */
    End ended(long now, long playedMs) {
        if (playedMs < PLAYED_A_WHILE_MS) return new End(-1, true);
        return new End(retryAfterError(now), false);
    }

    /**
     * How long a stream that has some of its picture or sound may stand still before it is tried without its
     * subtitles: well before it is reloaded or given up ({@link #QUIET_MS}).
     */
    static final long SUBTITLES_MS = 4_000;
    /** Left out, a stream's subtitles are tried again after it has played on this long. */
    static final long SUBTITLES_BACK_MS = 60_000;

    /**
     * Whether a buffering stream has stood still, nothing new arriving, for {@link #SUBTITLES_MS}. Asked right
     * after {@link #check}, which is what notices data arriving, and {@link #decoderStuck}: while no picture comes
     * out of the decoder, that is looked at first, whichever of the two waits is over sooner.
     */
    boolean standsStill(long now) {
        boolean decoderFirst = noPictureSince != NONE && !decoderRenewed;
        return buffering && !decoderFirst && now - lastProgressAt >= SUBTITLES_MS;
    }

    /** A decoder that has had enough for a picture and gives none for this long is stuck. */
    static final long NO_PICTURE_MS = 4_000;
    private long noPictureSince = NONE, noPictureSeen;
    private boolean decoderRenewed;

    /**
     * Whether a stream's decoder is stuck and is to be started again, which is once for each stream. Timed by itself:
     * a live stream's new pieces keep arriving meanwhile, so it needn't {@link #standsStill}.
     *
     * @param none whether the decoder has had enough for a picture by now, and none has come out; asked about once a second
     */
    boolean decoderStuck(long now, boolean none) {
        if (!none || noPictureSince == NONE || now - noPictureSeen > 3_000) noPictureSince = none ? now : NONE;
        noPictureSeen = now;
        if (!none || decoderRenewed || now - noPictureSince < NO_PICTURE_MS) return false;
        return decoderRenewed = true;
    }

    /** The stream just given up ({@link Step#FAIL}) may have needed more time: it had all the person chose, or had sent nothing yet. */
    boolean waitedLongest() {
        return waitedLongest;
    }

    /** {@link #check(long, long, long, java.util.function.BooleanSupplier)} of a channel's only stream, or its last. */
    Step check(long now, long buffered, long capMs) {
        return check(now, buffered, capMs, () -> false);
    }

    /**
     * @param buffered how much of the stream is loaded ahead of where it stands; any change counts as data arriving
     * @param capMs    the longest wait the person chose ("Give up on a stream after")
     * @param backup   whether the channel has another stream to try: asked only when that decides, as each second it
     *                 went through all of them and how they failed before
     */
    Step check(long now, long buffered, long capMs, java.util.function.BooleanSupplier backup) {
        if (!buffering) return Step.WAIT;
        if (now - lastSeen > 3_000) {
            // Not checked for a while (stopped, then resumed): start the wait over.
            restart(now);
        }
        lastSeen = now;
        // The first reading is only the baseline; a change after it means data arrived.
        if (lastBuffered != NONE && buffered != lastBuffered) lastProgressAt = now;
        lastBuffered = buffered;
        long quiet = Math.max(QUIET_MS, capMs / 2);
        // One without its picture and sound yet may only be slow, and gets all the time the person chose (owner's log,
        // 2026-12-28: a slow server's channel was given up at 12 s and said not to work). Not while there is another
        // stream to try: the backup comes as soon as it always did (owner, the same day).
        sent |= buffered > 0;
        boolean nothingYet = !played && !sent;
        boolean stuck = quiet < capMs && now - lastProgressAt >= quiet && (!nothingYet || backup.getAsBoolean());
        if (!stuck && now - since < capMs) return Step.WAIT;
        if (takeReload(now)) {
            restart(now);
            return Step.RELOAD;
        }
        waitedLongest = nothingYet || now - since >= capMs;
        return Step.FAIL;
    }
}
