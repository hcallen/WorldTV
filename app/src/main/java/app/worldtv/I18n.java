package app.worldtv;

import java.text.Collator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Menu language. Strings are written in English in the code and looked up here; anything missing
 * falls back to English. Country names come from Android's own locale data, so every country is covered.
 */
final class I18n {
    /** Setting values, and how each language is shown in the picker (in its own language). */
    static final String[] CODES = {"auto", "en", "es", "fr", "de", "pt", "it", "el", "zh", "ja", "ko", "hi", "vi", "th", "id"};
    static final String[] NAMES = {"Device language", "English", "Español", "Français", "Deutsch", "Português", "Italiano",
            "Ελληνικά", "中文（简体）", "日本語", "한국어", "हिन्दी", "Tiếng Việt", "ไทย", "Bahasa Indonesia"};

    /** Translation columns: the European languages here, the Asian ones in {@link I18nAsia}, Greek in {@link I18nGreek}. */
    static final String[] COLUMNS = {"es", "fr", "de", "pt", "it", "zh", "ja", "ko", "hi", "vi", "th", "id", "el"};
    static final Map<String, String[]> T = new HashMap<>();
    private static int col = -1; // -1 = English
    private static Locale locale = Locale.ENGLISH;
    private static Collator collator = collator(Locale.ENGLISH);
    private static final java.util.concurrent.atomic.AtomicInteger VERSION = new java.util.concurrent.atomic.AtomicInteger();

    /** Increments whenever menu language or catalog country names change, so cached row descriptions stay accurate. */
    static int version() {
        return VERSION.get();
    }

    /** Sorting ignores case and accents, as the menu language does (Spanish keeps Ñ its own letter). */
    private static Collator collator(Locale locale) {
        Collator c = Collator.getInstance(locale);
        c.setStrength(Collator.PRIMARY);
        return c;
    }

    static synchronized void set(String code) {
        String lang = code == null || code.equals("auto") ? Locale.getDefault().getLanguage() : code;
        if (lang.equals("in")) lang = "id"; // Android still reports Indonesian by its old code
        col = -1;
        for (int i = 0; i < COLUMNS.length; i++) if (COLUMNS[i].equals(lang)) col = i;
        locale = col < 0 ? Locale.ENGLISH : lang.equals("zh") ? Locale.SIMPLIFIED_CHINESE : new Locale(lang);
        collator = collator(locale);
        SORT_KEYS.clear();
        COUNTRY_NAMES.clear();
        VERSION.incrementAndGet();
    }

    /** The menu language's place in {@link #COLUMNS}, or -1 for English. */
    static int column() {
        return col;
    }

    static Locale locale() {
        return locale;
    }

    /** A language's name in the menu language ("en-US" and "eng" are English too), or "" when unknown. */
    static String languageName(String tag) {
        if (tag == null || tag.isEmpty() || tag.equals("und")) return "";
        String name = Locale.forLanguageTag(tag).getDisplayLanguage(locale());
        if (name == null || name.isEmpty()) return "";
        return capital(name);
    }

    /** Settings' section General: its own text, as the channel category General is another word in many languages. */
    static final String GENERAL_SETTINGS = "General (settings)";

    static String t(String en) {
        if (col < 0) return en.equals(GENERAL_SETTINGS) ? "General" : en;
        String[] tr = T.get(en);
        return tr != null && tr[col] != null ? tr[col] : en;
    }

    /** Whether a text has a translation into every menu language. */
    static boolean translated(String en) {
        String[] tr = T.get(en);
        if (tr == null) return false;
        for (String x : tr) if (x == null || x.isEmpty()) return false;
        return true;
    }

    /** Translates a template, then fills in its %s / %d. Numbers are kept plain (no 1.674 vs 1,674). */
    static String f(String en, Object... args) {
        return String.format(Locale.ROOT, t(en), args);
    }

    /**
     * A text with a capital first letter, in the languages that have them: the start of a line or of a key's
     * description. The letter's own capital, so a Greek one keeps its accent ("Άνοιγμα"), which toUpperCase drops.
     */
    static String capital(String text) {
        if (text == null || text.isEmpty()) return text;
        int first = text.codePointAt(0), big = Character.toTitleCase(first);
        return big == first ? text : new StringBuilder(text.length()).appendCodePoint(big).append(text, Character.charCount(first), text.length()).toString();
    }

    static String upper(String en) {
        String s = t(en).toUpperCase(locale);
        return locale.getLanguage().equals("el") ? withoutTonos(s) : s;
    }

    /** The accent (tonos) on Greek capitals, but not the one on Ή ("or"), which keeps it to differ from Η ("the"). */
    private static final java.util.regex.Pattern TONOS =
            java.util.regex.Pattern.compile("(?<!(?<!\\p{L})Η)\u0301|\u0301(?=\\p{L})");

    /** Greek is written without accents in capitals. Android's toUpperCase drops them itself; plain Java's doesn't. */
    private static String withoutTonos(String capitals) {
        String parts = java.text.Normalizer.normalize(capitals, java.text.Normalizer.Form.NFD);
        return java.text.Normalizer.normalize(TONOS.matcher(parts).replaceAll(""), java.text.Normalizer.Form.NFC);
    }

    /** The TV catalog's categories as it names them (they come with the channel list, so they are nowhere else in the code). */
    static final String[] CATEGORIES = {"Animation", "Auto", "Business", "Classic", "Comedy", "Cooking", "Culture", "Documentary",
            "Education", "Entertainment", "Family", "General", "Interactive", "Kids", "Legislative", "Lifestyle", "Movies", "Music",
            "News", "Outdoor", "Public", "Relax", "Religious", "Science", "Series", "Shop", "Sports", "Travel", "Weather", "Woman"};

    /** A saved TV channel's categories in the menu language of now: they were saved in the one of then. Others stay as they are. */
    static String savedCategories(String names) {
        if (names.isEmpty()) return names;
        String[] parts = names.split(" / |, ");
        for (int i = 0; i < parts.length; i++) parts[i] = savedCategory(parts[i]);
        return String.join(Channel.BETWEEN, parts);
    }

    private static String savedCategory(String name) {
        for (String en : CATEGORIES) if (t(en).equals(name)) return name; // mostly the language hasn't changed
        for (String en : CATEGORIES) if (en.equals(name) || java.util.Arrays.asList(T.get(en)).contains(name)) return t(en);
        return CLASSIC_BEFORE.contains(name) ? t("Classic") : name;
    }

    /** Classic in Japanese and Korean until 2026.12.14, as channels saved then still have it. */
    private static final java.util.List<String> CLASSIC_BEFORE = java.util.Arrays.asList("クラシック", "클래식");

    /** "1 channel" / "12 channels", "1 station" / "12 stations". */
    static String count(int n, boolean radio) {
        if (n == 1) return t(radio ? "1 station" : "1 channel");
        return f(radio ? "%d stations" : "%d channels", n);
    }

    /** The same of new ones: "1 new channel" / "12 new channels". */
    static String countNew(int n, boolean radio) {
        if (n == 1) return t(radio ? "1 new station" : "1 new channel");
        return f(radio ? "%d new stations" : "%d new channels", n);
    }

    // Android looks these up slowly; lists and searches ask for them again and again.
    private static final Map<String, String> COUNTRY_NAMES = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, String> ENGLISH_NAMES = new java.util.concurrent.ConcurrentHashMap<>();

    /** The TV catalog's English country names by code (iptv-org's), so radio and Stats name countries as TV does. */
    private static volatile Map<String, String> catalogNames = java.util.Collections.emptyMap();

    static void catalogCountryNames(Map<String, String> names) {
        catalogNames = names;
        VERSION.incrementAndGet();
    }

    /** Those names, as set last: country() names countries with them, so lists named before are named again. */
    static Map<String, String> catalogNames() {
        return catalogNames;
    }

    /**
     * A country's name in the menu language, by its code, whatever name a directory sent (radio-browser.info writes
     * "The United States Of America"). In English that is the TV catalog's name, else Android's; in other languages
     * Android's. The fallback only for a code neither knows.
     */
    static String country(String code, String fallback) {
        if (code == null || code.length() != 2) return fallback;
        String c = Util.isoCode(code);
        if (col < 0) {
            String n = countryInEnglish(c);
            return n.isEmpty() ? fallback : n;
        }
        String n = COUNTRY_NAMES.get(c);
        if (n == null) COUNTRY_NAMES.put(c, n = new Locale("", c).getDisplayCountry(locale));
        return n.isEmpty() || n.equalsIgnoreCase(c) ? fallback : n;
    }

    /** A country's name as the lists show it in English: the TV catalog's, else Android's; "" for a code neither knows. */
    static String countryInEnglish(String code) {
        if (code == null || code.length() != 2) return "";
        String c = Util.isoCode(code), n = catalogNames.get(c);
        return n != null ? n : countryEnglish(c);
    }

    /** The English country name, so English searches keep working in any language. */
    static String countryEnglish(String code) {
        if (code == null || code.length() != 2) return "";
        String c = Util.isoCode(code);
        String n = ENGLISH_NAMES.get(c);
        if (n == null) ENGLISH_NAMES.put(c, n = new Locale("", c).getDisplayCountry(Locale.ENGLISH));
        return n.equalsIgnoreCase(c) ? "" : n;
    }

    /** Well-known former or informal names, so searching "turkey" finds Türkiye, "holland" the Netherlands, etc. */
    private static final Map<String, String> ISO3 = new HashMap<>();
    private static final Map<String, String> ALIASES = new HashMap<>();

    static {
        for (String code : Locale.getISOCountries()) {
            try {
                ISO3.put(code, new Locale("", code).getISO3Country().toLowerCase(Locale.ROOT));
            } catch (java.util.MissingResourceException ignored) {
                // Some older TVs ship partial locale tables.
            }
        }
        ALIASES.put("TR", "turkey turkiye");
        ALIASES.put("CZ", "czech republic czechia");
        ALIASES.put("SZ", "swaziland");
        ALIASES.put("CI", "ivory coast cote d'ivoire");
        ALIASES.put("MK", "macedonia");
        ALIASES.put("MM", "burma");
        ALIASES.put("CV", "cape verde");
        ALIASES.put("TL", "east timor");
        ALIASES.put("NL", "holland");
        ALIASES.put("GB", "uk britain great britain england scotland wales northern ireland");

        ALIASES.put("US", "usa america united states of america the states estados unidos eeuu");
        ALIASES.put("DE", "deutschland alemania allemagne");
        ALIASES.put("ES", "espana");
        ALIASES.put("BR", "brasil");
        ALIASES.put("IT", "italia");
        ALIASES.put("JP", "nihon nippon");
        ALIASES.put("IN", "bharat");
        ALIASES.put("CN", "prc people's republic of china");
        ALIASES.put("CH", "schweiz suisse svizzera");
        ALIASES.put("NZ", "aotearoa");
        ALIASES.put("GR", "hellas ellada");
        ALIASES.put("SA", "ksa");
        ALIASES.put("PH", "pilipinas");
        ALIASES.put("IE", "eire");
        ALIASES.put("AT", "osterreich");
        ALIASES.put("TH", "siam");
        ALIASES.put("LK", "ceylon");
        ALIASES.put("KH", "kampuchea");
        ALIASES.put("KR", "korea south korea");
        ALIASES.put("KP", "north korea");
        ALIASES.put("RU", "russia russian federation");
        ALIASES.put("VA", "vatican holy see");
        ALIASES.put("CD", "congo kinshasa drc");
        ALIASES.put("CG", "congo brazzaville");
        ALIASES.put("AE", "uae emirates");
        ALIASES.put("PS", "palestine");
        ALIASES.put("BO", "bolivia");
        ALIASES.put("VE", "venezuela");
        ALIASES.put("IR", "iran persia");
        ALIASES.put("LA", "laos");
        ALIASES.put("SY", "syria");
        ALIASES.put("TW", "taiwan");
        ALIASES.put("VN", "vietnam viet nam");
    }

    /** Query is already accent-folded by Channel.norm. ISO codes match whole queries. */
    static boolean countryMatches(String code, String name, String query) {
        if (query.isEmpty()) return false;
        String iso = Util.isoCode(code);
        String abbr = query.replace(".", "").trim();
        if (abbr.isEmpty()) return false;
        if (iso.equalsIgnoreCase(abbr) || abbr.equals(ISO3.get(iso))) return true;
        String aliases = ALIASES.get(iso);
        if (aliases != null && aliases.contains(abbr)) return true;
        return Channel.norm(name).contains(query) || Channel.norm(countryEnglish(iso)).contains(query);
    }

    /** Sort keys stay valid until the menu language changes; channels that are no longer listed drop out. */
    private static final Map<Channel, java.text.CollationKey> SORT_KEYS = new java.util.WeakHashMap<>();

    private static java.text.CollationKey sortKey(Channel c) {
        java.text.CollationKey k = SORT_KEYS.get(c);
        if (k == null) SORT_KEYS.put(c, k = sortKey(collator, c));
        return k;
    }

    private static java.text.CollationKey sortKey(Collator with, Channel c) {
        return with.getCollationKey(fromFirstLetter(c.name));
    }

    /**
     * The name from its first letter or number on: symbols in front of it don't count for its place in a list
     * ("_Deejay" is under D). Looked for by hand: a regex's matcher for every name of a whole catalog held some
     * 9 MB outside the Java heap until the next garbage collection.
     */
    static String fromFirstLetter(String name) {
        int from = 0;
        while (from < name.length()) {
            int c = name.codePointAt(from);
            if (letterOrNumber(c)) break;
            from += Character.charCount(c);
        }
        return from == 0 ? name : name.substring(from);
    }

    /** A letter or a number of any script and kind (Unicode's L and N), such as é, 字, 7, ½ or Ⅷ. */
    private static boolean letterOrNumber(int codePoint) {
        switch (Character.getType(codePoint)) {
            case Character.UPPERCASE_LETTER:
            case Character.LOWERCASE_LETTER:
            case Character.TITLECASE_LETTER:
            case Character.MODIFIER_LETTER:
            case Character.OTHER_LETTER:
            case Character.DECIMAL_DIGIT_NUMBER:
            case Character.LETTER_NUMBER:
            case Character.OTHER_NUMBER:
                return true;
            default:
                return false;
        }
    }

    /**
     * Each channel's sort key, from the cache or made now. The keys are made outside the lock, with a copy of the
     * collator: making them for a whole catalog takes a while, and whoever sorts (the lists being refreshed in the
     * background, for one) mustn't keep the screen waiting for {@link #compare} or its own lists meanwhile.
     */
    private static java.text.CollationKey[] sortKeys(java.util.List<Channel> list) {
        Channel[] channels = list.toArray(new Channel[0]);
        java.text.CollationKey[] keys = new java.text.CollationKey[channels.length];
        Collator from, own;
        synchronized (I18n.class) {
            boolean all = true;
            for (int i = 0; i < channels.length; i++) all &= (keys[i] = SORT_KEYS.get(channels[i])) != null;
            if (all) return keys;
            from = collator;
            own = (Collator) from.clone(); // a collator isn't to be used by two threads at once
        }
        boolean[] made = new boolean[channels.length];
        for (int i = 0; i < channels.length; i++) {
            if (keys[i] == null) {
                keys[i] = sortKey(own, channels[i]);
                made[i] = true;
            }
        }
        synchronized (I18n.class) {
            // Kept for next time, unless the menu language changed meanwhile: these are the old language's.
            if (collator == from) for (int i = 0; i < channels.length; i++) if (made[i]) SORT_KEYS.put(channels[i], keys[i]);
        }
        return keys;
    }

    /** What names the order lists are sorted in: the menu language's. A list sorted under one name is in order under the same. */
    static String sortLanguage() {
        return locale.toString();
    }

    /**
     * Makes the channels' sort keys ahead of the first list that needs them all (Search & browse), on the thread
     * that asks: made on the screen's own thread at that moment, they held it up.
     */
    static void sortKeysAhead(java.util.List<Channel> list) {
        sortKeys(list);
    }

    /** Whether every one of these channels has its sort key made: sorting them takes no time to speak of. */
    static synchronized boolean sortKeysMade(java.util.List<Channel> list) {
        for (Channel c : list) if (!SORT_KEYS.containsKey(c)) return false;
        return true;
    }

    /** Sorts channels by name in the menu language, using cached keys (fast for 10,000+ stations). */
    static void sortByName(java.util.List<Channel> list) {
        java.text.CollationKey[] keys = sortKeys(list);
        // A list already in order (the TV channels, a page of a list) is left as it is.
        boolean sorted = true;
        for (int i = 1; i < keys.length && sorted; i++) sorted = keys[i - 1].compareTo(keys[i]) <= 0;
        if (sorted) return;
        java.util.List<Object[]> keyed = new java.util.ArrayList<>(keys.length);
        for (int i = 0; i < keys.length; i++) keyed.add(new Object[]{keys[i], list.get(i)});
        java.util.Collections.sort(keyed, (x, y) -> ((java.text.CollationKey) x[0]).compareTo((java.text.CollationKey) y[0]));
        for (int i = 0; i < keys.length; i++) list.set(i, (Channel) keyed.get(i)[1]);
    }

    /** The same order as {@link #sortByName}, one pair at a time (merging a new page into a sorted list). */
    static synchronized int compareNames(Channel a, Channel b) {
        return sortKey(a).compareTo(sortKey(b));
    }

    static synchronized int compare(String a, String b) {
        return collator.compare(a, b);
    }

    /** Whether a name counts for its place in a list from its very first character ({@link #fromFirstLetter}). */
    static boolean startsWithLetter(String name) {
        return !name.isEmpty() && letterOrNumber(name.codePointAt(0));
    }

    /** Whether the menu language lists the names in its own letters before the Latin ones, as Greek and Chinese do. */
    static boolean ownLettersFirst() {
        for (String letter : new String[]{"α", "अ", "ก", "あ", "가", "一"}) if (compare(letter, "a") < 0) return true;
        return false;
    }

    private static String[] row(String en) {
        String[] r = T.get(en);
        if (r == null) T.put(en, r = new String[COLUMNS.length]);
        return r;
    }

    /** Spanish, French, German, Portuguese, Italian. */
    private static void m(String en, String es, String fr, String de, String pt, String it) {
        String[] r = row(en);
        r[0] = es;
        r[1] = fr;
        r[2] = de;
        r[3] = pt;
        r[4] = it;
    }

    /** Chinese (Simplified), Japanese, Korean, Hindi, Vietnamese, Thai, Indonesian. */
    static void a(String en, String zh, String ja, String ko, String hi, String vi, String th, String id) {
        String[] r = row(en);
        r[5] = zh;
        r[6] = ja;
        r[7] = ko;
        r[8] = hi;
        r[9] = vi;
        r[10] = th;
        r[11] = id;
    }

    /** Greek. */
    static void g(String en, String el) {
        row(en)[12] = el;
    }

    static {
        // ---- Menu and guide
        m("Radio", "Radio", "Radio", "Radio", "Rádio", "Radio");
        m("Favorites", "Favoritos", "Favoris", "Favoriten", "Favoritos", "Preferiti");
        m("Recent", "Recientes", "Récents", "Verlauf", "Recentes", "Recenti");
        m("Recent is off.\nTurn it on in %s.", "Recientes está desactivado.\nActívalo en %s.", "Les récents sont désactivés.\nActivez-les dans %s.", "Der Verlauf ist aus.\nSchalte ihn unter %s ein.", "Recentes está desativado.\nAtive em %s.", "I recenti sono disattivati.\nAttivali in %s.");
        m("Nothing here yet.\nChannels you watch show up here.", "Aún no hay nada.\nAquí aparecerán los canales que veas.", "Rien pour l'instant.\nLes chaînes que vous regardez apparaîtront ici.", "Noch nichts hier.\nHier erscheinen Sender, die du ansiehst.", "Nada aqui ainda.\nOs canais que você assistir aparecem aqui.", "Ancora niente.\nQui compariranno i canali che guardi.");
        m("Nothing here yet.\nStations you listen to show up here.", "Aún no hay nada.\nAquí aparecerán las emisoras que escuches.", "Rien pour l'instant.\nLes stations que vous écoutez apparaîtront ici.", "Noch nichts hier.\nHier erscheinen Sender, die du hörst.", "Nada aqui ainda.\nAs estações que você ouvir aparecem aqui.", "Ancora niente.\nQui compariranno le stazioni che ascolti.");
        m("Recently played", "Reproducidos recientemente", "Chaînes et stations récentes", "Verlauf", "Tocados recentemente", "Riprodotti di recente");
        m("How many recently played channels or stations to remember", "Cuántos canales o emisoras reproducidos recientemente recordar", "Nombre de chaînes ou de stations récentes à garder", "Wie viele zuletzt gespielte Sender oder Radiosender gemerkt werden", "Quantos canais ou estações tocados recentemente lembrar", "Quanti canali o stazioni riprodotti di recente ricordare");
        m("Clear recently played", "Borrar reproducidos recientemente", "Effacer l'historique", "Verlauf löschen", "Limpar os recentes", "Cancella i recenti");
        m("Clears all recently played channels and stations", "Borra todos los canales y emisoras recientes", "Efface toutes les chaînes et stations récentes", "Löscht alle zuletzt gespielten Sender", "Apaga todos os canais e estações recentes", "Cancella tutti i canali e le stazioni recenti");
        m("Nothing played yet", "Aún no se ha reproducido nada", "Aucune lecture pour l'instant", "Noch nichts abgespielt", "Nada tocado ainda", "Ancora niente riprodotto");
        m("Clear recent searches", "Borrar búsquedas recientes", "Effacer les recherches récentes", "Letzte Suchen löschen", "Limpar pesquisas recentes", "Cancella le ricerche recenti");
        m("Clears all recent TV and radio searches", "Borra todas las búsquedas recientes de TV y radio", "Efface toutes les recherches récentes TV et radio", "Löscht alle letzten TV- und Radiosuchen", "Apaga todas as pesquisas recentes de TV e rádio", "Cancella tutte le ricerche recenti di TV e radio");
        m("No recent searches", "No hay búsquedas recientes", "Aucune recherche récente", "Keine letzten Suchen", "Nenhuma pesquisa recente", "Nessuna ricerca recente");
        m("Recent searches cleared", "Búsquedas recientes borradas", "Recherches récentes effacées", "Letzte Suchen gelöscht", "Pesquisas recentes limpas", "Ricerche recenti cancellate");
        m("Clear all", "Borrar todo", "Tout effacer", "Alle löschen", "Limpar tudo", "Cancella tutto");
        m("Clear all recent searches?", "¿Borrar todas las búsquedas recientes?", "Effacer toutes les recherches récentes ?", "Alle letzten Suchen löschen?", "Limpar todas as pesquisas recentes?", "Cancellare tutte le ricerche recenti?");
        m("What to list", "Qué mostrar en las listas", "Contenu des listes", "Was gelistet wird", "O que listar", "Cosa elencare");
        m("Row appearance", "Aspecto de las filas", "Apparence des lignes", "Aussehen der Zeilen", "Aparência das linhas", "Aspetto delle righe");
        m(GENERAL_SETTINGS, "General", "Général", "Allgemein", "Geral", "Generale");
        m("Watching", "Al ver", "Visionnage", "Beim Ansehen", "Ao assistir", "Visione");
        m("Streams that don't work", "Transmisiones que no funcionan", "Flux qui ne fonctionnent pas", "Nicht funktionierende Streams", "Transmissões que não funcionam", "Flussi che non funzionano");
        m("Time watched", "Tiempo visto", "Temps de visionnage", "Wiedergabezeit", "Tempo assistido", "Tempo di visione");
        m("Shows how long and how often you played a channel or station", "Muestra cuánto tiempo y cuántas veces has puesto un canal o una emisora", "Indique combien de temps et combien de fois vous avez lu une chaîne ou une station", "Zeigt Dauer und Häufigkeit der Wiedergabe eines Senders", "Mostra por quanto tempo e quantas vezes você abriu um canal ou uma estação", "Mostra per quanto tempo e quante volte hai aperto un canale o una stazione");
        m("On-screen details", "Información en pantalla", "Infos à l'écran", "Infos auf dem Bildschirm", "Informações na tela", "Informazioni sullo schermo");
        m("Clear data", "Borrar datos", "Effacer les données", "Daten löschen", "Limpar dados", "Cancella dati");
        m("Diagnostics", "Diagnóstico", "Diagnostics", "Diagnose", "Diagnóstico", "Diagnostica");
        m("Session logs to keep", "Registros de sesión guardados", "Journaux de session à garder", "Sitzungsprotokolle behalten", "Registros de sessão mantidos", "Log delle sessioni da tenere");
        m("Crash reports to keep", "Informes de fallos guardados", "Rapports de plantage à garder", "Absturzberichte behalten", "Relatórios de falhas mantidos", "Rapporti sugli arresti anomali da tenere");
        m("How many session logs to keep before older ones are deleted", "Cuántos registros de sesión conservar antes de eliminar los más antiguos", "Combien de journaux de session conserver avant de supprimer les plus anciens", "Wie viele Sitzungsprotokolle bis zum Löschen der ältesten bleiben", "Quantos registros de sessão manter antes de excluir os mais antigos", "Quanti log delle sessioni conservare prima di eliminare i più vecchi");
        m("How many crash reports to keep before older ones are deleted", "Cuántos informes de fallos conservar antes de eliminar los más antiguos", "Combien de rapports de plantage conserver avant de supprimer les plus anciens", "Wie viele Absturzberichte bis zum Löschen der ältesten bleiben", "Quantos relatórios de falhas manter antes de excluir os mais antigos", "Quanti rapporti sugli arresti anomali conservare prima di eliminare i più vecchi");
        m("Change station", "Cambiar emisora", "Changer de station", "Sender wechseln", "Mudar de estação", "Cambia stazione");
        m("All languages", "Todos los idiomas", "Toutes les langues", "Alle Sprachen", "Todos os idiomas", "Tutte le lingue");
        m("All qualities", "Todas las calidades", "Toutes les qualités", "Alle Qualitäten", "Todas as qualidades", "Tutte le qualità");
        m("1080p or better", "1080p o superior", "1080p ou mieux", "1080p oder besser", "1080p ou superior", "1080p o superiore");
        m("720p or better", "720p o superior", "720p ou mieux", "720p oder besser", "720p ou superior", "720p o superiore");
        m("Below 720p", "Menos de 720p", "Moins de 720p", "Unter 720p", "Abaixo de 720p", "Meno di 720p");
        m("All countries includes channels without a listed country", "“Todos los países” incluye canales sin país indicado", "« Tous les pays » comprend les chaînes sans pays indiqué", "„Alle Länder“ enthält auch Sender ohne Länderangabe", "“Todos os países” inclui canais sem país indicado", "“Tutti i paesi” include canali senza paese indicato");
        m("All countries includes stations without a listed country", "“Todos los países” incluye emisoras sin país indicado", "« Tous les pays » comprend les stations sans pays indiqué", "„Alle Länder“ enthält auch Radiosender ohne Länderangabe", "“Todos os países” inclui estações sem país indicado", "“Tutti i paesi” include stazioni senza paese indicato");
        m("All categories includes channels without a listed category", "“Todas las categorías” incluye canales sin categoría indicada", "« Toutes les catégories » comprend les chaînes sans catégorie indiquée", "„Alle Kategorien“ enthält auch Sender ohne Kategorieangabe", "“Todas as categorias” inclui canais sem categoria indicada", "“Tutte le categorie” include canali senza categoria indicata");
        m("All categories includes stations without a listed category", "“Todas las categorías” incluye emisoras sin categoría indicada", "« Toutes les catégories » comprend les stations sans catégorie indiquée", "„Alle Kategorien“ enthält auch Radiosender ohne Kategorieangabe", "“Todas as categorias” inclui estações sem categoria indicada", "“Tutte le categorie” include stazioni senza categoria indicata");
        m("All languages includes channels without a listed language", "“Todos los idiomas” incluye canales sin idioma indicado", "« Toutes les langues » comprend les chaînes sans langue indiquée", "„Alle Sprachen“ enthält auch Sender ohne Sprachangabe", "“Todos os idiomas” inclui canais sem idioma indicado", "“Tutte le lingue” include canali senza lingua indicata");
        m("All languages includes stations without a listed language", "“Todos los idiomas” incluye emisoras sin idioma indicado", "« Toutes les langues » comprend les stations sans langue indiquée", "„Alle Sprachen“ enthält auch Radiosender ohne Sprachangabe", "“Todos os idiomas” inclui estações sem idioma indicado", "“Tutte le lingue” include stazioni senza lingua indicata");
        m("All qualities includes channels without a listed quality", "“Todas las calidades” incluye canales sin calidad indicada", "« Toutes les qualités » comprend les chaînes sans qualité indiquée", "„Alle Qualitäten“ enthält auch Sender ohne Qualitätsangabe", "“Todas as qualidades” inclui canais sem qualidade indicada", "“Tutte le qualità” include canali senza qualità indicata");
        m("Same as the menus", "Igual que los menús", "Comme les menus", "Wie die Menüs", "Igual aos menus", "Come i menu");
        m("Remove", "Quitar", "Retirer", "Entfernen", "Remover", "Rimuovi");
        m("Remove “%s” from recent searches?", "¿Quitar «%s» de las búsquedas recientes?", "Retirer « %s » des recherches récentes ?", "„%s“ aus den letzten Suchen entfernen?", "Remover “%s” das pesquisas recentes?", "Rimuovere “%s” dalle ricerche recenti?");
        m("Recently played cleared", "Recientes borrados", "Historique effacé", "Verlauf gelöscht", "Recentes limpos", "Recenti cancellati");
        m("Globe", "Globo", "Globe", "Globus", "Globo", "Globo");
        m("Popular worldwide", "Populares en el mundo", "Populaires dans le monde", "Weltweit beliebt", "Populares no mundo", "Popolari nel mondo");
        m("Settings", "Ajustes", "Paramètres", "Einstellungen", "Configurações", "Impostazioni");
        m("Refresh channel list", "Actualizar canales", "Actualiser les chaînes", "Senderliste aktualisieren", "Atualizar a lista de canais", "Aggiorna i canali");
        m("Refresh stations", "Actualizar emisoras", "Actualiser les stations", "Sender aktualisieren", "Atualizar estações", "Aggiorna le stazioni");
        m("Other / unsorted", "Otros / sin clasificar", "Autres / non classés", "Sonstige / unsortiert", "Outros / sem classificação", "Altro / non classificati");
        m("Program or channel…", "Programa o canal…", "Programme, chaîne…", "Sendung oder Sender…", "Programa ou canal…", "Programma o canale…");
        m("Type a name…", "Escribe un nombre…", "Tapez un nom…", "Namen eingeben…", "Digite um nome…", "Scrivi un nome…");
        m("Now playing", "Reproduciendo", "En cours", "Läuft gerade", "Reproduzindo", "In riproduzione");
        m("Nothing playing", "No se reproduce nada", "Rien en lecture", "Es läuft nichts", "Nada tocando", "Niente in riproduzione");
        m("Select a channel", "Selecciona un canal", "Sélectionnez une chaîne", "Wähle einen Sender aus", "Selecione um canal", "Seleziona un canale");
        m("Select a station", "Selecciona una emisora", "Sélectionnez une station", "Wähle einen Radiosender aus", "Selecione uma estação", "Seleziona una stazione");
        m("BACK  ·  close overlay", "ATRÁS  ·  cerrar información", "RETOUR  ·  fermer les infos", "ZURÜCK  ·  Info schließen", "VOLTAR  ·  fechar informações", "INDIETRO  ·  chiudi info");
        m("Last 14 days", "Últimos 14 días", "14 derniers jours", "Letzte 14 Tage", "Últimos 14 dias", "Ultimi 14 giorni");
        m("Habits", "Hábitos", "Habitudes", "Gewohnheiten", "Hábitos", "Abitudini");
        m("Current streak", "Racha actual", "Série en cours", "Aktuelle Serie", "Sequência atual", "Serie attuale");
        m("Longest streak", "Racha más larga", "Plus longue série", "Längste Serie", "Maior sequência", "Serie più lunga");
        m("Daily average", "Promedio diario", "Moyenne par jour", "Tagesdurchschnitt", "Média diária", "Media giornaliera");
        m("on days you tune in", "en los días que sintonizas", "les jours où vous regardez ou écoutez", "an Tagen, an denen du einschaltest", "nos dias em que você sintoniza", "nei giorni in cui ti sintonizzi");
        m("%d days", "%d días", "%d jours", "%d Tage", "%d dias", "%d giorni");
        m("1 day", "1 día", "1 jour", "1 Tag", "1 dia", "1 giorno");
        m("TV and radio", "TV y radio", "TV et radio", "TV und Radio", "TV e rádio", "TV e radio");
        m("TV", "TV", "TV", "TV", "TV", "TV");
        m("Countries explored", "Países explorados", "Pays explorés", "Entdeckte Länder", "Países explorados", "Paesi esplorati");
        m("OK to see them on the globe", "OK para verlos en el globo", "OK pour les voir sur le globe", "OK, um sie auf dem Globus zu sehen", "OK para vê-los no globo", "OK per vederli sul globo");
        m("Your %d in WorldTV", "Tu %d en WorldTV", "Votre %d sur WorldTV", "Dein %d mit WorldTV", "Seu %d no WorldTV", "Il tuo %d su WorldTV");
        m("Time tuned in", "Tiempo sintonizado", "Temps passé", "Seh- und Hörzeit", "Tempo sintonizado", "Tempo di visione e ascolto");
        m("Days you tuned in", "Días que sintonizaste", "Jours actifs", "Tage mit WorldTV", "Dias em que você sintonizou", "Giorni di visione e ascolto");
        m("Month by month", "Mes a mes", "Mois par mois", "Monat für Monat", "Mês a mês", "Mese per mese");
        m("Busiest month", "Mes más activo", "Mois le plus actif", "Aktivster Monat", "Mês mais ativo", "Mese più attivo");
        m("Busiest day", "Día más activo", "Jour le plus actif", "Aktivster Tag", "Dia mais ativo", "Giorno più attivo");
        m("Data used", "Datos usados", "Données utilisées", "Datenverbrauch", "Dados usados", "Dati usati");
        m("Today", "Hoy", "Aujourd'hui", "Heute", "Hoje", "Oggi");
        m("Yesterday", "Ayer", "Hier", "Gestern", "Ontem", "Ieri");
        m("This month", "Este mes", "Ce mois-ci", "Diesen Monat", "Este mês", "Questo mese");
        m("Total", "Total", "Total", "Gesamt", "Total", "Totale");
        m("Countries you've tuned in to", "Países que has sintonizado", "Pays que vous avez explorés", "Länder, die du entdeckt hast", "Países que você sintonizou", "Paesi che hai esplorato");
        m("Hide streams that failed", "Ocultar transmisiones que fallaron", "Masquer les flux en échec", "Ausgefallene Streams ausblenden", "Ocultar transmissões que falharam", "Nascondi i flussi con errori");
        m("Hides channels and stations that didn't play the last time", "Oculta canales y emisoras que no funcionaron la última vez", "Masque les chaînes et stations qui n'ont pas fonctionné la dernière fois", "Blendet beim letzten Mal ausgefallene Sender aus", "Oculta canais e estações que não funcionaram da última vez", "Nasconde canali e stazioni che l'ultima volta non hanno funzionato");
        m("Skip failed streams for", "Saltar transmisiones fallidas durante", "Ignorer les flux en échec pendant", "Ausgefallene Streams überspringen für", "Pular transmissões com falha por", "Salta i flussi con errori per");
        m("How long to skip a channel or station that didn't play before trying it again", "Cuánto tiempo se salta un canal o emisora que no funcionó antes de volver a probarlo", "Durée pendant laquelle une chaîne ou station qui n'a pas fonctionné est ignorée avant d'être réessayée", "Wartezeit vor einem neuen Versuch mit einem ausgefallenen Sender", "Quanto tempo um canal ou estação que não funcionou é pulado antes de ser testado de novo", "Per quanto tempo un canale o una stazione che non ha funzionato viene saltato prima di riprovarlo");
        m("Forever", "Para siempre", "Pour toujours", "Für immer", "Para sempre", "Per sempre");
        m("That channel isn't working. Trying another…", "Ese canal no funciona. Probando otro…", "Cette chaîne ne fonctionne pas. Essai d'une autre…", "Dieser Sender funktioniert nicht. Ein anderer wird versucht…", "Esse canal não está funcionando. Tentando outro…", "Questo canale non funziona. Ne provo un altro…");
        m("That station isn't working. Trying another…", "Esa emisora no funciona. Probando otra…", "Cette station ne fonctionne pas. Essai d'une autre…", "Dieser Sender funktioniert nicht. Ein anderer wird versucht…", "Essa estação não está funcionando. Tentando outra…", "Questa stazione non funziona. Ne provo un'altra…");
        m("All countries", "Todos los países", "Tous les pays", "Alle Länder", "Todos os países", "Tutti i paesi");
        m("Any", "Cualquiera", "Toutes", "Alle", "Qualquer", "Qualsiasi");
        m("◀ ▶ or Hold ▲ ▼  jump by letter", "◀ ▶ o mantén ▲ ▼  saltar por letra", "◀ ▶ ou ▲ ▼ maintenu  sauter par lettre", "◀ ▶ oder ▲ ▼ halten  Buchstaben anspringen", "◀ ▶ ou segure ▲ ▼  pular por letra", "◀ ▶ o tieni premuto ▲ ▼  salta per lettera");
        m("Broadcast language", "Idioma de emisión", "Langue de diffusion", "Sendesprache", "Idioma de transmissão", "Lingua di trasmissione");
        m("Skip channels that fail", "Saltar canales que fallan", "Ignorer les chaînes en échec", "Ausgefallene Sender überspringen", "Pular canais que falham", "Salta i canali che non funzionano");
        m("Tries the next channel when a stream fails while you change channels with ▲ or ▼", "Prueba el siguiente canal si falla la transmisión al cambiar de canal con ▲ o ▼", "Passe à la chaîne suivante si un flux échoue quand vous changez de chaîne avec ▲ ou ▼", "Versucht beim Senderwechsel mit ▲ oder ▼ nach einem Ausfall den nächsten Sender", "Tenta o próximo canal se a transmissão falhar ao mudar de canal com ▲ ou ▼", "Prova il canale successivo se un flusso non funziona cambiando canale con ▲ o ▼");
        m("That channel isn't working. Skipping to next…", "Ese canal no funciona. Saltando al siguiente…", "Cette chaîne ne fonctionne pas. Passage à la suivante…", "Dieser Sender funktioniert nicht. Springe zum nächsten…", "Esse canal não está funcionando. Pulando para o próximo…", "Questo canale non funziona. Passo al successivo…");
        m("That station isn't working. Skipping to next…", "Esa emisora no funciona. Saltando a la siguiente…", "Cette station ne fonctionne pas. Passage à la suivante…", "Dieser Sender funktioniert nicht. Springe zum nächsten…", "Essa estação não está funcionando. Pulando para a próxima…", "Questa stazione non funziona. Passo alla successiva…");
        m("Sleep timer", "Temporizador de apagado", "Minuterie de veille", "Sleep-Timer", "Temporizador", "Timer di spegnimento");
        m("Stops playback after a set time", "Detiene la reproducción pasado un tiempo", "Arrête la lecture après un délai défini", "Stoppt die Wiedergabe nach einer festgelegten Zeit", "Para a reprodução após um tempo definido", "Interrompe la riproduzione dopo un tempo impostato");
        m("%d min left", "Quedan %d min", "%d min restantes", "Noch %d Min.", "Faltam %d min", "%d min rimasti");
        m("%d h %d min left", "Quedan %d h %d min", "%d h %d min restantes", "Noch %d Std. %d Min.", "Faltam %d h %d min", "%d h %d min rimasti");
        m("%d h left", "Quedan %d h", "%d h restantes", "Noch %d Std.", "Faltam %d h", "%d h rimaste");
        m("Sleep timer off", "Temporizador desactivado", "Minuterie désactivée", "Sleep-Timer aus", "Temporizador desativado", "Timer disattivato");
        m("Sleep timer: %d min", "Temporizador: %d min", "Minuterie : %d min", "Sleep-Timer: %d Min.", "Temporizador: %d min", "Timer: %d min");
        m("Sleep timer: stopping in 1 minute", "Temporizador: se detendrá en 1 minuto", "Minuterie : arrêt dans 1 minute", "Sleep-Timer: Stopp in 1 Minute", "Temporizador: parando em 1 minuto", "Timer: arresto tra 1 minuto");
        m("Sleep timer ended  ·  Press OK or Play to resume", "Temporizador terminado  ·  Pulsa OK o Play para continuar", "Minuterie terminée  ·  Appuyez sur OK ou Play pour reprendre", "Sleep-Timer abgelaufen  ·  OK oder Play drücken zum Fortsetzen", "Temporizador encerrado  ·  Pressione OK ou Play para continuar", "Timer terminato  ·  Premi OK o Play per riprendere");
        m("Previous channel", "Canal anterior", "Chaîne précédente", "Vorheriger Sender", "Canal anterior", "Canale precedente");
        m("Previous station", "Emisora anterior", "Station précédente", "Vorheriger Sender", "Estação anterior", "Stazione precedente");
        m("No previous station yet", "Aún no hay emisora anterior", "Aucune station précédente", "Noch kein vorheriger Sender", "Nenhuma estação anterior ainda", "Nessuna stazione precedente");
        m("No previous channel yet", "Aún no hay canal anterior", "Aucune chaîne précédente", "Noch kein vorheriger Sender", "Nenhum canal anterior ainda", "Nessun canale precedente");
        m("Groups", "Grupos", "Groupes", "Gruppen", "Grupos", "Gruppi");
        m("New group", "Nuevo grupo", "Nouveau groupe", "Neue Gruppe", "Novo grupo", "Nuovo gruppo");
        m("Group name", "Nombre del grupo", "Nom du groupe", "Name der Gruppe", "Nome do grupo", "Nome del gruppo");
        // ---- a group's order (GitHub issue 3)
        m("Sort: %s", "Orden: %s", "Tri : %s", "Sortierung: %s", "Ordem: %s", "Ordine: %s");
        m("Custom", "Personalizado", "Personnalisé", "Benutzerdefiniert", "Personalizado", "Personalizzato");
        m("A to Z", "De la A a la Z", "De A à Z", "A bis Z", "De A a Z", "Dalla A alla Z");
        m("Watched most often", "Vistos más veces", "Les plus souvent regardées", "Am häufigsten gesehen", "Vistos mais vezes", "Visti più spesso");
        m("Played most often", "Escuchadas más veces", "Les plus souvent écoutées", "Am häufigsten gehört", "Ouvidas mais vezes", "Ascoltate più spesso");
        m("Watched longest", "Vistos más tiempo", "Les plus longtemps regardées", "Am längsten gesehen", "Vistos por mais tempo", "Visti più a lungo");
        m("Played longest", "Escuchadas más tiempo", "Les plus longtemps écoutées", "Am längsten gehört", "Ouvidas por mais tempo", "Ascoltate più a lungo");
        m("Watched %s", "Visto %s", "Regardée %s", "%s gesehen", "Visto %s", "Visto %s");
        m("Listened %s", "Escuchada %s", "Écoutée %s", "%s gehört", "Ouvida %s", "Ascoltata %s");
        m("once", "una vez", "une fois", "einmal", "uma vez", "una volta");
        m("%d times", "%d veces", "%d fois", "%d-mal", "%d vezes", "%d volte");
        m("Move up or down", "Mover arriba o abajo", "Déplacer vers le haut ou le bas", "Nach oben oder unten verschieben", "Mover para cima ou para baixo", "Sposta su o giù");
        m("▲ ▼  ·  move channel", "▲ ▼  ·  mover canal", "▲ ▼  ·  déplacer la chaîne", "▲ ▼  ·  Sender verschieben", "▲ ▼  ·  mover canal", "▲ ▼  ·  sposta canale");
        m("▲ ▼  ·  move station", "▲ ▼  ·  mover emisora", "▲ ▼  ·  déplacer la station", "▲ ▼  ·  Sender verschieben", "▲ ▼  ·  mover estação", "▲ ▼  ·  sposta stazione");
        m("OK  ·  place here", "OK  ·  colocar aquí", "OK  ·  placer ici", "OK  ·  hier ablegen", "OK  ·  colocar aqui", "OK  ·  metti qui");
        m("BACK  ·  cancel move", "ATRÁS  ·  cancelar movimiento", "RETOUR  ·  annuler le déplacement", "ZURÜCK  ·  Verschieben abbrechen", "VOLTAR  ·  cancelar movimento", "INDIETRO  ·  annulla spostamento");
        m("Open in multi-view", "Abrir en multivista", "Ouvrir en multi-vue", "In Multi-View öffnen", "Abrir em multitela", "Apri in multi-view");
        m("Edit", "Editar", "Modifier", "Bearbeiten", "Editar", "Modifica");
        m("Rename", "Cambiar nombre", "Renommer", "Umbenennen", "Renomear", "Rinomina");
        m("Delete", "Eliminar", "Supprimer", "Löschen", "Excluir", "Elimina");
        m("Delete the group “%s”?", "¿Eliminar el grupo «%s»?", "Supprimer le groupe « %s » ?", "Gruppe „%s“ löschen?", "Excluir o grupo “%s”?", "Eliminare il gruppo “%s”?");
        m("A group with this name already exists", "Ya existe un grupo con este nombre", "Un groupe porte déjà ce nom", "Eine Gruppe mit diesem Namen gibt es schon", "Já existe um grupo com esse nome", "Esiste già un gruppo con questo nome");
        m("Added to %s", "Añadido a %s", "Ajouté à %s", "Zu %s hinzugefügt", "Adicionado a %s", "Aggiunto a %s");
        m("Remove from %s", "Quitar de %s", "Retirer de %s", "Aus %s entfernen", "Remover de %s", "Togli da %s");
        m("Removed from %s", "Quitado de %s", "Retiré de %s", "Aus %s entfernt", "Removido de %s", "Tolto da %s");
        m("Not in a group", "En ningún grupo", "Dans aucun groupe", "In keiner Gruppe", "Em nenhum grupo", "In nessun gruppo");
        m("No groups yet.\nA group is a list of your own, such as Favorites or News.\nHold OK on a channel to add it to one.", "Aún no hay grupos.\nUn grupo es una lista tuya, como Favoritos o Noticias.\nMantén OK en un canal para añadirlo a uno.", "Pas encore de groupes.\nUn groupe est une liste à vous, comme Favoris ou Infos.\nMaintenez OK sur une chaîne pour l'ajouter à un groupe.", "Noch keine Gruppen.\nEine Gruppe ist deine eigene Liste, zum Beispiel Favoriten oder Nachrichten.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Nenhum grupo ainda.\nUm grupo é uma lista sua, como Favoritos ou Notícias.\nSegure OK em um canal para adicioná-lo a um.", "Ancora nessun gruppo.\nUn gruppo è una tua lista, come Preferiti o Notizie.\nTieni premuto OK su un canale per aggiungerlo.");
        m("No groups yet.\nA group is a list of your own, such as Favorites or News.\nHold OK on a station to add it to one.", "Aún no hay grupos.\nUn grupo es una lista tuya, como Favoritos o Noticias.\nMantén OK en una emisora para añadirla a uno.", "Pas encore de groupes.\nUn groupe est une liste à vous, comme Favoris ou Infos.\nMaintenez OK sur une station pour l'ajouter à un groupe.", "Noch keine Gruppen.\nEine Gruppe ist deine eigene Liste, zum Beispiel Favoriten oder Nachrichten.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Nenhum grupo ainda.\nUm grupo é uma lista sua, como Favoritos ou Notícias.\nSegure OK em uma estação para adicioná-la a um.", "Ancora nessun gruppo.\nUn gruppo è una tua lista, come Preferiti o Notizie.\nTieni premuto OK su una stazione per aggiungerla.");
        m("This group is empty.\nHold OK on a channel to add it to a group.", "Este grupo está vacío.\nMantén OK en un canal para añadirlo a un grupo.", "Ce groupe est vide.\nMaintenez OK sur une chaîne pour l'ajouter à un groupe.", "Diese Gruppe ist leer.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Este grupo está vazio.\nSegure OK em um canal para adicioná-lo a um grupo.", "Questo gruppo è vuoto.\nTieni premuto OK su un canale per aggiungerlo a un gruppo.");
        m("This group is empty.\nHold OK on a station to add it to a group.", "Este grupo está vacío.\nMantén OK en una emisora para añadirla a un grupo.", "Ce groupe est vide.\nMaintenez OK sur une station pour l'ajouter à un groupe.", "Diese Gruppe ist leer.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Este grupo está vazio.\nSegure OK em uma estação para adicioná-la a um grupo.", "Questo gruppo è vuoto.\nTieni premuto OK su una stazione per aggiungerla a un gruppo.");
        m("In this group", "En este grupo", "Dans ce groupe", "In dieser Gruppe", "Neste grupo", "In questo gruppo");
        m("Hold OK  ·  add or remove from group", "Mantén OK  ·  añadir o quitar del grupo", "OK maintenu  ·  ajouter ou retirer du groupe", "OK halten  ·  zu Gruppe hinzufügen oder entfernen", "Segure OK  ·  adicionar ou remover do grupo", "Tieni premuto OK  ·  aggiungi o rimuovi dal gruppo");
        m("Delete all groups", "Eliminar todos los grupos", "Supprimer tous les groupes", "Alle Gruppen löschen", "Excluir todos os grupos", "Elimina tutti i gruppi");
        m("No groups", "No hay grupos", "Aucun groupe", "Keine Gruppen", "Nenhum grupo", "Nessun gruppo");
        m("All groups deleted", "Grupos eliminados", "Groupes supprimés", "Alle Gruppen gelöscht", "Grupos excluídos", "Gruppi eliminati");
        m("Time, busiest month, top channels and more", "Tiempo, mes más activo, canales más vistos y más", "Temps, mois le plus actif, chaînes les plus vues et plus", "Zeit, aktivster Monat, meistgesehene Sender und mehr", "Tempo, mês mais ativo, canais mais vistos e mais", "Tempo, mese più attivo, canali più visti e altro");
        m("didn't work last time", "no funcionó la última vez", "n'a pas marché la dernière fois", "ging beim letzten Mal nicht", "não funcionou da última vez", "l'ultima volta non ha funzionato");
        m("Switch stream", "Cambiar de transmisión", "Changer de flux", "Stream wechseln", "Trocar transmissão", "Cambia flusso");
        m("%d streams. They can show different programs.", "%d transmisiones. Pueden mostrar programas distintos.", "%d flux. Ils peuvent diffuser des programmes différents.", "%d Streams. Sie können verschiedene Programme zeigen.", "%d transmissões. Elas podem exibir programas diferentes.", "%d flussi. Possono trasmettere programmi diversi.");
        m("Audio track", "Pista de audio", "Piste audio", "Tonspur", "Faixa de áudio", "Traccia audio");
        m("Track %d", "Pista %d", "Piste %d", "Spur %d", "Faixa %d", "Traccia %d");
        m("Watch up to 4 channels at once", "Ver hasta 4 canales a la vez", "Regarder jusqu'à 4 chaînes à la fois", "Bis zu 4 Sender gleichzeitig ansehen", "Assistir a até 4 canais ao mesmo tempo", "Guarda fino a 4 canali contemporaneamente");
        m("◀ ▲ ▼ ▶  select stream", "◀ ▲ ▼ ▶  seleccionar pantalla", "◀ ▲ ▼ ▶  sélectionner un flux", "◀ ▲ ▼ ▶  Stream auswählen", "◀ ▲ ▼ ▶  selecionar tela", "◀ ▲ ▼ ▶  seleziona schermo");
        m("◀ ▲ ▼ ▶  change country", "◀ ▲ ▼ ▶  cambiar de país", "◀ ▲ ▼ ▶  changer de pays", "◀ ▲ ▼ ▶  Land wechseln", "◀ ▲ ▼ ▶  mudar de país", "◀ ▲ ▼ ▶  cambia paese");
        m("Layout", "Diseño", "Disposition", "Layout", "Layout", "Disposizione");
        m("Grid", "Cuadrícula", "Grille", "Raster", "Grade", "Griglia");
        m("Focus", "Enfoque", "Focus", "Fokus", "Foco", "Primo piano");
        m("Side by side", "Lado a lado", "Côte à côte", "Nebeneinander", "Lado a lado", "Affiancati");
        m("Vertical", "Vertical", "Verticale", "Übereinander", "Vertical", "Verticale");
        m("Put in main view", "Ampliar este canal", "Afficher en grand", "Als Hauptbild zeigen", "Exibir em destaque", "Mostra in primo piano");
        m("Add stream", "Añadir canal", "Ajouter un flux", "Stream hinzufügen", "Adicionar canal", "Aggiungi canale");
        m("%d of %d streams", "%d de %d canales", "%d sur %d flux", "%d von %d Streams", "%d de %d canais", "%d di %d canali");
        m("Remove this stream", "Quitar este canal", "Retirer ce flux", "Diesen Stream entfernen", "Remover este canal", "Rimuovi questo canale");
        m("%d streams", "%d transmisiones", "%d flux", "%d Streams", "%d transmissões", "%d flussi");
        m("No more channels available", "No hay más canales disponibles", "Plus aucune chaîne disponible", "Keine weiteren Sender verfügbar", "Não há mais canais disponíveis", "Nessun altro canale disponibile");
        m("Change channel", "Cambiar canal", "Changer de chaîne", "Sender wechseln", "Trocar canal", "Cambia canale");
        m("OK  change stream", "OK  cambiar canal", "OK  changer de flux", "OK  Stream wechseln", "OK  trocar canal", "OK  cambia canale");
        m("OK or BACK  ·  close overlay", "OK o ATRÁS  ·  cerrar información", "OK ou RETOUR  ·  fermer les infos", "OK oder ZURÜCK  ·  Info schließen", "OK ou VOLTAR  ·  fechar informações", "OK o INDIETRO  ·  chiudi info");
        m("Hold OK  open options", "Mantén OK  abrir opciones", "OK maintenu  ouvrir les options", "OK halten  Optionen öffnen", "Segure OK  abrir opções", "Tieni premuto OK  apri opzioni");
        m("go to %s", "ir a %s", "aller à %s", "zu %s", "ir para %s", "vai a %s");
        m("▲ at the top  ·  go to tabs", "▲ arriba del todo  ·  ir a las pestañas", "▲ tout en haut  ·  aller aux onglets", "▲ ganz oben  ·  zu den Reitern", "▲ no topo  ·  ir para as abas", "▲ in cima  ·  vai alle schede");
        m("Random", "Al azar", "Au hasard", "Zufall", "Aleatório", "A caso");
        m("BACK  keep streams and go back", "ATRÁS  conservar canales y volver", "RETOUR  garder les flux et revenir", "ZURÜCK  Streams behalten und zurückgehen", "VOLTAR  manter canais e voltar", "INDIETRO  mantieni canali e torna indietro");
        m("Companion website", "Sitio web complementario", "Site web compagnon", "Begleit-Website", "Site complementar", "Sito web associato");
        m("Enable the companion website", "Activar el sitio web complementario", "Activer le site web compagnon", "Begleit-Website aktivieren", "Ativar o site complementar", "Attiva il sito web associato");
        m("**People on your network** may be able to **change your settings** and **see your viewing history** while it's on unless you require a code. Keeping it off is **strongly recommended** on **shared or public Wi-Fi**.", "**Otras personas de tu red** podrían **cambiar tus ajustes** y **ver tu historial de visualización** mientras esté activado a menos que exijas un código. Se **recomienda encarecidamente** dejarlo desactivado en **redes Wi-Fi compartidas o públicas**.", "**Des personnes de votre réseau** peuvent **modifier vos paramètres** et **voir votre historique de visionnage** tant qu'il est activé sauf si vous exigez un code. Il est **fortement recommandé** de le laisser désactivé sur un **Wi-Fi partagé ou public**.", "**Personen in deinem Netzwerk** können bei eingeschalteter Website ohne Codeabfrage **deine Einstellungen ändern** und **deinen Wiedergabeverlauf sehen**. In **gemeinsam genutztem oder öffentlichem WLAN** wird das Ausschalten **dringend empfohlen**.", "**Pessoas na sua rede** podem **mudar suas configurações** e **ver seu histórico de exibição** enquanto ele estiver ativado a menos que você exija um código. É **altamente recomendável** deixar desativado em **redes Wi-Fi compartilhadas ou públicas**.", "**Chi è sulla tua rete** potrebbe **cambiare le tue impostazioni** e **vedere la tua cronologia di visione** mentre è attivo a meno che tu non richieda un codice. È **vivamente consigliato** lasciarlo disattivato su **reti Wi-Fi condivise o pubbliche**.");
        m("Turned off in Settings", "Desactivado en Ajustes", "Désactivé dans les paramètres", "In den Einstellungen ausgeschaltet", "Desativado nas configurações", "Disattivato nelle impostazioni");
        m("Require a code to access the website", "Exigir un código para acceder al sitio web", "Exiger un code pour accéder au site web", "Code für den Zugriff auf die Website verlangen", "Exigir um código para acessar o site", "Richiedi un codice per accedere al sito web");
        m("Adds a little extra security by asking new browsers for the code shown on this TV. The website **isn't encrypted** and someone on your network **could still get the code**.", "Añade un poco más de seguridad al pedir a los navegadores nuevos el código que aparece en este televisor. El sitio **no está cifrado** y alguien en tu red **aún podría obtener el código**.", "Ajoute un peu de sécurité en demandant aux nouveaux navigateurs le code affiché sur ce téléviseur. Le site **n'est pas chiffré** et quelqu'un sur votre réseau **pourrait quand même obtenir le code**.", "Bietet etwas mehr Sicherheit durch die Abfrage des Codes von diesem Fernseher in neuen Browsern. Die Website ist **nicht verschlüsselt** und jemand in deinem Netzwerk **könnte den Code trotzdem herausfinden**.", "Adiciona um pouco mais de segurança ao pedir a navegadores novos o código mostrado nesta TV. O site **não é criptografado** e alguém na sua rede **ainda pode obter o código**.", "Aggiunge un po' di sicurezza chiedendo ai nuovi browser il codice mostrato su questa TV. Il sito **non è crittografato** e qualcuno sulla tua rete **potrebbe comunque ottenere il codice**.");
        m("The code changes every time WorldTV starts", "El código cambia cada vez que se inicia WorldTV", "Le code change à chaque démarrage de WorldTV", "Der Code ändert sich bei jedem Start von WorldTV", "O código muda sempre que o WorldTV é iniciado", "Il codice cambia a ogni avvio di WorldTV");
        m("Open on a phone or computer", "Abrir en un teléfono u ordenador", "Ouvrir sur un téléphone ou un ordinateur", "Auf Handy oder Computer öffnen", "Abrir no celular ou computador", "Apri su telefono o computer");
        m("Code", "Código", "Code", "Code", "Código", "Codice");
        m("Set up and back up WorldTV with a phone or computer", "Configura WorldTV y haz copias de seguridad con un teléfono u ordenador", "Configurez et sauvegardez WorldTV depuis un téléphone ou un ordinateur", "WorldTV per Handy oder Computer einrichten und sichern", "Configure o WorldTV e faça backup com um celular ou computador", "Configura WorldTV ed esegui il backup da telefono o computer");
        m("Manage your settings and channels or view your stats and diagnostics", "Gestiona tus ajustes y canales o consulta tus estadísticas y diagnósticos", "Gérez vos paramètres et chaînes ou consultez vos statistiques et diagnostics", "Einstellungen und Sender verwalten oder Statistiken und Diagnose ansehen", "Gerencie suas configurações e canais ou veja suas estatísticas e diagnósticos", "Gestisci impostazioni e canali oppure consulta statistiche e diagnostica");
        m("From a phone or computer on your home network", "Desde un teléfono u ordenador de tu red doméstica", "Depuis un téléphone ou un ordinateur de votre réseau domestique", "Von einem Handy oder Computer im Heimnetz", "De um celular ou computador da sua rede doméstica", "Da un telefono o computer della rete di casa");
        m("Save or restore a backup", "Guardar o restaurar una copia", "Enregistrer ou restaurer une sauvegarde", "Backup speichern oder wiederherstellen", "Salvar ou restaurar um backup", "Salva o ripristina un backup");
        m("Saves or restores your WorldTV setup with a phone or computer", "Guarda o restaura tu configuración de WorldTV con un teléfono u ordenador", "Enregistre ou restaure votre configuration de WorldTV avec un téléphone ou un ordinateur", "Sichert deine WorldTV-Einrichtung mit Handy oder Computer oder stellt sie wieder her", "Salva ou restaura sua configuração do WorldTV com um celular ou computador", "Salva o ripristina la tua configurazione di WorldTV con un telefono o un computer");
        m("View diagnostics", "Ver el diagnóstico", "Voir les diagnostics", "Diagnose ansehen", "Ver o diagnóstico", "Visualizza la diagnostica");
        m("Session logs", "Registros de sesión", "Journaux de session", "Sitzungsprotokolle", "Registros de sessão", "Log delle sessioni");
        m("Crash reports", "Informes de fallos", "Rapports de plantage", "Absturzberichte", "Relatórios de falhas", "Rapporti sugli arresti anomali");
        m("Delete session logs", "Eliminar registros de sesión", "Supprimer les journaux de session", "Sitzungsprotokolle löschen", "Excluir registros de sessão", "Elimina i log delle sessioni");
        m("Delete crash reports", "Eliminar informes de fallos", "Supprimer les rapports de plantage", "Absturzberichte löschen", "Excluir relatórios de falhas", "Elimina i rapporti sugli arresti anomali");
        m("Session logs deleted", "Registros de sesión eliminados", "Journaux de session supprimés", "Sitzungsprotokolle gelöscht", "Registros de sessão excluídos", "Log delle sessioni eliminati");
        m("Crash reports deleted", "Informes de fallos eliminados", "Rapports de plantage supprimés", "Absturzberichte gelöscht", "Relatórios de falhas excluídos", "Rapporti sugli arresti anomali eliminati");
        m("See and download the session logs and crash reports with a phone or computer", "Consulta y descarga los registros de sesión y los informes de fallos con un teléfono u ordenador", "Consultez et téléchargez les journaux de session et les rapports de plantage depuis un téléphone ou un ordinateur", "Sitzungsprotokolle und Absturzberichte per Handy oder Computer ansehen und herunterladen", "Veja e baixe os registros de sessão e os relatórios de falhas com um celular ou computador", "Consulta e scarica i log delle sessioni e i rapporti sugli arresti anomali da telefono o computer");
        m("Enable the companion website on this TV:", "Activa el sitio web complementario en este televisor:", "Activez le site web compagnon sur cette TV :", "Schalte die Begleit-Website auf diesem Fernseher ein:", "Ative o site complementar nesta TV:", "Attiva il sito web associato su questa TV:");
        m("It only works when WorldTV is open on this TV", "Solo funciona cuando WorldTV está abierto en este televisor", "Fonctionne uniquement lorsque WorldTV est ouvert sur cette TV", "Funktioniert nur bei geöffnetem WorldTV auf diesem Fernseher", "Só funciona quando o WorldTV está aberto nesta TV", "Funziona solo quando WorldTV è aperto su questa TV");
        m("With a phone", "Con un teléfono", "Avec un téléphone", "Mit einem Handy", "Com um celular", "Con un telefono");
        m("With a computer", "Con un ordenador", "Avec un ordinateur", "Mit einem Computer", "Com um computador", "Con un computer");
        m("Scan the QR code to open %s", "Escanea el código QR para abrir %s", "Scannez le code QR pour ouvrir %s", "Scanne den QR-Code zum Öffnen von %s", "Escaneie o código QR para abrir %s", "Scansiona il codice QR per aprire %s");
        m("Open %s in a web browser", "Abre %s en un navegador web", "Ouvrez %s dans un navigateur web", "Öffne %s in einem Webbrowser", "Abra %s em um navegador", "Apri %s in un browser web");
        m("Enter the code %s", "Introduce el código %s", "Saisissez le code %s", "Gib den Code %s ein", "Digite o código %s", "Inserisci il codice %s");
        m("Select “%s” in the menu", "Selecciona «%s» en el menú", "Sélectionnez « %s » dans le menu", "Wähle „%s“ im Menü aus", "Selecione “%s” no menu", "Seleziona “%s” nel menu");
        m("Not connected to a network", "Sin conexión a la red", "Non connecté à un réseau", "Nicht mit einem Netzwerk verbunden", "Não conectado a uma rede", "Non connesso a una rete");
        m("Sync with another TV", "Sincronizar con otro televisor", "Synchroniser avec une autre TV", "Mit anderem Fernseher synchronisieren", "Sincronizar com outra TV", "Sincronizza con un'altra TV");
        m("Copy your setup to or from another TV on your home network. Turn on the other TV and open WorldTV. Select Allow on that TV when asked.", "Copia tu configuración a otro televisor de tu red doméstica o desde él. Enciende el otro televisor y abre WorldTV. Selecciona Permitir en ese televisor cuando lo pida.", "Copiez votre configuration vers ou depuis une autre TV de votre réseau domestique. Allumez l'autre TV et ouvrez WorldTV. Sélectionnez Autoriser sur cette TV quand elle le demande.", "Deine Konfiguration auf einen anderen Fernseher im Heimnetz kopieren oder von dort holen. Schalte den anderen Fernseher ein und öffne dort WorldTV. Wähle bei der Nachfrage auf dem anderen Fernseher Zulassen aus.", "Copie sua configuração para outra TV da rede doméstica ou dela. Ligue a outra TV e abra o WorldTV. Selecione Permitir nessa TV quando ela pedir.", "Copia la configurazione verso o da un'altra TV della rete di casa. Accendi l'altra TV e apri WorldTV. Seleziona Consenti su quella TV quando lo chiede.");
        m("Looking for other TVs…", "Buscando otros televisores…", "Recherche d'autres TV…", "Suche nach anderen Fernsehern…", "Procurando outras TVs…", "Ricerca di altre TV…");
        m("No other TVs found", "No se encontraron otros televisores", "Aucune autre TV trouvée", "Keine anderen Fernseher gefunden", "Nenhuma outra TV encontrada", "Nessun'altra TV trovata");
        m("Open WorldTV on the other TV on your home network.", "Abre WorldTV en el otro televisor de tu red doméstica.", "Ouvrez WorldTV sur l'autre TV de votre réseau domestique.", "Öffne WorldTV auf dem anderen Fernseher im Heimnetz.", "Abra o WorldTV na outra TV da sua rede doméstica.", "Apri WorldTV sull'altra TV della rete di casa.");
        m("VPN detected. Turn off your VPN before attempting to sync.", "Se detectó una VPN. Desactiva tu VPN antes de intentar sincronizar.", "VPN détecté. Désactivez votre VPN avant d'essayer de synchroniser.", "VPN erkannt. Schalte dein VPN vor dem Synchronisieren aus.", "VPN detectada. Desative sua VPN antes de tentar sincronizar.", "VPN rilevata. Disattiva la tua VPN prima di provare a sincronizzare.");
        m("Scan again", "Buscar de nuevo", "Rechercher à nouveau", "Erneut suchen", "Procurar de novo", "Cerca di nuovo");
        m("Copy from %s to this TV", "Copiar de %s a este televisor", "Copier de %s vers cette TV", "Von %s auf diesen Fernseher kopieren", "Copiar de %s para esta TV", "Copia da %s a questa TV");
        m("Send this TV's setup to %s", "Enviar la configuración de este televisor a %s", "Envoyer la configuration de cette TV à %s", "Konfiguration dieses Fernsehers an %s senden", "Enviar a configuração desta TV para %s", "Invia la configurazione di questa TV a %s");
        m("The TV that receives it gets the other one's settings, groups and own channels in place of its own.", "El televisor que la recibe cambia sus ajustes, grupos y canales propios por los del otro.", "La TV qui reçoit remplace ses paramètres, groupes et chaînes ajoutées par ceux de l'autre.", "Beim Empfänger werden Einstellungen, Gruppen und eigene Sender durch die des anderen ersetzt.", "A TV que recebe troca suas configurações, grupos e canais próprios pelos da outra.", "La TV che riceve sostituisce impostazioni, gruppi e canali propri con quelli dell'altra.");
        m("Waiting for %s…", "Esperando a %s…", "En attente de %s…", "Warten auf %s…", "Aguardando %s…", "In attesa di %s…");
        m("Select Allow on that TV.", "Selecciona Permitir en ese televisor.", "Sélectionnez Autoriser sur cette TV-là.", "Wähle dort Zulassen aus.", "Selecione Permitir naquela TV.", "Seleziona Consenti su quella TV.");
        m("Replace this TV's setup with the one from %s?", "¿Cambiar la configuración de este televisor por la de %s?", "Remplacer la configuration de cette TV par celle de %s ?", "Konfiguration dieses Fernsehers durch die von %s ersetzen?", "Trocar a configuração desta TV pela de %s?", "Sostituire la configurazione di questa TV con quella di %s?");
        m("Copy this TV's setup to %s?", "¿Copiar la configuración de este televisor a %s?", "Copier la configuration de cette TV vers %s ?", "Konfiguration dieses Fernsehers auf %s kopieren?", "Copiar a configuração desta TV para %s?", "Copiare la configurazione di questa TV su %s?");
        m("This TV's settings, groups and own channels are replaced.", "Se reemplazan los ajustes, grupos y canales propios de este televisor.", "Les paramètres, groupes et chaînes ajoutées de cette TV sont remplacés.", "Einstellungen, Gruppen und eigene Sender dieses Fernsehers werden ersetzt.", "As configurações, grupos e canais próprios desta TV são substituídos.", "Impostazioni, gruppi e canali propri di questa TV vengono sostituiti.");
        m("Its settings, groups and own channels are sent. Nothing changes on this TV.", "Se envían sus ajustes, grupos y canales propios. Nada cambia en este televisor.", "Ses paramètres, groupes et chaînes ajoutées sont envoyés. Rien ne change sur cette TV.", "Einstellungen, Gruppen und eigene Sender werden gesendet. An diesem Fernseher ändert sich nichts.", "São enviados as configurações, grupos e canais próprios. Nada muda nesta TV.", "Vengono inviati impostazioni, gruppi e canali propri. Su questa TV non cambia nulla.");
        m("Allow", "Permitir", "Autoriser", "Zulassen", "Permitir", "Consenti");
        m("Decline", "Rechazar", "Refuser", "Ablehnen", "Recusar", "Rifiuta");
        m("Synced with %s", "Sincronizado con %s", "Synchronisé avec %s", "Mit %s synchronisiert", "Sincronizado com %s", "Sincronizzato con %s");
        m("%s declined", "%s lo rechazó", "%s a refusé", "%s hat abgelehnt", "%s recusou", "%s ha rifiutato");
        m("No answer from %s", "%s no respondió", "Pas de réponse de %s", "Keine Antwort von %s", "Sem resposta de %s", "Nessuna risposta da %s");
        m("%s is busy. Try again in a minute.", "%s está ocupado. Inténtalo en un minuto.", "%s est occupée. Réessayez dans une minute.", "%s ist beschäftigt. Versuche es in einer Minute erneut.", "%s está ocupada. Tente de novo em um minuto.", "%s è occupata. Riprova tra un minuto.");
        m("Couldn't sync with %s", "No se pudo sincronizar con %s", "Impossible de synchroniser avec %s", "Synchronisierung mit %s fehlgeschlagen", "Não foi possível sincronizar com %s", "Impossibile sincronizzare con %s");
        m("WorldTV on GitHub", "WorldTV en GitHub", "WorldTV sur GitHub", "WorldTV auf GitHub", "WorldTV no GitHub", "WorldTV su GitHub");
        m("Report a problem or suggest a feature", "Informa de un problema o sugiere una función", "Signalez un problème ou proposez une fonctionnalité", "Ein Problem melden oder eine Funktion vorschlagen", "Relate um problema ou sugira um recurso", "Segnala un problema o suggerisci una funzione");
        m("From a phone or computer", "Desde un teléfono u ordenador", "Depuis un téléphone ou un ordinateur", "Von einem Handy oder Computer", "De um celular ou computador", "Da un telefono o computer");
        m("Open this address in a web browser:", "Abre esta dirección en un navegador:", "Ouvrez cette adresse dans un navigateur :", "Öffne diese Adresse im Browser:", "Abra este endereço em um navegador:", "Apri questo indirizzo in un browser:");
        m("Or scan with a phone", "O escanéalo con un teléfono", "Ou scannez avec un téléphone", "Oder mit dem Handy scannen", "Ou escaneie com um celular", "Oppure inquadra con un telefono");
        m("This TV", "Este televisor", "Ce téléviseur", "Dieser Fernseher", "Esta TV", "Questa TV");
        m("Close", "Cerrar", "Fermer", "Schließen", "Fechar", "Chiudi");
        m("Couldn't start local backup server", "No se pudo iniciar el servidor local", "Impossible de démarrer le serveur local", "Lokaler Backup-Server konnte nicht gestartet werden", "Não foi possível iniciar o servidor local", "Impossibile avviare il server locale");
        m("Backup restored", "Copia restaurada", "Sauvegarde restaurée", "Backup wiederhergestellt", "Backup restaurado", "Backup ripristinato");
        m("Category", "Categoría", "Catégorie", "Kategorie", "Categoria", "Categoria");
        m("All categories", "Todas las categorías", "Toutes les catégories", "Alle Kategorien", "Todas as categorias", "Tutte le categorie");
        m("Search or pick from groups and recent", "Busca o elige entre grupos y recientes", "Recherchez ou choisissez parmi les groupes et les récents", "Suchen oder aus Gruppen und Verlauf wählen", "Pesquise ou escolha entre grupos e recentes", "Cerca o scegli tra gruppi e recenti");
        m("Country", "País", "Pays", "Land", "País", "Paese");
        m("1 channel", "1 canal", "1 chaîne", "1 Sender", "1 canal", "1 canale");
        m("%d channels", "%d canales", "%d chaînes", "%d Sender", "%d canais", "%d canali");
        m("1 station", "1 emisora", "1 station", "1 Sender", "1 estação", "1 stazione");
        m("%d stations", "%d emisoras", "%d stations", "%d Sender", "%d estações", "%d stazioni");
        m("1 new channel", "1 canal nuevo", "1 nouvelle chaîne", "1 neuer Sender", "1 canal novo", "1 nuovo canale");
        m("%d new channels", "%d canales nuevos", "%d nouvelles chaînes", "%d neue Sender", "%d canais novos", "%d nuovi canali");
        m("1 new station", "1 emisora nueva", "1 nouvelle station", "1 neuer Sender", "1 estação nova", "1 nuova stazione");
        m("%d new stations", "%d emisoras nuevas", "%d nouvelles stations", "%d neue Sender", "%d estações novas", "%d nuove stazioni");
        m("%s in all countries", "%s en todos los países", "%s dans tous les pays", "%s in allen Ländern", "%s em todos os países", "%s in tutti i paesi");
        m("1 country", "1 país", "1 pays", "1 Land", "1 país", "1 paese");
        m("%d countries", "%d países", "%d pays", "%d Länder", "%d países", "%d paesi");
        m("loading more…", "cargando más…", "chargement…", "lädt weitere…", "carregando mais…", "caricamento…");
        m("Other", "Otros", "Autres", "Sonstige", "Outros", "Altro");
        m("Loading…", "Cargando…", "Chargement…", "Wird geladen…", "Carregando…", "Caricamento…");

        // ---- Mode switch
        m("Live TV", "TV en directo", "TV en direct", "Live-TV", "TV ao vivo", "TV in diretta");

        // ---- Loading, empty and error messages
        m("TV channels", "Canales de TV", "Chaînes TV", "TV-Sender", "Canais de TV", "Canali TV");
        m("Loading the channel list…\nThe first launch takes a little longer.", "Cargando la lista de canales…\nLa primera vez tarda un poco más.", "Chargement de la liste des chaînes…\nLe premier lancement est un peu plus long.", "Senderliste wird geladen…\nDer erste Start dauert etwas länger.", "Carregando a lista de canais…\nA primeira vez demora um pouco mais.", "Caricamento dell'elenco dei canali…\nIl primo avvio richiede un po' più di tempo.");
        m("Couldn't load the channel list.", "No se pudo cargar la lista de canales.", "Impossible de charger la liste des chaînes.", "Die Senderliste konnte nicht geladen werden.", "Não foi possível carregar a lista de canais.", "Impossibile caricare l'elenco dei canali.");
        m("Check the internet connection and select “Refresh channel list”.", "Revisa la conexión a internet y selecciona «Actualizar canales».", "Vérifiez la connexion internet et sélectionnez « Actualiser les chaînes ».", "Prüfe die Internetverbindung und wähle dann „Senderliste aktualisieren“ aus.", "Verifique a conexão com a internet e selecione “Atualizar a lista de canais”.", "Controlla la connessione a internet e seleziona “Aggiorna i canali”.");
        m("Loading radio stations…", "Cargando emisoras…", "Chargement des stations…", "Radiosender werden geladen…", "Carregando estações…", "Caricamento delle stazioni…");
        m("Sorting channels…", "Ordenando canales…", "Tri des chaînes…", "Sender werden sortiert…", "Organizando canais…", "Ordinamento dei canali…");
        m("Downloading the channel list (%s)…", "Descargando la lista de canales (%s)…", "Téléchargement de la liste des chaînes (%s)…", "Senderliste wird heruntergeladen (%s)…", "Baixando a lista de canais (%s)…", "Download dell'elenco dei canali (%s)…");
        m("No stations found.", "No se encontraron emisoras.", "Aucune station trouvée.", "Keine Sender gefunden.", "Nenhuma estação encontrada.", "Nessuna stazione trovata.");
        m("No channels here.", "No hay canales aquí.", "Aucune chaîne ici.", "Hier gibt es keine Sender.", "Nenhum canal aqui.", "Nessun canale qui.");
        m("No stations here.", "No hay emisoras aquí.", "Aucune station ici.", "Hier gibt es keine Sender.", "Nenhuma estação aqui.", "Nessuna stazione qui.");
        m("Couldn't load this list.\nCheck the internet connection and try again.", "No se pudo cargar esta lista.\nRevisa la conexión a internet e inténtalo de nuevo.", "Impossible de charger cette liste.\nVérifiez la connexion internet et réessayez.", "Diese Liste konnte nicht geladen werden.\nPrüfe die Internetverbindung und versuche es erneut.", "Não foi possível carregar esta lista.\nVerifique a conexão com a internet e tente de novo.", "Impossibile caricare questo elenco.\nControlla la connessione a internet e riprova.");
        m("No stations match “%s”.", "Ninguna emisora coincide con «%s».", "Aucune station ne correspond à « %s ».", "Keine Sender passen zu „%s“.", "Nenhuma estação corresponde a “%s”.", "Nessuna stazione corrisponde a “%s”.");
        m("No channels or countries match “%s”.", "Ningún canal ni país coincide con «%s».", "Aucune chaîne ni aucun pays ne correspond à « %s ».", "Keine Sender oder Länder passen zu „%s“.", "Nenhum canal ou país corresponde a “%s”.", "Nessun canale o paese corrisponde a “%s”.");
        m("Couldn't load the rest of this list", "No se pudo cargar el resto de la lista", "Impossible de charger la suite de la liste", "Der Rest der Liste konnte nicht geladen werden", "Não foi possível carregar o resto da lista", "Impossibile caricare il resto dell'elenco");
        m("Couldn't reach the radio directory", "No se pudo conectar con el directorio de radio", "Impossible de joindre l'annuaire radio", "Das Radioverzeichnis ist nicht erreichbar", "Não foi possível acessar o diretório de rádio", "Impossibile raggiungere l'elenco delle radio");
        m("The channel list is still loading", "La lista de canales aún se está cargando", "La liste des chaînes est encore en chargement", "Die Senderliste wird noch geladen", "A lista de canais ainda está carregando", "L'elenco dei canali è ancora in caricamento");
        m("The station list is still loading", "La lista de emisoras aún se está cargando", "La liste des stations est encore en chargement", "Die Senderliste wird noch geladen", "A lista de estações ainda está carregando", "L'elenco delle stazioni è ancora in caricamento");
        m("Couldn't load the map", "No se pudo cargar el mapa", "Impossible de charger la carte", "Die Karte konnte nicht geladen werden", "Não foi possível carregar o mapa", "Impossibile caricare la mappa");

        // ---- Playback
        m("Trying backup stream %d of %d…", "Probando la transmisión de respaldo %d de %d…", "Essai du flux de secours %d sur %d…", "Versuche Ersatz-Stream %d von %d…", "Tentando a transmissão reserva %d de %d…", "Provo il flusso di riserva %d di %d…");
        m("This channel isn't working right now.\nIt may be offline or blocked in your region.", "Este canal no funciona ahora mismo.\nPuede estar caído o bloqueado en tu región.", "Cette chaîne ne fonctionne pas pour le moment.\nElle est peut-être hors ligne ou bloquée dans votre région.", "Dieser Sender funktioniert gerade nicht.\nEr ist evtl. offline oder in deiner Region gesperrt.", "Este canal não está funcionando agora.\nPode estar fora do ar ou bloqueado na sua região.", "Questo canale non funziona al momento.\nPotrebbe essere offline o bloccato nella tua zona.");
        m("This channel took too long to load.", "Este canal ha tardado demasiado en cargar.", "Cette chaîne a mis trop de temps à charger.", "Dieser Sender hat zu lange zum Laden gebraucht.", "Este canal demorou demais para carregar.", "Questo canale ha impiegato troppo tempo a caricarsi.");
        m("This station took too long to load.", "Esta emisora ha tardado demasiado en cargar.", "Cette station a mis trop de temps à charger.", "Dieser Sender hat zu lange zum Laden gebraucht.", "Esta estação demorou demais para carregar.", "Questa stazione ha impiegato troppo tempo a caricarsi.");
        m("It still may not work after adjusting your settings.", "Puede que siga sin funcionar después de cambiar los ajustes.", "Cela peut ne toujours pas fonctionner après avoir modifié vos paramètres.", "Auch nach dem Anpassen der Einstellungen funktioniert es evtl. nicht.", "Pode continuar sem funcionar mesmo depois de alterar as configurações.", "Potrebbe non funzionare anche dopo aver modificato le impostazioni.");
        m("See %s to wait longer", "Ve a %s para esperar más", "Voir %s pour attendre plus longtemps", "Längere Wartezeit unter %s", "Veja %s para esperar mais", "Vedi %s per attendere più a lungo");
        m("This station isn't working right now.\nIt may be offline or blocked in your region.", "Esta emisora no funciona ahora mismo.\nPuede estar caída o bloqueada en tu región.", "Cette station ne fonctionne pas pour le moment.\nElle est peut-être hors ligne ou bloquée dans votre région.", "Dieser Sender funktioniert gerade nicht.\nEr ist evtl. offline oder in deiner Region gesperrt.", "Esta estação não está funcionando agora.\nPode estar fora do ar ou bloqueada na sua região.", "Questa stazione non funziona al momento.\nPotrebbe essere offline o bloccata nella tua zona.");
        m("Network issues detected.\nPlayback resumes when the network is back.", "Se detectaron problemas de red.\nLa reproducción sigue cuando vuelva la red.", "Problèmes de réseau détectés.\nLa lecture reprendra au retour du réseau.", "Netzwerkprobleme erkannt.\nDie Wiedergabe geht weiter, sobald das Netzwerk zurück ist.", "Problemas de rede detectados.\nA reprodução continua quando a rede voltar.", "Rilevati problemi di rete.\nLa riproduzione riprende quando torna la rete.");
        m("Press ▲ or ▼ for another one.", "Pulsa ▲ o ▼ para cambiar.", "Appuyez sur ▲ ou ▼ pour en changer.", "Drücke ▲ oder ▼ für einen anderen.", "Pressione ▲ ou ▼ para mudar.", "Premi ▲ o ▼ per cambiare.");
        m("Paused  ·  Press OK or Play to resume", "En pausa  ·  Pulsa OK o Play para continuar", "En pause  ·  Appuyez sur OK ou Play pour reprendre", "Pausiert  ·  OK oder Play drücken zum Fortsetzen", "Pausado  ·  Pressione OK ou Play para continuar", "In pausa  ·  Premi OK o Play per riprendere");
        m("Paused  ·  Press Play to resume", "En pausa  ·  Pulsa Play para continuar", "En pause  ·  Appuyez sur Play pour reprendre", "Pausiert  ·  Play drücken zum Fortsetzen", "Pausado  ·  Pressione Play para continuar", "In pausa  ·  Premi Play per riprendere");
        m("Stream %d of %d", "Transmisión %d de %d", "Flux %d sur %d", "Stream %d von %d", "Transmissão %d de %d", "Flusso %d di %d");
        m("▲ ▼  change channel", "▲ ▼  cambiar de canal", "▲ ▼  changer de chaîne", "▲ ▼  Sender wechseln", "▲ ▼  mudar de canal", "▲ ▼  cambia canale");
        m("▲ ▼  change station", "▲ ▼  cambiar de emisora", "▲ ▼  changer de station", "▲ ▼  Sender wechseln", "▲ ▼  mudar de estação", "▲ ▼  cambia stazione");
        m("region-locked", "bloqueado por región", "bloqué par région", "regional gesperrt", "bloqueado por região", "bloccato per zona");

        // ---- Multi-view options and stream health
        m("Audio", "Audio", "Audio", "Audio", "Áudio", "Audio");
        m("Automatic", "Automática", "Automatique", "Automatisch", "Automática", "Automatica");
        m("Bottom left", "Abajo a la izquierda", "En bas à gauche", "Unten links", "Inferior esquerdo", "In basso a sinistra");
        m("Bottom right", "Abajo a la derecha", "En bas à droite", "Unten rechts", "Inferior direito", "In basso a destra");
        m("Buffer", "Búfer", "Tampon", "Puffer", "Buffer", "Buffer");
        m("Buffering", "Cargando búfer", "Mise en mémoire tampon", "Puffern", "Carregando", "Buffering");
        m("Codec", "Códec", "Codec", "Codec", "Codec", "Codec");
        m("Dropped frames", "Fotogramas perdidos", "Images perdues", "Verworfene Frames", "Quadros descartados", "Fotogrammi persi");
        m("feed stopped updating", "la señal dejó de actualizarse", "le flux ne se met plus à jour", "Feed wird nicht mehr aktualisiert", "o sinal parou de atualizar", "il flusso non si aggiorna più");
        m("Live delay", "Retraso en directo", "Retard du direct", "Live-Verzögerung", "Atraso ao vivo", "Ritardo diretta");
        m("Paused", "En pausa", "En pause", "Pausiert", "Pausado", "In pausa");
        m("Shows playback details in a corner of the screen", "Muestra datos de reproducción en una esquina de la pantalla", "Affiche les détails de lecture dans un coin de l'écran", "Zeigt Wiedergabedetails in einer Ecke des Bildschirms", "Mostra detalhes da reprodução em um canto da tela", "Mostra dettagli di riproduzione in un angolo dello schermo");
        m("Playback error", "Error de reproducción", "Erreur de lecture", "Wiedergabefehler", "Erro de reprodução", "Errore di riproduzione");
        m("Playing", "Reproduciendo", "Lecture", "Wiedergabe", "Reproduzindo", "In riproduzione");
        m("Quality", "Calidad", "Qualité", "Qualität", "Qualidade", "Qualità");
        m("Stream health", "Estado de la transmisión", "État du flux", "Streamstatus", "Estado da transmissão", "Stato del flusso");
        m("Stream health position", "Posición del estado de la transmisión", "Position de l'état du flux", "Position des Streamstatus", "Posição do estado da transmissão", "Posizione dello stato del flusso");
        m("Where stream health appears on the screen", "Dónde aparece el estado de la transmisión en la pantalla", "Où l'état du flux apparaît à l'écran", "Wo der Streamstatus auf dem Bildschirm erscheint", "Onde o estado da transmissão aparece na tela", "Dove appare lo stato del flusso sullo schermo");
        m("Where device status appears on the screen", "Dónde aparece el estado del dispositivo en la pantalla", "Où l'état de l'appareil apparaît à l'écran", "Wo der Gerätestatus auf dem Bildschirm erscheint", "Onde o estado do dispositivo aparece na tela", "Dove appare lo stato del dispositivo sullo schermo");
        m("Device status", "Estado del dispositivo", "État de l'appareil", "Gerätestatus", "Estado do dispositivo", "Stato del dispositivo");
        m("Device status position", "Posición del estado del dispositivo", "Position de l'état de l'appareil", "Position des Gerätestatus", "Posição do estado do dispositivo", "Posizione dello stato del dispositivo");
        m("Shows details about the TV such as memory use and heat in a corner of the screen", "Muestra datos del televisor como el uso de memoria y la temperatura en una esquina de la pantalla", "Affiche des détails sur la TV comme la mémoire utilisée et la température dans un coin de l'écran", "Zeigt Angaben zum Fernseher wie Speichernutzung und Temperatur in einer Ecke des Bildschirms", "Mostra detalhes da TV como uso de memória e temperatura em um canto da tela", "Mostra dettagli sulla TV come uso della memoria e temperatura in un angolo dello schermo");
        m("Normal", "Normal", "Normal", "Normal", "Normal", "Normale");
        m("Warm", "Templado", "Tiède", "Warm", "Morno", "Tiepido");
        m("Hot", "Caliente", "Chaud", "Heiß", "Quente", "Caldo");
        m("Very hot", "Muy caliente", "Très chaud", "Sehr heiß", "Muito quente", "Molto caldo");
        m("Too hot", "Demasiado caliente", "Trop chaud", "Zu heiß", "Quente demais", "Troppo caldo");
        m("Low on memory", "Poca memoria", "Mémoire faible", "Wenig Arbeitsspeicher", "Pouca memória", "Poca memoria");
        m("Device", "Dispositivo", "Appareil", "Gerät", "Dispositivo", "Dispositivo");
        m("CPU", "CPU", "Processeur", "CPU", "CPU", "CPU");
        m("Memory", "Memoria", "Mémoire", "Arbeitsspeicher", "Memória", "Memoria");
        m("Java heap", "Memoria Java", "Mémoire Java", "Java-Heap", "Memória Java", "Memoria Java");
        m("Network", "Red", "Réseau", "Netzwerk", "Rede", "Rete");
        m("Storage", "Almacenamiento", "Stockage", "Speicherplatz", "Armazenamento", "Spazio");
        m("Display", "Pantalla", "Écran", "Anzeige", "Tela", "Schermo");
        m("Heat", "Temperatura", "Température", "Temperatur", "Temperatura", "Temperatura");
        m("%d cores", "%d núcleos", "%d cœurs", "%d Kerne", "%d núcleos", "%d core");
        m("Using %s", "En uso: %s", "Utilisé : %s", "Belegt: %s", "Em uso: %s", "In uso: %s");
        m("%1$s free of %2$s", "%1$s libres de %2$s", "%1$s libres sur %2$s", "%1$s von %2$s frei", "%1$s livres de %2$s", "%1$s liberi su %2$s");
        m("%1$s of %2$s", "%1$s de %2$s", "%1$s sur %2$s", "%1$s von %2$s", "%1$s de %2$s", "%1$s su %2$s");
        m("%1$d of %2$d channels", "%1$d de %2$d canales", "%1$d sur %2$d chaînes", "%1$d von %2$d Sendern", "%1$d de %2$d canais", "%1$d su %2$d canali"); // a place in a list: "3 of 30002 channels"
        m("%1$d of %2$d stations", "%1$d de %2$d emisoras", "%1$d sur %2$d stations", "%1$d von %2$d Sendern", "%1$d de %2$d estações", "%1$d su %2$d stazioni");
        m("%1$d of %2$d countries", "%1$d de %2$d países", "%1$d sur %2$d pays", "%1$d von %2$d Ländern", "%1$d de %2$d países", "%1$d su %2$d paesi");
        m("%s free", "%s libres", "%s libres", "%s frei", "%s livres", "%s liberi");
        m("%s down", "%s de bajada", "%s en réception", "%s Download", "%s de download", "%s in download");
        m("Load %s", "Carga %s", "Charge %s", "Last %s", "Carga %s", "Carico %s");
        m("%s of its limit", "%s de su límite", "%s de sa limite", "%s des Limits", "%s do limite", "%s del limite");
        m("Not connected", "Sin conexión", "Non connecté", "Nicht verbunden", "Sem conexão", "Non connesso");
        m("The stream has ended.", "La transmisión ha terminado.", "Le flux est terminé.", "Der Stream ist beendet.", "A transmissão terminou.", "La diretta è terminata.");
        m("Time buffering", "Tiempo de búfer", "Temps de mise en mémoire tampon", "Pufferzeit", "Tempo de buffer", "Tempo di buffering");
        m("Top left", "Arriba a la izquierda", "En haut à gauche", "Oben links", "Superior esquerdo", "In alto a sinistra");
        m("Top right", "Arriba a la derecha", "En haut à droite", "Oben rechts", "Superior direito", "In alto a destra");
        m("Video", "Vídeo", "Vidéo", "Video", "Vídeo", "Video");
        m("Watch this one full screen", "Ver este canal a pantalla completa", "Regarder ce direct en plein écran", "Diesen im Vollbild ansehen", "Assistir a este canal em tela cheia", "Guarda questo canale a schermo intero");

        // ---- Search & browse and Settings sections
        m("Search & browse", "Buscar y explorar", "Rechercher et parcourir", "Suchen & entdecken", "Pesquisar e explorar", "Cerca ed esplora");
        m("Recent searches", "Búsquedas recientes", "Recherches récentes", "Letzte Suchen", "Pesquisas recentes", "Ricerche recenti");
        m("About & updates", "Info y actualizaciones", "À propos et mises à jour", "Info & Updates", "Sobre e atualizações", "Info e aggiornamenti");
        m("Updates", "Actualizaciones", "Mises à jour", "Updates", "Atualizações", "Aggiornamenti");
        m("Feedback", "Comentarios", "Vos retours", "Feedback", "Comentários", "Feedback");
        m("Other TVs", "Otros televisores", "Autres téléviseurs", "Andere Fernseher", "Outras TVs", "Altre TV");
        m("Backup & sync", "Copias y sincronización", "Sauvegarde et synchro", "Backup & Sync", "Backup e sincronização", "Backup e sincronia");
        m("Channels & stations", "Canales y emisoras", "Chaînes et stations", "TV- & Radiosender", "Canais e estações", "Canali e stazioni");
        m("History & storage", "Historial y espacio", "Historique et stockage", "Verlauf & Speicher", "Histórico e espaço", "Cronologia e spazio");
        m("Hold OK  ·  remove", "Mantén OK  ·  quitar", "OK maintenu  ·  retirer", "OK halten  ·  entfernen", "Segure OK  ·  remover", "Tieni premuto OK  ·  rimuovi");
        m("Hold OK  ·  zoom in", "Mantén OK  ·  acercar", "OK maintenu  ·  rapprocher", "OK halten  ·  heranzoomen", "Segure OK  ·  aproximar", "Tieni premuto OK  ·  avvicina");
        m("Hold OK  ·  zoom out", "Mantén OK  ·  alejar", "OK maintenu  ·  éloigner", "OK halten  ·  herauszoomen", "Segure OK  ·  afastar", "Tieni premuto OK  ·  allontana");
        m("OK  ·  view channels", "OK  ·  ver canales", "OK  ·  voir les chaînes", "OK  ·  Sender ansehen", "OK  ·  ver canais", "OK  ·  vedi i canali");
        m("OK  ·  view stations", "OK  ·  ver emisoras", "OK  ·  voir les stations", "OK  ·  Radiosender ansehen", "OK  ·  ver estações", "OK  ·  vedi le stazioni");

        // ---- Globe
        m("Select a country", "Selecciona un país", "Sélectionnez un pays", "Wähle ein Land aus", "Selecione um país", "Seleziona un paese");
        m("▼  go to globe", "▼  ir al globo", "▼  aller au globe", "▼  zum Globus", "▼  ir para o globo", "▼  vai al globo");
        m("No channels match these filters", "Ningún canal coincide con estos filtros", "Aucune chaîne ne correspond à ces filtres", "Keine Sender passen zu diesen Filtern", "Nenhum canal corresponde a estes filtros", "Nessun canale corrisponde a questi filtri");
        m("▲ at the top  ·  go to TV/Radio switch", "▲ arriba del todo  ·  ir al selector TV/Radio", "▲ tout en haut  ·  aller au sélecteur TV/Radio", "▲ ganz oben  ·  zum TV/Radio-Umschalter", "▲ no topo  ·  ir para o seletor TV/Rádio", "▲ in cima  ·  vai al selettore TV/Radio");
        m("OK  ·  show played", "OK  ·  ver lo reproducido", "OK  ·  voir les lectures", "OK  ·  Gespieltes zeigen", "OK  ·  ver o que foi reproduzido", "OK  ·  mostra riprodotti");

        // ---- Settings
        m("On", "Sí", "Oui", "An", "Sim", "Sì");
        m("Off", "No", "Non", "Aus", "Não", "No");
        m("Language", "Idioma", "Langue", "Sprache", "Idioma", "Lingua");
        m("Menu language", "Idioma de los menús", "Langue des menus", "Menüsprache", "Idioma dos menus", "Lingua dei menu");
        m("Language for menus and messages", "Idioma de los menús y mensajes", "Langue des menus et des messages", "Sprache für Menüs und Meldungen", "Idioma dos menus e mensagens", "Lingua di menu e messaggi");
        m("Device language", "Idioma del dispositivo", "Langue de l'appareil", "Gerätesprache", "Idioma do dispositivo", "Lingua del dispositivo");
        m("Device country", "País del dispositivo", "Pays de l'appareil", "Land des Geräts", "País do dispositivo", "Paese del dispositivo");
        m("Start-up", "Al iniciar", "Démarrage", "Start", "Ao abrir", "Avvio");
        m("Opens everything as you left it", "Abre todo tal como lo dejaste", "Rouvre tout comme vous l'avez laissé", "Öffnet alles so wie beim Verlassen", "Abre tudo como você deixou", "Apre tutto come l'hai lasciato");
        m("TV - Search & browse", "TV - Buscar y explorar", "TV - Rechercher et parcourir", "TV - Suchen & entdecken", "TV - Pesquisar e explorar", "TV - Cerca ed esplora");
        m("TV - Guide", "TV - Guía", "TV - Guide", "TV - Programm", "TV - Guia", "TV - Guida");
        m("Radio - Search & browse", "Radio - Buscar y explorar", "Radio - Rechercher et parcourir", "Radio - Suchen & entdecken", "Rádio - Pesquisar e explorar", "Radio - Cerca ed esplora");
        m("TV - Groups", "TV - Grupos", "TV - Groupes", "TV - Gruppen", "TV - Grupos", "TV - Gruppi");
        m("Radio - Groups", "Radio - Grupos", "Radio - Groupes", "Radio - Gruppen", "Rádio - Grupos", "Radio - Gruppi");
        m("Where you left off", "Donde lo dejaste", "Là où vous en étiez", "Wo du aufgehört hast", "De onde parou", "Dove eri rimasto");
        m("Play the preview at start", "Reproducir la vista previa al iniciar", "Lire l'aperçu au démarrage", "Vorschau beim Start abspielen", "Reproduzir a prévia ao iniciar", "Riproduci l'anteprima all'avvio");
        m("Help", "Ayuda", "Aide", "Hilfe", "Ajuda", "Aiuto");
        m("Key hints", "Ayuda de teclas", "Aide des touches", "Tastenhinweise", "Dicas de teclas", "Suggerimenti tasti");
        m("Shows what the remote's keys do on each page", "Muestra qué hacen las teclas del mando en cada página", "Affiche ce que font les touches de la télécommande sur chaque page", "Zeigt auf jeder Seite die Funktion der Fernbedienungstasten", "Mostra o que as teclas do controle fazem em cada página", "Mostra cosa fanno i tasti del telecomando in ogni pagina");
        m("Plays your last channel or station in the preview when WorldTV opens", "Reproduce tu último canal o emisora en la vista previa al abrir WorldTV", "Lit votre dernière chaîne ou station dans l'aperçu à l'ouverture de WorldTV", "Spielt beim Öffnen von WorldTV deinen letzten Sender in der Vorschau ab", "Reproduz seu último canal ou estação na prévia ao abrir o WorldTV", "Riproduce l'ultimo canale o stazione nell'anteprima all'apertura di WorldTV");
        m("Start in", "Empezar en", "Démarrer sur", "Starten mit", "Começar em", "Avvia in");
        m("Which page WorldTV opens on", "En qué página se abre WorldTV", "La page affichée à l'ouverture de WorldTV", "Auf welcher Seite WorldTV startet", "Em qual página o WorldTV abre", "La pagina con cui si apre WorldTV");
        m("Browsing", "Navegación", "Navigation", "Navigation", "Navegação", "Navigazione");
        m("Hide region-locked TV channels", "Ocultar canales bloqueados por región", "Masquer les chaînes bloquées par région", "Regional gesperrte Sender ausblenden", "Ocultar canais bloqueados por região", "Nascondi i canali bloccati per zona");
        m("Hides channels marked as working only in some countries", "Oculta los canales que solo funcionan en algunos países", "Masque les chaînes qui ne fonctionnent que dans certains pays", "Blendet nur in manchen Ländern funktionierende Sender aus", "Oculta canais que só funcionam em alguns países", "Nasconde i canali che funzionano solo in alcuni paesi");
        m("Guide details", "Detalles de la Guía", "Détails du Guide", "Angaben im Programm", "Detalhes do Guia", "Dettagli della Guida");
        m("Flag", "Bandera", "Drapeau", "Flagge", "Bandeira", "Bandiera");
        m("Stream", "Transmisión", "Flux", "Stream", "Transmissão", "Flusso");
        m("Channel badge", "Insignia de los canales", "Badge des chaînes", "Senderkennzeichen", "Selo dos canais", "Badge dei canali");
        m("Station details", "Detalles de las emisoras", "Détails des stations", "Radiosender-Angaben", "Detalhes das estações", "Dettagli delle stazioni");
        m("Station badge", "Insignia de las emisoras", "Badge des stations", "Radiosender-Kennzeichen", "Selo das estações", "Badge delle stazioni");
        m("Which details to show under the name of each TV channel in the lists", "Qué detalles mostrar bajo el nombre de cada canal de TV en las listas", "Quels détails afficher sous le nom de chaque chaîne TV dans les listes", "Welche Angaben die Listen unter dem Namen jedes TV-Senders zeigen", "Quais detalhes mostrar sob o nome de cada canal de TV nas listas", "Quali dettagli mostrare sotto il nome di ogni canale TV negli elenchi");
        m("Which details to show in the badge of each TV channel in the lists", "Qué detalles mostrar en la insignia de cada canal de TV en las listas", "Quels détails afficher dans le badge de chaque chaîne TV dans les listes", "Welche Angaben die Listen im Kennzeichen jedes TV-Senders zeigen", "Quais detalhes mostrar no selo de cada canal de TV nas listas", "Quali dettagli mostrare nel badge di ogni canale TV negli elenchi");
        m("Which details to show under the name of each radio station in the lists", "Qué detalles mostrar bajo el nombre de cada emisora de radio en las listas", "Quels détails afficher sous le nom de chaque station de radio dans les listes", "Welche Angaben die Listen unter dem Namen jedes Radiosenders zeigen", "Quais detalhes mostrar sob o nome de cada estação de rádio nas listas", "Quali dettagli mostrare sotto il nome di ogni stazione radio negli elenchi");
        m("Which details to show in the badge of each radio station in the lists", "Qué detalles mostrar en la insignia de cada emisora de radio en las listas", "Quels détails afficher dans le badge de chaque station de radio dans les listes", "Welche Angaben die Listen im Kennzeichen jedes Radiosenders zeigen", "Quais detalhes mostrar no selo de cada estação de rádio nas listas", "Quali dettagli mostrare nel badge di ogni stazione radio negli elenchi");
        m("Which details to show under the name of each TV channel in the Guide", "Qué detalles mostrar bajo el nombre de cada canal de TV en la Guía", "Quels détails afficher sous le nom de chaque chaîne TV dans le Guide", "Welche Angaben das Programm unter dem Namen jedes TV-Senders zeigt", "Quais detalhes mostrar sob o nome de cada canal de TV no Guia", "Quali dettagli mostrare sotto il nome di ogni canale TV nella Guida");
        m("Example", "Ejemplo", "Exemple", "Beispiel", "Exemplo", "Esempio");
        m("Hold OK  ·  move up or down", "Mantén OK  ·  mover arriba o abajo", "OK maintenu  ·  déplacer vers le haut ou le bas", "OK halten  ·  nach oben oder unten verschieben", "Segure OK  ·  mover para cima ou para baixo", "Tieni premuto OK  ·  sposta su o giù");
        m("▲ ▼  ·  move detail", "▲ ▼  ·  mover detalle", "▲ ▼  ·  déplacer le détail", "▲ ▼  ·  Angabe verschieben", "▲ ▼  ·  mover detalhe", "▲ ▼  ·  sposta dettaglio");
        m("Channel details", "Detalles de los canales", "Détails des chaînes", "Senderangaben", "Detalhes dos canais", "Dettagli dei canali");
        m("Region lock", "Bloqueo por región", "Blocage par région", "Regionalsperre", "Bloqueio por região", "Blocco per zona");
        m("Number of streams", "Número de transmisiones", "Nombre de flux", "Anzahl der Streams", "Número de transmissões", "Numero di flussi");
        m("In a group", "En un grupo", "Dans un groupe", "In einer Gruppe", "Em um grupo", "In un gruppo");
        m("Prime time", "Horario estelar", "Prime time", "Hauptsendezeit", "Horário nobre", "Prima serata");
        m("Recently added", "Añadidos recientemente", "Ajouts récents", "Neu hinzugefügt", "Adicionados recentemente", "Aggiunti di recente");
        m("Only streams added in the last %d days", "Solo transmisiones añadidas en los últimos %d días", "Seulement les flux ajoutés ces %d derniers jours", "Nur in den letzten %d Tagen hinzugefügte Streams", "Só transmissões adicionadas nos últimos %d dias", "Solo flussi aggiunti negli ultimi %d giorni");
        m("Mark as new for", "Marcar como nuevo durante", "Marquer comme nouveau pendant", "Als neu markieren für", "Marcar como novo durante", "Segna come nuovo per");
        m("How long new channels and stations stay marked as new and under Recently added", "Cuánto tiempo los canales y emisoras nuevos siguen marcados como nuevos y en Añadidos recientemente", "Combien de temps les nouvelles chaînes et stations restent marquées comme nouvelles et dans Ajouts récents", "Wie lange neue Sender als neu markiert und unter Neu hinzugefügt bleiben", "Por quanto tempo canais e estações novos ficam marcados como novos e em Adicionados recentemente", "Per quanto tempo i nuovi canali e stazioni restano segnati come nuovi e tra Aggiunti di recente");
        m("Prime time start", "Inicio del horario estelar", "Début du prime time", "Beginn der Hauptsendezeit", "Início do horário nobre", "Inizio della prima serata");
        m("Prime time end", "Fin del horario estelar", "Fin du prime time", "Ende der Hauptsendezeit", "Fim do horário nobre", "Fine della prima serata");
        m("When prime time starts in each country's local time", "Cuándo empieza el horario estelar en la hora local de cada país", "Quand le prime time commence à l'heure locale de chaque pays", "Wann die Hauptsendezeit nach der Ortszeit des jeweiligen Landes beginnt", "Quando o horário nobre começa na hora local de cada país", "Quando inizia la prima serata nell'ora locale di ogni paese");
        m("When prime time ends in each country's local time", "Cuándo termina el horario estelar en la hora local de cada país", "Quand le prime time se termine à l'heure locale de chaque pays", "Wann die Hauptsendezeit nach der Ortszeit des jeweiligen Landes endet", "Quando o horário nobre termina na hora local de cada país", "Quando finisce la prima serata nell'ora locale di ogni paese");
        m("Time zones", "Zonas horarias", "Fuseaux horaires", "Zeitzonen", "Fusos horários", "Fusi orari");
        m("Playback", "Reproducción", "Lecture", "Wiedergabe", "Reprodução", "Riproduzione");
        m("Low memory mode", "Modo de poca memoria", "Mode mémoire réduite", "Modus für wenig Speicher", "Modo de pouca memória", "Modalità memoria ridotta");
        m("Helps a TV run smoothly by loading less of a stream ahead but it may pause more often on a slow connection. Turns on automatically when the TV runs low on memory.", "Ayuda a que el televisor funcione con fluidez al cargar por adelantado menos parte de la transmisión aunque puede pausarse más a menudo con una conexión lenta. Se activa automáticamente cuando el televisor se queda con poca memoria.", "Aide la TV à rester fluide en chargeant une plus petite partie du flux à l'avance même si la lecture peut s'interrompre plus souvent avec une connexion lente. S'active automatiquement lorsque la TV manque de mémoire.", "Lädt weniger vom Stream im Voraus für einen flüssig laufenden Fernseher und kann bei langsamer Verbindung öfter stocken. Schaltet sich bei knappem Arbeitsspeicher automatisch ein.", "Ajuda a TV a funcionar bem carregando menos da transmissão com antecedência embora ela possa pausar mais vezes em uma conexão lenta. É ativado automaticamente quando a TV está com pouca memória.", "Aiuta la TV a funzionare in modo fluido caricando in anticipo una parte minore del flusso ma può interrompersi più spesso con una connessione lenta. Si attiva automaticamente quando la TV ha poca memoria libera.");
        m("Even volume", "Volumen uniforme", "Volume égalisé", "Gleichmäßige Lautstärke", "Volume uniforme", "Volume uniforme");
        m("Evens out loud and quiet channels and stations", "Iguala el volumen entre canales y emisoras", "Égalise le volume des chaînes et stations trop fortes ou trop faibles", "Gleicht laute und leise Sender an", "Iguala o volume entre canais e estações", "Uniforma il volume tra canali e stazioni");
        m("Sound in the preview", "Sonido en la vista previa", "Son dans l'aperçu", "Ton in der Vorschau", "Som na prévia", "Audio nell'anteprima");
        m("Plays sound in the preview as well as in full screen", "Reproduce el sonido en la vista previa además de en pantalla completa", "Joue le son dans l'aperçu comme en plein écran", "Spielt den Ton in der Vorschau und im Vollbild", "Toca o som na prévia e também em tela cheia", "Riproduce l'audio nell'anteprima oltre che a schermo intero");
        m("Give up on a stream after", "Abandonar una transmisión tras", "Abandonner un flux après", "Stream aufgeben nach", "Desistir de uma transmissão após", "Abbandona un flusso dopo");
        m("How long to wait for a stream before trying its backup", "Cuánto esperar una transmisión antes de probar la de respaldo", "Combien de temps attendre un flux avant d'essayer celui de secours", "Wartezeit auf einen Stream vor dem Versuch mit seinem Ersatz", "Quanto esperar por uma transmissão antes de tentar a reserva", "Quanto attendere un flusso prima di provare quello di riserva");
        m("%d seconds", "%d segundos", "%d secondes", "%d Sekunden", "%d segundos", "%d secondi");
        m("Channel info in full screen", "Info del canal en pantalla completa", "Infos de la chaîne en plein écran", "Senderinfo im Vollbild", "Informações do canal em tela cheia", "Info canale a schermo intero");
        m("How long the channel info overlay stays on screen", "Cuánto tiempo permanece en pantalla la información del canal", "Durée d'affichage des infos de la chaîne à l'écran", "Wie lange die Senderinfo eingeblendet bleibt", "Quanto tempo as informações do canal ficam na tela", "Per quanto le info del canale restano sullo schermo");
        m("Refresh lists", "Actualizar listas", "Actualiser les listes", "Listen aktualisieren", "Atualizar listas", "Aggiorna gli elenchi");
        m("How often the TV and radio lists are downloaded again", "Cada cuánto se vuelven a descargar las listas de TV y radio", "Fréquence de téléchargement des listes TV et radio", "Wie oft die TV- und Radiolisten neu geladen werden", "Com que frequência as listas de TV e rádio são baixadas de novo", "Ogni quanto si riscaricano gli elenchi TV e radio");
        m("Daily", "A diario", "Chaque jour", "Täglich", "Diariamente", "Ogni giorno");
        m("Every %d days", "Cada %d días", "Tous les %d jours", "Alle %d Tage", "A cada %d dias", "Ogni %d giorni");
        m("Weekly", "Cada semana", "Chaque semaine", "Wöchentlich", "Semanalmente", "Ogni settimana");
        m("Refresh lists now", "Actualizar listas ahora", "Actualiser les listes maintenant", "Listen jetzt aktualisieren", "Atualizar listas agora", "Aggiorna gli elenchi ora");
        m("Downloads the latest TV channels and radio stations", "Descarga los últimos canales de TV y emisoras de radio", "Télécharge les dernières chaînes TV et stations de radio", "Lädt die neuesten TV- und Radiosender", "Baixa os canais de TV e estações de rádio mais recentes", "Scarica gli ultimi canali TV e stazioni radio");
        m("Refresh", "Actualizar", "Actualiser", "Aktualisieren", "Atualizar", "Aggiorna");
        m("Updating the channel list…", "Actualizando la lista de canales…", "Mise à jour de la liste des chaînes…", "Senderliste wird aktualisiert…", "Atualizando a lista de canais…", "Aggiornamento dell'elenco dei canali…");
        m("Updating the stations…", "Actualizando las emisoras…", "Mise à jour des stations…", "Sender werden aktualisiert…", "Atualizando as estações…", "Aggiornamento delle stazioni…");
        m("Updating channels and stations lists…", "Actualizando las listas de canales y emisoras…", "Mise à jour des listes de chaînes et de stations…", "TV- und Radiolisten werden aktualisiert…", "Atualizando as listas de canais e estações…", "Aggiornamento degli elenchi di canali e stazioni…");
        m("Downloading the latest channel and station lists…", "Descargando las últimas listas de canales y emisoras…", "Téléchargement des dernières listes de chaînes et de stations…", "Die neuesten TV- und Radiolisten werden geladen…", "Baixando as listas mais recentes de canais e estações…", "Scaricamento degli elenchi più recenti di canali e stazioni…");
        m("Checking for updates…", "Buscando actualizaciones…", "Recherche de mises à jour…", "Suche nach Updates…", "Procurando atualizações…", "Ricerca di aggiornamenti…");
        m("Downloading the update…", "Descargando la actualización…", "Téléchargement de la mise à jour…", "Update wird heruntergeladen…", "Baixando a atualização…", "Download dell'aggiornamento…");
        m("Couldn't update the channel list", "No se pudo actualizar la lista de canales", "Impossible de mettre à jour la liste des chaînes", "Senderliste konnte nicht aktualisiert werden", "Não foi possível atualizar a lista de canais", "Impossibile aggiornare l'elenco dei canali");
        m("Couldn't update the stations", "No se pudieron actualizar las emisoras", "Impossible de mettre à jour les stations", "Die Sender konnten nicht aktualisiert werden", "Não foi possível atualizar as estações", "Impossibile aggiornare le stazioni");
        m("Channel list updated", "Lista de canales actualizada", "Liste des chaînes mise à jour", "Senderliste aktualisiert", "Lista de canais atualizada", "Elenco dei canali aggiornato");
        m("Stations updated", "Emisoras actualizadas", "Stations mises à jour", "Radiosender aktualisiert", "Estações atualizadas", "Stazioni aggiornate");
        m("New channels: %d", "Canales nuevos: %d", "Nouvelles chaînes : %d", "Neue Sender: %d", "Canais novos: %d", "Nuovi canali: %d");
        m("With new streams: %d", "Con nuevas transmisiones: %d", "Avec de nouveaux flux : %d", "Mit neuen Streams: %d", "Com novas transmissões: %d", "Con nuovi flussi: %d");
        m("Removed: %d", "Eliminados: %d", "Supprimées : %d", "Entfernt: %d", "Removidos: %d", "Rimossi: %d");
        m("Nothing new", "Nada nuevo", "Rien de nouveau", "Nichts Neues", "Nada de novo", "Nessuna novità");
        m("Last updated: %s", "Última actualización: %s", "Dernière mise à jour : %s", "Zuletzt aktualisiert: %s", "Última atualização: %s", "Ultimo aggiornamento: %s");
        // ---- Stats
        m("Stats", "Estadísticas", "Statistiques", "Statistik", "Estatísticas", "Statistiche");
        m("Time spent watching and listening on this TV", "Tiempo de TV y radio en este televisor", "Temps passé à regarder et écouter sur cette TV", "Seh- und Hörzeit auf diesem Fernseher", "Tempo assistindo e ouvindo nesta TV", "Tempo di visione e ascolto su questa TV");
        m("Watched in total", "Visto en total", "Temps total de visionnage", "Insgesamt gesehen", "Total assistido", "Visto in totale");
        m("Listened in total", "Escuchado en total", "Temps total d'écoute", "Insgesamt gehört", "Total ouvido", "Ascoltato in totale");
        m("Last 7 days", "Últimos 7 días", "7 derniers jours", "Letzte 7 Tage", "Últimos 7 dias", "Ultimi 7 giorni");
        m("Channels watched", "Canales vistos", "Chaînes regardées", "Gesehene Sender", "Canais assistidos", "Canali guardati");
        m("Stations listened to", "Emisoras escuchadas", "Stations écoutées", "Gehörte Sender", "Estações ouvidas", "Stazioni ascoltate");
        m("Most watched channels", "Canales más vistos", "Chaînes les plus regardées", "Meistgesehene Sender", "Canais mais assistidos", "Canali più visti");
        m("Most played stations", "Emisoras más escuchadas", "Stations les plus écoutées", "Meistgehörte Sender", "Estações mais ouvidas", "Stazioni più ascoltate");
        m("Top countries", "Países principales", "Pays les plus suivis", "Top-Länder", "Principais países", "Paesi principali");
        m("Nothing yet", "Nada todavía", "Rien pour l'instant", "Noch nichts", "Nada ainda", "Ancora niente");
        m("%d h %d min", "%d h %d min", "%d h %d min", "%d Std. %d Min.", "%d h %d min", "%d h %d min");
        m("%d min", "%d min", "%d min", "%d Min.", "%d min", "%d min");
        m("%s s", "%s s", "%s s", "%s s", "%s s", "%s s");
        m("%d h", "%d h", "%d h", "%d Std.", "%d h", "%d h");
        m("%d d", "%d d", "%d j", "%d Tage", "%d d", "%d g");
        m("under a minute", "menos de un minuto", "moins d'une minute", "unter einer Minute", "menos de um minuto", "meno di un minuto");
        m("Stats are kept only on this TV.", "Las estadísticas solo se guardan en este televisor.", "Les statistiques restent sur cette TV.", "Die Statistik bleibt auf diesem Fernseher.", "As estatísticas ficam só nesta TV.", "Le statistiche restano solo su questa TV.");
        m("Clear stats", "Borrar estadísticas", "Effacer les statistiques", "Statistik löschen", "Limpar estatísticas", "Cancella le statistiche");
        m("Clears all watching and listening times", "Borra todos los tiempos de TV y radio", "Efface tous les temps de visionnage et d'écoute", "Löscht alle Seh- und Hörzeiten", "Apaga todos os tempos de TV e rádio", "Cancella tutti i tempi di visione e ascolto");
        m("Stats cleared", "Estadísticas borradas", "Statistiques effacées", "Statistik gelöscht", "Estatísticas apagadas", "Statistiche azzerate");

        // ---- Updates
        m("Check for updates", "Buscar actualizaciones", "Rechercher des mises à jour", "Nach Updates suchen", "Verificar atualizações", "Cerca aggiornamenti");
        m("Check for updates automatically", "Buscar actualizaciones automáticamente", "Rechercher les mises à jour automatiquement", "Automatisch nach Updates suchen", "Verificar atualizações automaticamente", "Cerca aggiornamenti automaticamente");
        m("Looks for a new version of WorldTV each time it starts", "Busca una nueva versión de WorldTV cada vez que se abre", "Recherche une nouvelle version de WorldTV à chaque ouverture", "Sucht bei jedem Start nach einer neuen Version von WorldTV", "Procura uma nova versão do WorldTV sempre que ele abre", "Cerca una nuova versione di WorldTV a ogni avvio");
        m("Version %s is installed", "La versión %s está instalada", "La version %s est installée", "Version %s ist installiert", "A versão %s está instalada", "È installata la versione %s");
        m("Version %s is installed and %s is available", "La versión %s está instalada y la %s está disponible", "La version %s est installée et la %s est disponible", "Version %s ist installiert und %s ist verfügbar", "A versão %s está instalada e a %s está disponível", "È installata la versione %s ed è disponibile la %s");
        m("Check", "Buscar", "Vérifier", "Prüfen", "Verificar", "Verifica");
        m("Checking…", "Buscando…", "Vérification…", "Wird geprüft…", "Verificando…", "Verifica in corso…");
        m("Version %s is up to date", "La versión %s está actualizada", "La version %s est à jour", "Version %s ist aktuell", "A versão %s está atualizada", "La versione %s è aggiornata");
        m("Downloading…", "Descargando…", "Téléchargement…", "Wird geladen…", "Baixando…", "Download in corso…");
        m("Version %s is installed but the check for a newer one failed", "La versión %s está instalada, pero no se pudo buscar otra más reciente", "La version %s est installée mais la recherche d'une plus récente a échoué", "Version %s ist installiert, aber die Suche nach einer neueren ist fehlgeschlagen", "A versão %s está instalada, mas não foi possível procurar uma mais recente", "È installata la versione %s ma la ricerca di una più recente non è riuscita");
        m("Couldn't install the update", "No se pudo instalar la actualización", "Impossible d'installer la mise à jour", "Update konnte nicht installiert werden", "Não foi possível instalar a atualização", "Impossibile installare l'aggiornamento");
        m("Couldn't delete the files", "No se pudieron eliminar los archivos", "Impossible de supprimer les fichiers", "Die Dateien konnten nicht gelöscht werden", "Não foi possível excluir os arquivos", "Impossibile eliminare i file");
        m("Try again", "Reintentar", "Réessayer", "Erneut versuchen", "Tentar de novo", "Riprova");

        m("Release notes", "Notas de la versión", "Notes de version", "Versionshinweise", "Notas da versão", "Note di rilascio");
        m("Update available", "Actualización disponible", "Mise à jour disponible", "Update verfügbar", "Atualização disponível", "Aggiornamento disponibile");
        m("WorldTV %s is ready to install. You have %s.", "WorldTV %s está lista para instalar. Tienes la %s.", "WorldTV %s est prête à être installée. Vous avez la %s.", "WorldTV %s kann installiert werden. Installiert ist %s.", "O WorldTV %s está pronto para instalar. Você tem a %s.", "WorldTV %s è pronta da installare. Hai la %s.");
        m("Install now", "Instalar ahora", "Installer maintenant", "Jetzt installieren", "Instalar agora", "Installa ora");
        m("Later", "Más tarde", "Plus tard", "Später", "Depois", "Più tardi");

        // ---- My channels / My stations
        m("My channels", "Mis canales", "Mes chaînes", "Meine Sender", "Meus canais", "I miei canali");
        m("My stations", "Mis emisoras", "Mes stations", "Meine Radiosender", "Minhas estações", "Le mie stazioni");
        m("Add a channel", "Añadir un canal", "Ajouter une chaîne", "Sender hinzufügen", "Adicionar um canal", "Aggiungi un canale");
        m("Add a station", "Añadir una emisora", "Ajouter une station", "Radiosender hinzufügen", "Adicionar uma estação", "Aggiungi una stazione");
        m("A stream link or an .m3u playlist to add many at once", "Un enlace de transmisión o una lista .m3u para añadir muchos a la vez", "Un lien de flux ou une liste .m3u pour en ajouter plusieurs d'un coup", "Ein Stream-Link oder eine .m3u-Liste mit vielen auf einmal", "Um link de transmissão ou uma lista .m3u para adicionar vários de uma vez", "Un link di streaming o una playlist .m3u per aggiungerne molti insieme");
        m("A stream link (.mp3, .aac, .m3u8, .pls, .m3u)", "Un enlace de transmisión (.mp3, .aac, .m3u8, .pls, .m3u)", "Un lien de flux (.mp3, .aac, .m3u8, .pls, .m3u)", "Ein Stream-Link (.mp3, .aac, .m3u8, .pls, .m3u)", "Um link de transmissão (.mp3, .aac, .m3u8, .pls, .m3u)", "Un link di streaming (.mp3, .aac, .m3u8, .pls, .m3u)");
        m("Name (optional)", "Nombre (opcional)", "Nom (facultatif)", "Name (optional)", "Nome (opcional)", "Nome (facoltativo)");
        m("Link (http:// or https://)", "Enlace (http:// o https://)", "Lien (http:// ou https://)", "Link (http:// oder https://)", "Link (http:// ou https://)", "Link (http:// o https://)");
        m("Save", "Guardar", "Enregistrer", "Speichern", "Salvar", "Salva");
        m("Cancel", "Cancelar", "Annuler", "Abbrechen", "Cancelar", "Annulla");
        m("Adding…", "Añadiendo…", "Ajout…", "Wird hinzugefügt…", "Adicionando…", "Aggiunta…");
        m("Added %s", "Añadido: %s", "Ajouté : %s", "Hinzugefügt: %s", "Adicionado: %s", "Aggiunto: %s");
        m("Added %d channels", "Se añadieron %d canales", "%d chaînes ajoutées", "%d Sender hinzugefügt", "%d canais adicionados", "%d canali aggiunti");
        m("Added %d stations", "Se añadieron %d emisoras", "%d stations ajoutées", "%d Radiosender hinzugefügt", "%d estações adicionadas", "%d stazioni aggiunte");
        m("Enter a link that starts with http:// or https://", "Escribe un enlace que empiece por http:// o https://", "Saisissez un lien commençant par http:// ou https://", "Gib einen Link mit http:// oder https:// am Anfang ein", "Digite um link que comece com http:// ou https://", "Inserisci un link che inizi con http:// o https://");
        m("Couldn't read that link", "No se pudo leer ese enlace", "Impossible de lire ce lien", "Dieser Link konnte nicht gelesen werden", "Não foi possível ler esse link", "Impossibile leggere quel link");
        m("Couldn't read that file", "No se pudo leer ese archivo", "Impossible de lire ce fichier", "Diese Datei konnte nicht gelesen werden", "Não foi possível ler esse arquivo", "Impossibile leggere quel file");
        m("Removed %s", "Eliminado: %s", "Supprimé : %s", "Entfernt: %s", "Removido: %s", "Rimosso: %s");


        // ---- On-screen key hints
        m("BACK  ·  go to globe", "ATRÁS  ·  ir al globo", "RETOUR  ·  aller au globe", "ZURÜCK  ·  zum Globus", "VOLTAR  ·  ir para o globo", "INDIETRO  ·  vai al globo");
        m("BACK  ·  close menu", "ATRÁS  ·  cerrar menú", "RETOUR  ·  fermer le menu", "ZURÜCK  ·  Menü schließen", "VOLTAR  ·  fechar menu", "INDIETRO  ·  chiudi menu");
        m("Hold ◀  ·  jump to filters", "Mantén ◀  ·  saltar a los filtros", "◀ maintenu  ·  sauter aux filtres", "◀ halten  ·  zu den Filtern springen", "Segure ◀  ·  pular para os filtros", "Tieni premuto ◀  ·  salta ai filtri");
        m("Hold ◀  ·  jump to search & filters", "Mantén ◀  ·  saltar a búsqueda y filtros", "◀ maintenu  ·  sauter à la recherche et aux filtres", "◀ halten  ·  zu Suche und Filtern springen", "Segure ◀  ·  pular para busca e filtros", "Tieni premuto ◀  ·  salta a ricerca e filtri");
        m("▶  ·  show preview in full screen", "▶  ·  ver la vista previa a pantalla completa", "▶  ·  voir l'aperçu en plein écran", "▶  ·  Vorschau im Vollbild ansehen", "▶  ·  ver a prévia em tela cheia", "▶  ·  vedi l'anteprima a schermo intero");
        m("Hold ▶  ·  show preview in full screen", "Mantén ▶  ·  ver la vista previa a pantalla completa", "▶ maintenu  ·  voir l'aperçu en plein écran", "▶ halten  ·  Vorschau im Vollbild ansehen", "Segure ▶  ·  ver a prévia em tela cheia", "Tieni premuto ▶  ·  vedi l'anteprima a schermo intero");
        m("OK or ▶  ·  show preview in full screen", "OK o ▶  ·  ver la vista previa a pantalla completa", "OK ou ▶  ·  voir l'aperçu en plein écran", "OK oder ▶  ·  Vorschau im Vollbild ansehen", "OK ou ▶  ·  ver a prévia em tela cheia", "OK o ▶  ·  vedi l'anteprima a schermo intero");
        m("OK or Hold ▶  ·  show preview in full screen", "OK o mantén ▶  ·  ver la vista previa a pantalla completa", "OK ou ▶ maintenu  ·  voir l'aperçu en plein écran", "OK oder ▶ halten  ·  Vorschau im Vollbild ansehen", "OK ou segure ▶  ·  ver a prévia em tela cheia", "OK o tieni premuto ▶  ·  vedi l'anteprima a schermo intero");
        m("Hold ◀  ·  jump to group menu", "Mantén ◀  ·  saltar al menú del grupo", "◀ maintenu  ·  sauter au menu du groupe", "◀ halten  ·  zum Gruppenmenü springen", "Segure ◀  ·  pular para o menu do grupo", "Tieni premuto ◀  ·  salta al menu del gruppo");

        m("Show captions", "Mostrar subtítulos", "Afficher les sous-titres", "Untertitel anzeigen", "Mostrar legendas", "Mostra sottotitoli");
        m("Caption size", "Tamaño de los subtítulos", "Taille des sous-titres", "Größe der Untertitel", "Tamanho das legendas", "Dimensione dei sottotitoli");
        m("How large captions are", "Qué tamaño tienen los subtítulos", "Quelle taille ont les sous-titres", "Wie groß Untertitel sind", "Qual é o tamanho das legendas", "Quanto sono grandi i sottotitoli");
        m("Caption placement", "Posición de los subtítulos", "Position des sous-titres", "Position der Untertitel", "Posição das legendas", "Posizione dei sottotitoli");
        m("Where captions appear", "Dónde aparecen los subtítulos", "Emplacement des sous-titres", "Position der Untertitel", "Onde as legendas aparecem", "Posizione dei sottotitoli");
        m("Top", "Arriba", "En haut", "Oben", "Em cima", "In alto");
        m("Middle", "Centro", "Au milieu", "Mitte", "Centro", "Al centro");
        m("Bottom", "Abajo", "En bas", "Unten", "Embaixo", "In basso");
        m("Closed captions", "Subtítulos", "Sous-titres", "Untertitel", "Legendas", "Sottotitoli");
        m("Shows captions when a channel includes them", "Muestra subtítulos cuando el canal los incluye", "Affiche les sous-titres quand la chaîne en propose", "Zeigt vorhandene Untertitel eines Senders", "Mostra legendas quando o canal as inclui", "Mostra i sottotitoli quando il canale li include");
        m("Same as the TV", "Como el televisor", "Comme la TV", "Wie am Fernseher", "Igual à TV", "Come la TV");
        m("Clear", "Borrar", "Effacer", "Löschen", "Limpar", "Cancella");
        m("Press OK again", "Pulsa OK otra vez", "Appuyez à nouveau sur OK", "Nochmal OK drücken", "Pressione OK de novo", "Premi di nuovo OK");
        m("Sources", "Fuentes", "Sources", "Quellen", "Fontes", "Fonti");
        m("iptv-org, Free-TV and Famelack", "iptv-org, Free-TV y Famelack", "iptv-org, Free-TV et Famelack", "iptv-org, Free-TV und Famelack", "iptv-org, Free-TV e Famelack", "iptv-org, Free-TV e Famelack");
        m("License", "Licencia", "Licence", "Lizenz", "Licença", "Licenza");
        m("Licenses", "Licencias", "Licences", "Lizenzen", "Licenças", "Licenze");
        m("Read the licenses", "Leer las licencias", "Lire les licences", "Lizenzen lesen", "Ler as licenças", "Leggi le licenze");
        m("The full text of each license", "El texto completo de cada licencia", "Le texte complet de chaque licence", "Der vollständige Text jeder Lizenz", "O texto completo de cada licença", "Il testo completo di ogni licenza");
        m("Open-source parts", "Componentes de código abierto", "Composants open source", "Open-Source-Bestandteile", "Componentes de código aberto", "Componenti open source");
        m("Copyright 2026 hcallen. Free to use, change and share for noncommercial purposes under the PolyForm Noncommercial License 1.0.0.", "Copyright 2026 hcallen. Se puede usar, modificar y compartir gratis con fines no comerciales según la PolyForm Noncommercial License 1.0.0.", "Copyright 2026 hcallen. Libre d'utilisation, de modification et de partage à des fins non commerciales selon la PolyForm Noncommercial License 1.0.0.", "Copyright 2026 hcallen. Darf für nichtkommerzielle Zwecke gemäß der PolyForm Noncommercial License 1.0.0 kostenlos genutzt, geändert und geteilt werden.", "Copyright 2026 hcallen. Livre para usar, modificar e compartilhar para fins não comerciais de acordo com a PolyForm Noncommercial License 1.0.0.", "Copyright 2026 hcallen. Si può usare, modificare e condividere gratuitamente per scopi non commerciali secondo la PolyForm Noncommercial License 1.0.0.");
        m("AndroidX and Media3, Guava, Kotlin and JSpecify (Apache 2.0), FFmpeg (LGPL 2.1) and Project Nayuki's QR Code generator (MIT).", "AndroidX y Media3, Guava, Kotlin y JSpecify (Apache 2.0), FFmpeg (LGPL 2.1) y QR Code generator de Project Nayuki (MIT).", "AndroidX et Media3, Guava, Kotlin et JSpecify (Apache 2.0), FFmpeg (LGPL 2.1) et QR Code generator de Project Nayuki (MIT).", "AndroidX und Media3, Guava, Kotlin und JSpecify (Apache 2.0), FFmpeg (LGPL 2.1) und QR Code generator von Project Nayuki (MIT).", "AndroidX e Media3, Guava, Kotlin e JSpecify (Apache 2.0), FFmpeg (LGPL 2.1) e QR Code generator do Project Nayuki (MIT).", "AndroidX e Media3, Guava, Kotlin e JSpecify (Apache 2.0), FFmpeg (LGPL 2.1) e QR Code generator di Project Nayuki (MIT).");
        m("radio-browser.info", "radio-browser.info", "radio-browser.info", "radio-browser.info", "radio-browser.info", "radio-browser.info"); // a name, the same in every language
        m("Privacy", "Privacidad", "Confidentialité", "Datenschutz", "Privacidade", "Privacy");
        m("No accounts, ads or tracking", "Sin cuentas, anuncios ni rastreo", "Ni compte, ni publicité, ni suivi", "Keine Konten, keine Werbung, kein Tracking", "Sem contas, anúncios nem rastreamento", "Niente account, pubblicità o tracciamento");
        m("WorldTV collects no data about you.", "WorldTV no recopila datos sobre ti.", "WorldTV ne collecte aucune donnée sur vous.", "WorldTV sammelt keine Daten über dich.", "O WorldTV não coleta dados sobre você.", "WorldTV non raccoglie dati su di te.");
        m("Kept on this TV", "Se guarda en este televisor", "Conservé sur cette TV", "Bleibt auf diesem Fernseher", "Fica nesta TV", "Resta su questa TV");
        m("Your settings, groups, own channels, Recent, stats and diagnostics stay here unless you back up, sync or download them.", "Tus ajustes, grupos, canales propios, recientes, estadísticas y diagnósticos se quedan aquí, salvo que los copies, sincronices o descargues.", "Vos paramètres, groupes, chaînes ajoutées, récents, statistiques et diagnostics restent ici, sauf si vous les sauvegardez, synchronisez ou téléchargez.", "Einstellungen, Gruppen, eigene Sender, Verlauf, Statistik und Diagnose bleiben hier, außer du sicherst, synchronisierst oder lädst sie herunter.", "Suas configurações, grupos, canais próprios, recentes, estatísticas e diagnósticos ficam aqui, a menos que você faça backup, sincronize ou baixe.", "Impostazioni, gruppi, i tuoi canali, recenti, statistiche e diagnostica restano qui, a meno che tu non ne faccia un backup, li sincronizzi o li scarichi.");
        m("%d hours", "%d horas", "%d heures", "%d Stunden", "%d horas", "%d ore");
        m("Download the guide ahead", "Descargar la guía por adelantado", "Télécharger le guide à l'avance", "Programm im Voraus laden", "Baixar o guia com antecedência", "Scarica la guida in anticipo");
        m("How far ahead the Guide lists programs though some channels publish less", "Con cuánta antelación muestra programas la Guía aunque algunos canales publican menos", "Jusqu'où le Guide affiche les programmes même si certaines chaînes en publient moins", "Wie weit im Voraus das Programm Sendungen anzeigt, auch wenn manche Sender weniger veröffentlichen", "Com quanta antecedência o Guia mostra programas embora alguns canais publiquem menos", "Con quanto anticipo la Guida elenca i programmi anche se alcuni canali ne pubblicano meno");
        m("Restore failed streams", "Recuperar transmisiones fallidas", "Rétablir les flux en échec", "Ausgefallene Streams zurückholen", "Recuperar transmissões com falha", "Recupera i flussi con errori");
        m("Restore", "Recuperar", "Rétablir", "Zurückholen", "Recuperar", "Recupera");
        m("Brings back channels and stations that were skipped or hidden because they failed", "Recupera los canales y emisoras saltados u ocultos por fallar", "Rétablit les chaînes et stations ignorées ou masquées après un échec", "Holt wegen eines Ausfalls übersprungene oder ausgeblendete Sender zurück", "Recupera os canais e estações pulados ou ocultos por falha", "Recupera i canali e le stazioni saltati o nascosti perché non funzionavano");
        m("No failed streams", "No hay transmisiones fallidas", "Aucun flux en échec", "Keine ausgefallenen Streams", "Nenhuma transmissão com falha", "Nessun flusso con errori");
        m("Failed streams restored", "Transmisiones fallidas recuperadas", "Flux en échec rétablis", "Ausgefallene Streams zurückgeholt", "Transmissões com falha recuperadas", "Flussi con errori recuperati");
        m("Guide", "Guía", "Guide", "Programm", "Guia", "Guida");
        m("Loading the guide…", "Cargando la guía…", "Chargement du guide…", "Programm wird geladen…", "Carregando o guia…", "Caricamento della guida…");
        m("Listings end", "Fin de la programación", "Fin des programmes", "Ende der Programmliste", "Fim da programação", "Fine del palinsesto");
        m("No channels with a guide right now.", "Ahora no hay canales con guía.", "Aucune chaîne avec programme pour le moment.", "Gerade keine Sender mit Programm.", "Nenhum canal com guia no momento.", "Nessun canale con guida al momento.");
        m("Program guide", "Guía de programación", "Guide des programmes", "Programm", "Guia de programação", "Guida ai programmi");
        m("WorldTV downloads listings from iptv-org, i.mjh.nz (on GitHub) and epg.kanya.io for the Guide and full-screen channel info.", "WorldTV descarga la programación de iptv-org, i.mjh.nz (en GitHub) y epg.kanya.io para la Guía y la información del canal en pantalla completa.", "WorldTV télécharge les programmes depuis iptv-org, i.mjh.nz (sur GitHub) et epg.kanya.io pour le Guide et les infos de la chaîne en plein écran.", "WorldTV lädt Programmdaten von iptv-org, i.mjh.nz (auf GitHub) und epg.kanya.io für das Programm und die Senderinfos im Vollbild.", "O WorldTV baixa a programação de iptv-org, i.mjh.nz (no GitHub) e epg.kanya.io para o Guia e as informações do canal em tela cheia.", "WorldTV scarica i palinsesti da iptv-org, i.mjh.nz (su GitHub) ed epg.kanya.io per la Guida e le informazioni del canale a schermo intero.");
        m("Over the internet", "Por internet", "Sur Internet", "Über das Internet", "Pela internet", "Su Internet");
        m("Channel lists come from iptv-org, Free-TV and Famelack (on GitHub) and radio-browser.info, which also receives your radio searches. Streams, logos and song artwork come from their own servers, program guides from GitHub and epg.kanya.io, updates from GitHub. Like any website, they can see your internet address.", "Las listas vienen de iptv-org, Free-TV y Famelack (en GitHub) y radio-browser.info, que también recibe tus búsquedas de radio. Las transmisiones, los logos y las portadas de las canciones vienen de sus propios servidores; las guías de programación, de GitHub y epg.kanya.io; las actualizaciones, de GitHub. Como cualquier web, pueden ver tu dirección de internet.", "Les listes viennent d'iptv-org, de Free-TV et de Famelack (sur GitHub) et de radio-browser.info, qui reçoit aussi vos recherches de radios. Les flux, les logos et les pochettes des chansons viennent de leurs propres serveurs, les guides des programmes de GitHub et d'epg.kanya.io, les mises à jour de GitHub. Comme tout site web, ils peuvent voir votre adresse Internet.", "Senderlisten kommen von iptv-org, Free-TV und Famelack (auf GitHub) und radio-browser.info, das auch deine Radiosuchen erhält. Streams, Logos und Song-Cover kommen von ihren eigenen Servern, Programmübersichten von GitHub und epg.kanya.io, Updates von GitHub. Wie jede Website können sie deine Internetadresse sehen.", "As listas vêm do iptv-org, do Free-TV e do Famelack (no GitHub) e do radio-browser.info, que também recebe suas pesquisas de rádio. Transmissões, logos e capas das músicas vêm dos próprios servidores; guias de programação, do GitHub e do epg.kanya.io; atualizações, do GitHub. Como qualquer site, eles podem ver seu endereço de internet.", "Gli elenchi vengono da iptv-org, Free-TV e Famelack (su GitHub) e da radio-browser.info, che riceve anche le tue ricerche radio. Flussi, loghi e copertine dei brani vengono dai rispettivi server, le guide TV da GitHub ed epg.kanya.io, gli aggiornamenti da GitHub. Come ogni sito, possono vedere il tuo indirizzo Internet.");
        m("On your home network", "En tu red doméstica", "Sur votre réseau domestique", "In deinem Heimnetz", "Na sua rede doméstica", "Sulla tua rete di casa");
        m("While WorldTV is open and the companion website is turned on, any device on this TV's network can use it: see this TV's name, model, Android version and home network address, see stats, view and delete diagnostics, change settings, add channels and download backups. If you require a code, only browsers where it was entered can.",
                "Mientras WorldTV está abierto y el sitio web complementario está activado, cualquier dispositivo de la red de este televisor puede usarlo: ver el nombre, el modelo, la versión de Android y la dirección en la red doméstica de este televisor, ver las estadísticas, ver y eliminar los diagnósticos, cambiar los ajustes, añadir canales y descargar copias de seguridad. Si exiges un código, solo pueden hacerlo los navegadores en los que se haya introducido.",
                "Quand WorldTV est ouvert et que le site web compagnon est activé, tout appareil du réseau de ce téléviseur peut l'utiliser : voir le nom, le modèle, la version d'Android et l'adresse sur le réseau domestique de ce téléviseur, voir les statistiques, consulter et supprimer les diagnostics, modifier les paramètres, ajouter des chaînes et télécharger des sauvegardes. Si vous exigez un code, seuls les navigateurs où il a été saisi le peuvent.",
                "Solange WorldTV offen und die Begleit-Website eingeschaltet ist, kann jedes Gerät im Netzwerk dieses Fernsehers sie nutzen: Name, Modell, Android-Version und Heimnetz-Adresse dieses Fernsehers sowie Statistiken ansehen, Diagnosen ansehen und löschen, Einstellungen ändern, Sender hinzufügen und Backups herunterladen. Verlangst du einen Code, können das nur Browser, in denen er eingegeben wurde.",
                "Enquanto o WorldTV está aberto e o site complementar está ativado, qualquer aparelho na rede desta TV pode usá-lo: ver o nome, o modelo, a versão do Android e o endereço na rede doméstica desta TV, ver as estatísticas, ver e excluir os diagnósticos, mudar as configurações, adicionar canais e baixar backups. Se você exigir um código, só os navegadores em que ele foi digitado podem.",
                "Quando WorldTV è aperto e il sito web associato è attivato, ogni dispositivo sulla rete di questa TV può usarlo: vedere nome, modello, versione di Android e indirizzo sulla rete di casa di questa TV, vedere le statistiche, vedere ed eliminare i dati di diagnostica, cambiare le impostazioni, aggiungere canali e scaricare i backup. Se richiedi un codice, possono farlo solo i browser in cui è stato inserito.");
        m("Other TVs with WorldTV at home can see this TV's name, model and number of groups. They get or replace its setup only after you select Allow on this TV.",
                "Otros televisores de casa con WorldTV pueden ver el nombre, el modelo y el número de grupos de este televisor. Solo reciben o reemplazan su configuración después de que selecciones Permitir en este televisor.",
                "Les autres téléviseurs de la maison avec WorldTV peuvent voir le nom, le modèle et le nombre de groupes de ce téléviseur. Ils ne reçoivent ou ne remplacent sa configuration qu'après que vous avez sélectionné Autoriser sur ce téléviseur.",
                "Andere Fernseher im Heimnetz mit WorldTV sehen Name, Modell und Anzahl der Gruppen dieses Fernsehers. Sie erhalten oder ersetzen seine Konfiguration erst, wenn du auf diesem Fernseher Zulassen auswählst.",
                "Outras TVs da casa com o WorldTV podem ver o nome, o modelo e o número de grupos desta TV. Elas só recebem ou substituem a configuração dela depois que você seleciona Permitir nesta TV.",
                "Le altre TV di casa con WorldTV possono vedere nome, modello e numero di gruppi di questa TV. Ne ricevono o sostituiscono la configurazione solo dopo che hai selezionato Consenti su questa TV.");
        m("WorldTV hosts no video or audio", "WorldTV no aloja vídeo ni audio", "WorldTV n'héberge ni vidéo ni audio", "WorldTV hostet weder Video noch Audio", "O WorldTV não hospeda vídeo nem áudio", "WorldTV non ospita video né audio");
        m("It only plays publicly listed streams.", "Solo reproduce transmisiones que figuran en listas públicas.", "Il lit seulement des flux publics.", "Es spielt nur öffentlich gelistete Streams.", "Só reproduz transmissões que constam em listas públicas.", "Riproduce solo flussi presenti in elenchi pubblici.");

        // ---- TV categories (iptv-org)
        m("Animation", "Animación", "Animation", "Animation", "Animação", "Animazione");
        m("Auto", "Motor", "Auto", "Auto", "Automóveis", "Motori");
        m("Business", "Negocios", "Économie", "Wirtschaft", "Negócios", "Economia");
        m("Classic", "Clásicos", "Classiques", "Klassiker", "Clássicos", "Classici");
        m("Comedy", "Comedia", "Comédie", "Comedy", "Comédia", "Commedia");
        m("Cooking", "Cocina", "Cuisine", "Kochen", "Culinária", "Cucina");
        m("Culture", "Cultura", "Culture", "Kultur", "Cultura", "Cultura");
        m("Documentary", "Documentales", "Documentaires", "Dokumentationen", "Documentários", "Documentari");
        m("Education", "Educación", "Éducation", "Bildung", "Educação", "Istruzione");
        m("Entertainment", "Entretenimiento", "Divertissement", "Unterhaltung", "Entretenimento", "Intrattenimento");
        m("Family", "Familia", "Famille", "Familie", "Família", "Famiglia");
        m("General", "Generalistas", "Généralistes", "Allgemein", "Variedades", "Generalisti");
        m("Interactive", "Interactivos", "Interactif", "Interaktiv", "Interativos", "Interattivi");
        m("Kids", "Infantil", "Jeunesse", "Kinder", "Infantil", "Bambini");
        m("Legislative", "Legislativo", "Parlementaire", "Parlament", "Legislativo", "Parlamento");
        m("Lifestyle", "Estilo de vida", "Art de vivre", "Lifestyle", "Estilo de vida", "Lifestyle");
        m("Movies", "Películas", "Films", "Filme", "Filmes", "Film");
        m("Music", "Música", "Musique", "Musik", "Música", "Musica");
        m("News", "Noticias", "Infos", "Nachrichten", "Notícias", "Notizie");
        m("Outdoor", "Aire libre", "Plein air", "Outdoor", "Ar livre", "All'aperto");
        m("Public", "Públicos", "Service public", "Öffentlich-rechtlich", "Públicos", "Servizio pubblico");
        m("Relax", "Relax", "Détente", "Entspannung", "Relaxar", "Relax");
        m("Religious", "Religión", "Religion", "Religion", "Religião", "Religione");
        m("Science", "Ciencia", "Sciences", "Wissenschaft", "Ciência", "Scienza");
        m("Series", "Series", "Séries", "Serien", "Séries", "Serie");
        m("Shop", "Compras", "Téléachat", "Shopping", "Compras", "Televendite");
        m("Sports", "Deportes", "Sport", "Sport", "Esportes", "Sport");
        m("Travel", "Viajes", "Voyage", "Reisen", "Viagem", "Viaggi");
        m("Weather", "El tiempo", "Météo", "Wetter", "Tempo", "Meteo");
        m("Woman", "Mujer", "Femmes", "Frauen", "Mulher", "Donna");

        // ---- Radio genres (News, Sports and Kids are shared with the TV categories above)
        m("Talk", "Tertulia", "Débats", "Talk", "Programas falados", "Talk");
        m("Pop", "Pop", "Pop", "Pop", "Pop", "Pop");
        m("Hits & top 40", "Éxitos y top 40", "Tubes et top 40", "Hits & Top 40", "Sucessos e top 40", "Successi e top 40");
        m("Rock", "Rock", "Rock", "Rock", "Rock", "Rock");
        m("Metal", "Metal", "Métal", "Metal", "Metal", "Metal");
        m("Country music", "Música country", "Country", "Country", "Música country", "Musica country");
        m("Oldies & classics", "Clásicos de siempre", "Rétro et classiques", "Oldies & Klassiker", "Antigas e clássicas", "Oldies e classici");
        m("80s", "Años 80", "Années 80", "80er", "Anos 80", "Anni 80");
        m("90s", "Años 90", "Années 90", "90er", "Anos 90", "Anni 90");
        m("Dance & electronic", "Dance y electrónica", "Dance et électro", "Dance & Elektro", "Dance e eletrônica", "Dance ed elettronica");
        m("Hip-hop & rap", "Hip-hop y rap", "Hip-hop et rap", "Hip-Hop & Rap", "Hip-hop e rap", "Hip-hop e rap");
        m("R&B & soul", "R&B y soul", "R&B et soul", "R&B & Soul", "R&B e soul", "R&B e soul");
        m("Jazz", "Jazz", "Jazz", "Jazz", "Jazz", "Jazz");
        m("Blues", "Blues", "Blues", "Blues", "Blues", "Blues");
        m("Classical", "Clásica", "Classique", "Klassik", "Clássica", "Classica");
        m("Latin", "Latina", "Latino", "Latin", "Latina", "Latina");
        m("Reggae", "Reggae", "Reggae", "Reggae", "Reggae", "Reggae");
        m("Christian & gospel", "Cristiana y gospel", "Chrétienne et gospel", "Christlich & Gospel", "Cristã e gospel", "Cristiana e gospel");
        m("Chill & lounge", "Chill y lounge", "Chill et lounge", "Chill & Lounge", "Chill e lounge", "Chill e lounge");
        m("World & folk", "Músicas del mundo y folk", "Musiques du monde et folk", "Weltmusik & Folk", "Música do mundo e folk", "World e folk");

        I18nAsia.load();
        I18nGreek.load();
    }

    private I18n() {
    }
}
