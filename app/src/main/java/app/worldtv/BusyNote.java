package app.worldtv;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A little pop-up at the bottom that says what is being updated, for as long as it takes, and then, when asked, what
 * the update brought ({@link #tell}). It never takes the highlight, and stays away in full screen. WorldTV's short messages
 * are said in it too, there as well ({@link #say}). Used on the UI thread only.
 */
final class BusyNote extends LinearLayout {
    /** Work that is over sooner doesn't show at all. */
    private static final long SHOW_AFTER = 400;
    /** It stays this long after the last of the work, so one file after another doesn't make it blink. */
    private static final long HIDE_AFTER = 600;
    /** How long what was told stays: as long as a long toast. */
    static final long TELL_MS = 3500;

    /** How long a short message stays, and a longer one. */
    static final long SAY_MS = 2500;
    private static final int LONG_TEXT = 45;

    private final Map<String, String> jobs = new LinkedHashMap<>(); // what is going on → its text, the newest last
    private final TextView label;
    private final ProgressBar spinner;
    private final Runnable show = this::fadeIn, hide = this::fadeOut, untell = () -> {
        told = null;
        update();
    }, unsay = () -> {
        said = null;
        update();
    };
    private boolean allowed = true, up;
    /** What the last update brought, while it shows; null when nothing is told. */
    private String told;
    /** The short message that shows, over all else; null when there is none. */
    private String said;

    BusyNote(Context c, int color) {
        super(c);
        float dp = getResources().getDisplayMetrics().density;
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Math.round(14 * dp), Math.round(8 * dp), Math.round(16 * dp), Math.round(8 * dp));
        GradientDrawable back = new GradientDrawable();
        back.setColor(color);
        back.setCornerRadius(Palette.RADIUS * dp); // squarish, like the filters
        setBackground(back);
        setOutlineProvider(null);
        setTranslationZ(dp); // above the pages that come to the front
        spinner = new ProgressBar(c);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(Color.WHITE));
        LayoutParams sp = new LayoutParams(Math.round(16 * dp), Math.round(16 * dp));
        sp.setMarginEnd(Math.round(10 * dp));
        addView(spinner, sp);
        label = new TextView(c);
        label.setTextColor(Color.WHITE);
        label.setTextSize(14);
        label.setTypeface(Palette.Type.STRONG);
        label.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE); // read out, as Android's own messages are
        label.setGravity(Gravity.CENTER); // what is told can take several rows, each centered
        label.setMaxWidth(getResources().getDisplayMetrics().widthPixels / 2); // beside the preview's column it fits between that and the menu;
        addView(label);
        setVisibility(GONE);
    }

    void start(String job, String text) {
        jobs.remove(job);
        jobs.put(job, text);
        update();
    }

    void done(String job) {
        if (jobs.remove(job) != null) update();
    }

    /**
     * Says what an update brought, a row each for what and how much (owner, 2026-12-20), in place of the work it
     * was: the same blue note, without its spinner, for {@link #TELL_MS}. Work that starts meanwhile comes first.
     */
    void tell(String text) {
        told = text;
        removeCallbacks(untell);
        postDelayed(untell, TELL_MS);
        update();
        if (allowed && !up) { // at once: the work it follows was shown already, or it was over too soon to be
            removeCallbacks(show);
            fadeIn();
        }
    }

    /**
     * A short message ("Food Network · Added to Cooking"), at once and in full screen too, in place of Android's own, which looks
     * different on every TV and lies on the keys (owner, 2026-12-30: "make its style mesh with the app's"). A new one takes its
     * place; what was there before comes back after it.
     */
    void say(String text) {
        said = text;
        removeCallbacks(unsay);
        postDelayed(unsay, sayMs(text));
        update();
        if (!up) {
            removeCallbacks(show);
            fadeIn();
        }
    }

    static long sayMs(String text) {
        return text.length() > LONG_TEXT ? TELL_MS : SAY_MS;
    }

    /** Not over what is being watched, but for a short message. */
    void allow(boolean on) {
        if (allowed == on) return;
        allowed = on;
        if (!on && said == null) {
            removeCallbacks(show);
            removeCallbacks(hide);
            animate().cancel();
            up = false;
            setVisibility(GONE);
        }
        update();
    }

    private void update() {
        String newest = allowed ? told : null; // in full screen what was said stays while it fades out, not work it doesn't tell of
        if (allowed) for (String text : jobs.values()) newest = text;
        if (said != null) newest = said;
        if (newest != null) UiWrites.setIfChanged(label, newest);
        // The spinner while there is work; gone while something is told; else as it was, while the note fades out.
        int spins = said != null || !allowed ? GONE : !jobs.isEmpty() ? VISIBLE : told != null ? GONE : spinner.getVisibility();
        if (spinner.getVisibility() != spins) spinner.setVisibility(spins);
        boolean wanted = said != null || allowed && (!jobs.isEmpty() || told != null);
        removeCallbacks(wanted ? hide : show);
        if (wanted == up) return;
        Runnable change = wanted ? show : hide;
        removeCallbacks(change);
        postDelayed(change, wanted ? SHOW_AFTER : HIDE_AFTER);
    }

    private void fadeIn() {
        up = true;
        animate().cancel();
        if (getVisibility() != VISIBLE) setAlpha(0); // else on from where a fade out had got to, not blinking
        setVisibility(VISIBLE);
        animate().alpha(1).setDuration(150).withEndAction(null).start();
    }

    private void fadeOut() {
        up = false;
        animate().alpha(0).setDuration(250).withEndAction(() -> setVisibility(View.GONE)).start();
    }
}
