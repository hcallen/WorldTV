package app.worldtv;

/**
 * Something asked for while a list was still loading (Random, with no station there yet), done when that same load
 * brings the list. Each load has a number; a later load of the same list has another.
 */
final class LoadWait {
    private int load = -1;

    /** Waits for this load. */
    void on(int load) {
        this.load = load;
    }

    /** Waits no longer: something else was chosen meanwhile. */
    void cancel() {
        load = -1;
    }

    /** Whether it waited for this load, which has now come (or ended): it waits no longer. */
    boolean arrived(int load) {
        if (this.load != load) return false;
        this.load = -1;
        return true;
    }
}
