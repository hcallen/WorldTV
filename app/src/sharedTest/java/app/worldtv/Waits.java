package app.worldtv;

import java.util.function.BooleanSupplier;

/** For the unit tests and the device tests alike: waiting for what another thread does, and reading lists. */
final class Waits {
    private Waits() {}

    /** The channels' names, in their order (a list of anything else fails). */
    static java.util.List<String> names(java.util.List<?> channels) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (Object c : channels) out.add(((Channel) c).name);
        return out;
    }

    /** Looks every everyMs, up to ms (and once more then), until it is there. @return whether it got there */
    static boolean until(BooleanSupplier there, long ms, long everyMs) throws InterruptedException {
        long until = System.nanoTime() + ms * 1_000_000;
        while (true) {
            if (there.getAsBoolean()) return true;
            if (System.nanoTime() - until >= 0) return false;
            Thread.sleep(everyMs);
        }
    }
}
