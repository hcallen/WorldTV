package app.worldtv;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.function.LongSupplier;

/**
 * Which countries are in prime time: 8 to 11 PM there, or the hours chosen in Settings (owner, 2026-12-19). A country
 * with several time zones goes by the one most of its people live in, and the TV's own by the TV's. Loaded only once something asks, so it costs
 * nothing while the setting is off. Used on the UI thread only.
 */
final class PrimeTime {
    /** Minutes of the day. */
    static final int DEFAULT_FROM = 20 * 60, DEFAULT_TO = 23 * 60, DAY = 24 * 60;
    /** Every time zone is a whole number of quarter hours from UTC: prime time starts and ends only at one. */
    static final long STEP_MS = 15 * Util.MINUTE_MS;
    private static final long MINUTE_MS = Util.MINUTE_MS, DAY_MS = DAY * MINUTE_MS;

    /**
     * Country codes with their zone, by the names Android 7 knows too (Europe/Kiev, not Europe/Kyiv). Those that have
     * changed their hours since 2016 and now keep them all year are given by those hours: a TV may not know of it
     * (Kazakhstan was an hour ahead on one).
     */
    private static final Map<String, String> ZONES = zones("""
            AD Europe/Andorra, AE Asia/Dubai, AF Asia/Kabul, AG America/Antigua, AI America/Anguilla,
            AL Europe/Tirane, AM Asia/Yerevan, AO Africa/Luanda, AR America/Argentina/Buenos_Aires,
            AS Pacific/Pago_Pago, AT Europe/Vienna, AU Australia/Sydney, AW America/Aruba, AX Europe/Mariehamn,
            AZ Asia/Baku, BA Europe/Sarajevo, BB America/Barbados, BD Asia/Dhaka, BE Europe/Brussels,
            BF Africa/Ouagadougou, BG Europe/Sofia, BH Asia/Bahrain, BI Africa/Bujumbura, BJ Africa/Porto-Novo,
            BL America/St_Barthelemy, BM Atlantic/Bermuda, BN Asia/Brunei, BO America/La_Paz,
            BQ America/Kralendijk, BR GMT-03:00, BS America/Nassau, BT Asia/Thimphu, BW Africa/Gaborone,
            BY Europe/Minsk, BZ America/Belize, CA America/Toronto, CC Indian/Cocos, CD Africa/Kinshasa,
            CF Africa/Bangui, CG Africa/Brazzaville, CH Europe/Zurich, CI Africa/Abidjan, CK Pacific/Rarotonga,
            CL America/Santiago, CM Africa/Douala, CN Asia/Shanghai, CO America/Bogota, CR America/Costa_Rica,
            CU America/Havana, CV Atlantic/Cape_Verde, CW America/Curacao, CX Indian/Christmas, CY Asia/Nicosia,
            CZ Europe/Prague, DE Europe/Berlin, DJ Africa/Djibouti, DK Europe/Copenhagen, DM America/Dominica,
            DO America/Santo_Domingo, DZ Africa/Algiers, EC America/Guayaquil, EE Europe/Tallinn, EG Africa/Cairo,
            EH GMT+00:00, ER Africa/Asmara, ES Europe/Madrid, ET Africa/Addis_Ababa, FI Europe/Helsinki,
            FJ GMT+12:00, FK Atlantic/Stanley, FM Pacific/Pohnpei, FO Atlantic/Faroe, FR Europe/Paris,
            GA Africa/Libreville, GB Europe/London, GD America/Grenada, GE Asia/Tbilisi, GF America/Cayenne,
            GG Europe/Guernsey, GH Africa/Accra, GI Europe/Gibraltar, GL America/Godthab, GM Africa/Banjul,
            GN Africa/Conakry, GP America/Guadeloupe, GQ Africa/Malabo, GR Europe/Athens, GT America/Guatemala,
            GU Pacific/Guam, GW Africa/Bissau, GY America/Guyana, HK Asia/Hong_Kong, HN America/Tegucigalpa,
            HR Europe/Zagreb, HT America/Port-au-Prince, HU Europe/Budapest, ID Asia/Jakarta, IE Europe/Dublin,
            IL Asia/Jerusalem, IM Europe/Isle_of_Man, IN Asia/Kolkata, IO Indian/Chagos, IQ Asia/Baghdad,
            IR GMT+03:30, IS Atlantic/Reykjavik, IT Europe/Rome, JE Europe/Jersey, JM America/Jamaica,
            JO GMT+03:00, JP Asia/Tokyo, KE Africa/Nairobi, KG Asia/Bishkek, KH Asia/Phnom_Penh,
            KI Pacific/Tarawa, KM Indian/Comoro, KN America/St_Kitts, KP GMT+09:00, KR Asia/Seoul,
            KW Asia/Kuwait, KY America/Cayman, KZ GMT+05:00, LA Asia/Vientiane, LB Asia/Beirut,
            LC America/St_Lucia, LI Europe/Vaduz, LK Asia/Colombo, LR Africa/Monrovia, LS Africa/Maseru,
            LT Europe/Vilnius, LU Europe/Luxembourg, LV Europe/Riga, LY Africa/Tripoli, MA GMT+00:00,
            MC Europe/Monaco, MD Europe/Chisinau, ME Europe/Podgorica, MF America/Marigot, MG Indian/Antananarivo,
            MH Pacific/Majuro, MK Europe/Skopje, ML Africa/Bamako, MM Asia/Rangoon, MN GMT+08:00,
            MO Asia/Macau, MP Pacific/Saipan, MQ America/Martinique, MR Africa/Nouakchott, MS America/Montserrat,
            MT Europe/Malta, MU Indian/Mauritius, MV Indian/Maldives, MW Africa/Blantyre, MX GMT-06:00,
            MY Asia/Kuala_Lumpur, MZ Africa/Maputo, NA GMT+02:00, NC Pacific/Noumea, NE Africa/Niamey,
            NF Pacific/Norfolk, NG Africa/Lagos, NI America/Managua, NL Europe/Amsterdam, NO Europe/Oslo,
            NP Asia/Kathmandu, NR Pacific/Nauru, NU Pacific/Niue, NZ Pacific/Auckland, OM Asia/Muscat,
            PA America/Panama, PE America/Lima, PF Pacific/Tahiti, PG Pacific/Port_Moresby, PH Asia/Manila,
            PK Asia/Karachi, PL Europe/Warsaw, PM America/Miquelon, PN Pacific/Pitcairn, PR America/Puerto_Rico,
            PS Asia/Gaza, PT Europe/Lisbon, PW Pacific/Palau, PY GMT-03:00, QA Asia/Qatar,
            RE Indian/Reunion, RO Europe/Bucharest, RS Europe/Belgrade, RU Europe/Moscow, RW Africa/Kigali,
            SA Asia/Riyadh, SB Pacific/Guadalcanal, SC Indian/Mahe, SD GMT+02:00, SE Europe/Stockholm,
            SG Asia/Singapore, SH Atlantic/St_Helena, SI Europe/Ljubljana, SJ Arctic/Longyearbyen,
            SK Europe/Bratislava, SL Africa/Freetown, SM Europe/San_Marino, SN Africa/Dakar, SO Africa/Mogadishu,
            SR America/Paramaribo, SS GMT+02:00, ST GMT+00:00, SV America/El_Salvador,
            SX America/Lower_Princes, SY GMT+03:00, SZ Africa/Mbabane, TC America/Grand_Turk,
            TD Africa/Ndjamena, TG Africa/Lome, TH Asia/Bangkok, TJ Asia/Dushanbe, TK Pacific/Fakaofo,
            TL Asia/Dili, TM Asia/Ashgabat, TN Africa/Tunis, TO GMT+13:00, TR GMT+03:00,
            TT America/Port_of_Spain, TV Pacific/Funafuti, TW Asia/Taipei, TZ Africa/Dar_es_Salaam, UA Europe/Kiev,
            UG Africa/Kampala, US America/New_York, UY America/Montevideo, UZ Asia/Tashkent, VA Europe/Vatican,
            VC America/St_Vincent, VE GMT-04:00, VG America/Tortola, VI America/St_Thomas,
            VN Asia/Ho_Chi_Minh, VU Pacific/Efate, WF Pacific/Wallis, WS GMT+13:00, XK Europe/Belgrade,
            YE Asia/Aden, YT Indian/Mayotte, ZA Africa/Johannesburg, ZM Africa/Lusaka, ZW Africa/Harare
            """);

    /** The time it is; a test sets its own. */
    static LongSupplier clock = System::currentTimeMillis;

    private static int from = DEFAULT_FROM, to = DEFAULT_TO;
    private static String homeCountry = "", homeZone = "";
    private static Set<String> countries = Collections.emptySet();
    private static long countriesStep = Long.MIN_VALUE;

    private PrimeTime() {
    }

    private static Map<String, String> zones(String table) {
        Map<String, String> out = new HashMap<>();
        for (String entry : table.trim().split(",\\s+")) {
            int space = entry.indexOf(' ');
            out.put(entry.substring(0, space), entry.substring(space + 1));
        }
        return out;
    }

    /** From when to when, in minutes of the day: past midnight when it ends before it starts, all day when both are the same. */
    static void range(int fromMinute, int toMinute) {
        if (from == fromMinute && to == toMinute) return;
        from = fromMinute;
        to = toMinute;
        countriesStep = Long.MIN_VALUE;
    }

    /** The TV's own country goes by the TV's time zone: it is prime time there when it is on the TV's clock. */
    static void home(String country, String zone) {
        if (country.equals(homeCountry) && zone.equals(homeZone)) return;
        homeCountry = country;
        homeZone = zone;
        countriesStep = Long.MIN_VALUE;
    }

    private static String code(String country) {
        return country == null ? "" : Util.isoCode(country);
    }

    /** The zone a country goes by; null for none, such as an international channel's. */
    static String zone(String country) {
        String code = code(country), zone = ZONES.get(code);
        return zone != null && code.equals(homeCountry) ? homeZone : zone;
    }

    static Set<String> zones() {
        return new HashSet<>(ZONES.values());
    }

    /** The countries (ISO codes) in prime time now; worked out once each quarter of an hour. */
    static Set<String> countries() {
        long now = clock.getAsLong(), step = Math.floorDiv(now, STEP_MS);
        if (step != countriesStep) {
            Set<String> found = new HashSet<>();
            for (String country : ZONES.keySet()) if (in(zone(country), now)) found.add(country);
            countries = found;
            countriesStep = step;
        }
        return countries;
    }

    /** Whether it is prime time in a country now. */
    static boolean now(String country) {
        return countries().contains(code(country));
    }

    private static boolean in(String zone, long time) {
        return in(TimeZone.getTimeZone(zone).getOffset(time) / (int) MINUTE_MS, time);
    }

    /** Whether it is prime time at this time, this many minutes from UTC. */
    static boolean in(int offset, long time) {
        long since = Math.floorMod(time + (offset - from) * MINUTE_MS, DAY_MS);
        long length = Math.floorMod(to - from, DAY);
        return length == 0 || since < length * MINUTE_MS;
    }

    /** Milliseconds until a country may enter or leave prime time; a second at least, so a timer that is early isn't late. */
    static long untilNextStep() {
        return Util.untilNext(clock.getAsLong(), STEP_MS);
    }
}
