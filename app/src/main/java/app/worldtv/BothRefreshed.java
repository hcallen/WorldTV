package app.worldtv;

/** What Refresh lists now brought for TV and for Radio, told together once both are done, a row each, TV's first (owner, 2026-12-29). */
final class BothRefreshed {
    private String tv, radio;

    /**
     * @param text what was updated, and on a row of its own what changed: here on the same one, as four rows cover Settings' own
     * @return what to tell now, or null while the other one is still on its way
     */
    String done(boolean radioList, String text) {
        String row = text.replace("\n", Channel.KINDS_TIGHT);
        if (radioList) radio = row;
        else tv = row;
        return tv == null || radio == null ? null : tv + "\n" + radio;
    }
}
