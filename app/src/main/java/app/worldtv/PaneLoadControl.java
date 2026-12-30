package app.worldtv;

import androidx.media3.common.Timeline;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.analytics.PlayerId;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.TrackGroupArray;
import androidx.media3.exoplayer.trackselection.ExoTrackSelection;
import androidx.media3.exoplayer.upstream.Allocator;
import androidx.media3.exoplayer.upstream.DefaultAllocator;

/**
 * A pane's buffering: as one stream's while it is the only one, as multi-view's while there are several. It
 * follows as panes come and go, without rebuilding the player (which would stop the stream for a moment).
 * With Low memory mode on, one stream alone loads less ahead, and what it has played gives its memory back.
 * Both share the memory they buffer into and hear of everything the player does; only the one in use decides.
 */
@UnstableApi
final class PaneLoadControl implements LoadControl {
    private final DefaultAllocator allocator = new DefaultAllocator(true, androidx.media3.common.C.DEFAULT_BUFFER_SEGMENT_SIZE);
    /**
     * In Low memory mode one stream alone stops here, or where its tracks would anyway (sound alone at 12.5 MB);
     * else at media3's own up to 144 MB, of the 192 MB some TVs give an app.
     */
    private static final int LOW_MEMORY_AHEAD = 64 << 20;
    /** Media3's own, with its own defaults: it only tells what it buffers for the tracks. */
    private final LoadControl single = new DefaultLoadControl(allocator, DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
            DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
            DefaultLoadControl.DEFAULT_TARGET_BUFFER_BYTES, DefaultLoadControl.DEFAULT_PRIORITIZE_TIME_OVER_SIZE_THRESHOLDS,
            DefaultLoadControl.DEFAULT_BACK_BUFFER_DURATION_MS, DefaultLoadControl.DEFAULT_RETAIN_BACK_BUFFER_FROM_KEYFRAME) {
        @Override protected int calculateTargetBufferBytes(ExoTrackSelection[] selections) {
            return trackTarget = super.calculateTargetBufferBytes(selections);
        }
    };
    private final LoadControl multi = MainActivity.multiViewLoadControl(allocator);
    private final LoadControl[] all = {single, multi};
    /** Set on the main thread, read on the player's while it loads. */
    volatile boolean multiView, lowMemory;
    /** What media3 would buffer for the tracks playing, in bytes; 0 while stopped. */
    private int trackTarget;
    /** Whether the memory kept for loading is Low memory mode's now, and not what media3 set. */
    private boolean lowered;

    /** Whether Low memory mode is what decides now: with several streams multi-view's own, smaller buffers do. */
    boolean savesMemory() {
        return lowMemory && !multiView;
    }

    LoadControl inUse() {
        return multiView ? multi : single;
    }

    /** Low memory mode's limit is reached: it stops there, even where media3 would load on. */
    private boolean full() {
        return savesMemory() && allocator.getTotalBytesAllocated() >= LOW_MEMORY_AHEAD;
    }

    /**
     * The memory kept for loading follows the mode. Without Low memory mode it is media3's own, which it sets for the
     * tracks, and is left alone. In Low memory mode it is no more than that mode's limit, and what was played goes back
     * to the TV past it (media3 itself keeps it to load into again); what is still to be played stays. Called as the
     * player loads, and from the main thread as the mode changes.
     */
    synchronized void keepToTarget() {
        boolean saves = savesMemory();
        if (saves || lowered) allocator.setTargetBufferSize(saves ? Math.min(trackTarget, LOW_MEMORY_AHEAD) : trackTarget);
        lowered = saves;
        if (saves) allocator.trim();
    }

    @Override public void onPrepared(PlayerId id) {
        for (LoadControl c : all) c.onPrepared(id);
    }

    @Override public synchronized void onTracksSelected(Parameters p, TrackGroupArray groups, ExoTrackSelection[] selections) {
        for (LoadControl c : all) c.onTracksSelected(p, groups, selections);
        keepToTarget();
    }

    @Override public synchronized void onStopped(PlayerId id) {
        trackTarget = 0;
        for (LoadControl c : all) c.onStopped(id);
    }

    @Override public synchronized void onReleased(PlayerId id) {
        trackTarget = 0;
        for (LoadControl c : all) c.onReleased(id);
    }

    @Override public Allocator getAllocator() {
        return allocator;
    }

    @Override public long getBackBufferDurationUs(PlayerId id) {
        return inUse().getBackBufferDurationUs(id);
    }

    @Override public boolean retainBackBufferFromKeyframe(PlayerId id) {
        return inUse().retainBackBufferFromKeyframe(id);
    }

    @Override public boolean shouldContinueLoading(Parameters p) {
        keepToTarget();
        return inUse().shouldContinueLoading(p) && !full();
    }

    @Override public boolean shouldStartPlayback(Parameters p) {
        return inUse().shouldStartPlayback(p) || full(); // no more would come to wait for
    }

    @Override public boolean shouldContinuePreloading(Timeline timeline, MediaSource.MediaPeriodId id, long bufferedDurationUs) {
        return inUse().shouldContinuePreloading(timeline, id, bufferedDurationUs);
    }
}
