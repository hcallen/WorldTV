package app.worldtv;

/** Prime time's clock in the tests' hands (the unit tests' and the device tests' alike). */
final class PrimeClock {
    private PrimeClock() {
    }

    /** Prime time goes by this moment, such as "2026-12-28T19:30:00Z". */
    static void at(String utc) {
        long time = java.time.Instant.parse(utc).toEpochMilli();
        PrimeTime.clock = () -> time;
    }

    /** Prime time as it is without any settings: the real clock, its own hours, no country of the TV's own. */
    static void reset() {
        PrimeTime.clock = System::currentTimeMillis;
        PrimeTime.range(PrimeTime.DEFAULT_FROM, PrimeTime.DEFAULT_TO);
        PrimeTime.home("", "");
    }
}
