package app.worldtv;

import android.content.Context;
import android.os.Handler;

import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.Renderer;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DefaultAudioSink;
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo;
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector;
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;

import java.nio.ByteBuffer;
import java.util.ArrayList;

/**
 * Keeps H.264 pictures in one piece. Some broadcasts mark the start of a picture twice, once before its
 * settings and once before the picture itself. The player cuts at every mark, so the settings reach the
 * decoder as a picture of their own that never comes out. MediaTek decoders (Google TV Streamer) wait for
 * each of those, and after about 18 they take nothing more: the picture freezes while the sound goes on.
 * Here the settings wait for their picture and go to the decoder together with it.
 */
@UnstableApi
final class WholePictures extends DefaultRenderersFactory {
    /** Settings are small; anything longer is taken to hold a picture and isn't looked into. */
    static final int MAX_SETTINGS = 1024;

    /** Even volume, for the player this makes. */
    final VolumeLeveler leveler = new VolumeLeveler();

    WholePictures(Context context) {
        super(context);
        // A TV has only a few hardware video decoders for every app together (Google TV Streamer: 4, and
        // another app paused in the background can keep one). A pane that finds none free plays on the
        // software decoder instead of failing.
        setEnableDecoderFallback(true);
        // MP2 sound (broadcast TV) on TVs with no MP2 decoder of their own (Google TV, Fire TV): WorldTV's FFmpeg
        // one (app/libs) comes after the TV's decoders, so it plays only what none of them can (owner, 2026-12-20).
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON);
    }

    /**
     * Media3 1.6.1's text renderer keeps the first error a subtitle stream ever had (TextRenderer.streamError) for as
     * long as the player lives, and with one kept it holds playback up whenever the subtitles chosen have nothing
     * more to show for now. A pane's player goes from stream to stream: once one stream's subtitle piece had failed
     * to load, every later stream with quiet subtitles (a music channel's) stayed buffering though its picture and
     * sound were all there, until it was given up (found 2026-12-27 in the owner's log: "No data arrives: giving up
     * on this stream" 15 s after its picture, while its pieces kept arriving). Media3 1.8 keeps none and asks the
     * stream it has now; until WorldTV has that, the kept error is forgotten here, on the player's own thread, and
     * the renderer asks again by itself: an error of the stream it has now is found again at once, and handled as
     * before. Null once Media3 has no such thing any more: then this does nothing and can go.
     */
    static final java.lang.reflect.Field KEPT_TEXT_ERROR = keptTextError();

    private static java.lang.reflect.Field keptTextError() {
        try {
            java.lang.reflect.Field kept = androidx.media3.exoplayer.text.TextRenderer.class.getDeclaredField("streamError");
            kept.setAccessible(true);
            return kept;
        } catch (ReflectiveOperationException | RuntimeException gone) {
            return null;
        }
    }

    /** Has the player's text renderer forget the error it kept of a subtitle stream ({@link #KEPT_TEXT_ERROR}). */
    static void forgetTextError(androidx.media3.exoplayer.ExoPlayer player) {
        if (KEPT_TEXT_ERROR == null) return;
        for (int i = 0; i < player.getRendererCount(); i++) {
            Renderer text = player.getRenderer(i);
            if (!(text instanceof androidx.media3.exoplayer.text.TextRenderer)) continue;
            player.createMessage((type, none) -> {
                try {
                    KEPT_TEXT_ERROR.set(text, null);
                } catch (IllegalAccessException | RuntimeException kept) {
                    // It stays as Media3 has it.
                }
            }).send();
        }
    }

    @Override
    protected AudioSink buildAudioSink(Context context, boolean enableFloatOutput, boolean enableAudioTrackPlaybackParams) {
        return new DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(new AudioProcessor[]{leveler})
                .build();
    }

    @Override
    protected void buildVideoRenderers(Context context, int extensionRendererMode, MediaCodecSelector selector,
                                       boolean decoderFallback, Handler handler, VideoRendererEventListener listener,
                                       long joiningTimeMs, ArrayList<Renderer> out) {
        out.add(new VideoRenderer(new MediaCodecVideoRenderer.Builder(context)
                .setCodecAdapterFactory(getCodecAdapterFactory())
                .setMediaCodecSelector(selector)
                .setAllowedJoiningTimeMs(joiningTimeMs)
                .setEnableDecoderFallback(decoderFallback)
                .setEventHandler(handler)
                .setEventListener(listener)
                .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)));
    }

    private static final class VideoRenderer extends MediaCodecVideoRenderer {
        /** Settings waiting for the picture at settingsTimeUs: the first settingsLength bytes; 0 for none. */
        private final byte[] settings = new byte[MAX_SETTINGS];
        private int settingsLength;
        private long settingsTimeUs;
        /** Reused for every picture that gets settings, rather than a copy of the whole picture each time. */
        private final byte[] scratch = new byte[SCRATCH];

        VideoRenderer(Builder builder) {
            super(builder);
        }

        @Override
        protected boolean shouldDiscardDecoderInputBuffer(DecoderInputBuffer buffer) {
            MediaCodecInfo codec = getCodecInfo();
            if (codec != null && MimeTypes.VIDEO_H264.equals(codec.mimeType) && buffer.data != null && !buffer.isEncrypted()) {
                if (settingsLength > 0) {
                    // After a jump the settings belong to another moment; the new one brings its own.
                    if (settingsTimeUs == buffer.timeUs) prepend(settings, settingsLength, buffer.data, scratch);
                    settingsLength = 0;
                }
                if (!buffer.isLastSample() && !hasPicture(buffer.data)) {
                    settingsLength = buffer.data.position(); // no more than MAX_SETTINGS: see hasPicture
                    ByteBuffer from = buffer.data.duplicate();
                    from.flip();
                    from.get(settings, 0, settingsLength);
                    settingsTimeUs = buffer.timeUs;
                    buffer.clear();
                    return true;
                }
            }
            return super.shouldDiscardDecoderInputBuffer(buffer);
        }

        @Override
        protected DecoderReuseEvaluation canReuseCodec(MediaCodecInfo codec, Format oldFormat, Format newFormat) {
            DecoderReuseEvaluation reuse = super.canReuseCodec(codec, oldFormat, newFormat);
            if (reuse.result == DecoderReuseEvaluation.REUSE_RESULT_NO || !renewForSize(codec.name, oldFormat, newFormat)
                    && !renewAfterInterlaced(codec.name, oldFormat)) return reuse;
            return new DecoderReuseEvaluation(codec.name, oldFormat, newFormat,
                    DecoderReuseEvaluation.REUSE_RESULT_NO, DecoderReuseEvaluation.DISCARD_REASON_WORKAROUND);
        }
    }

    /**
     * Whether a stream of another picture size needs a decoder of its own. The emulator's decoders (goldfish) put
     * a picture of a new size into the old size's buffers: it shows small in a corner, or enlarged, over the last
     * picture. Real TVs' decoders change size by themselves (Fire TV checked), and keep the quick reuse.
     */
    static boolean renewForSize(String decoder, Format before, Format now) {
        return decoder.contains(".goldfish.") && (before.width != now.width || before.height != now.height);
    }

    /**
     * Whether what comes after a stream with interlaced pictures (1080i) needs a decoder of its own. The Google TV
     * Streamer's (c2.mtk) takes the first pictures of a stream without them and never gives one back: the channel
     * was given up as not working, and played when it was chosen again (owner's log, 2026-12-28; every time in
     * DecoderChangeDeviceTest). The Fire TV's MediaTek decoder (OMX.MTK) doesn't mind.
     */
    static boolean renewAfterInterlaced(String decoder, Format before) {
        return renewsAfterInterlaced && decoder.startsWith("c2.mtk.") && canBeInterlaced(before);
    }

    /** Off only in the test of what happens when a decoder is stuck all the same (Pane.decoderRenewed). */
    static volatile boolean renewsAfterInterlaced = true;

    /** Whether an H.264 stream's settings allow interlaced pictures; false when they can't be read. */
    static boolean canBeInterlaced(Format format) {
        if (!MimeTypes.VIDEO_H264.equals(format.sampleMimeType) || format.initializationData.isEmpty()) return false;
        byte[] settings = format.initializationData.get(0);
        int at = nextUnit(ByteBuffer.wrap(settings), 0, settings.length);
        if (at >= settings.length || (settings[at] & 0x1F) != 7) return false;
        try {
            return !androidx.media3.container.NalUnitUtil.parseSpsNalUnit(settings, at, settings.length).frameMbsOnlyFlag;
        } catch (RuntimeException unreadable) {
            return false;
        }
    }

    /** Whether the bytes before the buffer's position hold (part of) a picture, not only its settings. */
    static boolean hasPicture(ByteBuffer data) {
        int end = data.position();
        if (end > MAX_SETTINGS) return true;
        boolean settings = false;
        for (int i = nextUnit(data, 0, end); i < end; i = nextUnit(data, i, end)) {
            int type = data.get(i) & 0x1F;
            if (type >= 1 && type <= 5) return true;
            settings |= type >= 6 && type <= 9;
        }
        return !settings; // nothing recognizable: leave it alone
    }

    /** How much of a picture is moved at a time when settings go in front of it. */
    static final int SCRATCH = 8192;

    /**
     * Puts the first {@code length} bytes of {@code settings} in front of the picture, without the picture's own
     * start mark: there is one already. Skipped when they don't fit, as the decoder has had the same settings
     * before. The picture moves within its buffer, a piece at a time through {@code scratch}.
     */
    static void prepend(byte[] settings, int length, ByteBuffer data, byte[] scratch) {
        int end = data.position(), from = 0;
        int first = nextUnit(data, 0, Math.min(end, 16));
        if (first < end && first < 16 && (data.get(first) & 0x1F) == 9) {
            int second = nextUnit(data, first, Math.min(end, first + 16));
            if (second < Math.min(end, first + 16)) from = second - 3; // keeps the next unit's 00 00 01
        }
        int picture = end - from;
        if (length + picture > data.capacity()) return;
        move(data, from, length, picture, scratch);
        data.clear();
        data.put(settings, 0, length);
        data.position(length + picture);
    }

    /** Moves {@code count} bytes within {@code data} from one place to another; the two may overlap. */
    static void move(ByteBuffer data, int from, int to, int count, byte[] scratch) {
        ByteBuffer read = data.duplicate(), write = data.duplicate();
        read.clear();
        write.clear();
        boolean later = to > from; // then from the end, so nothing is written over before it is read
        for (int done = 0; done < count; ) {
            int n = Math.min(count - done, scratch.length);
            int at = later ? count - done - n : done;
            read.position(from + at);
            read.get(scratch, 0, n);
            write.position(to + at);
            write.put(scratch, 0, n);
            done += n;
        }
    }

    /** The index just after the next 00 00 01 at or after {@code from}, or {@code end}. */
    private static int nextUnit(ByteBuffer data, int from, int end) {
        for (int i = from; i + 3 < end; i++) {
            if (data.get(i) == 0 && data.get(i + 1) == 0 && data.get(i + 2) == 1) return i + 3;
        }
        return end;
    }
}
