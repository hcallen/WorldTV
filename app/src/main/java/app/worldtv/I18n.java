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

    /** Translation columns: the European languages here, the Asian ones in {@link I18nAsia}. */
    private static final String[] COLUMNS = {"es", "fr", "de", "pt", "it", "zh", "ja", "ko", "hi", "vi", "th", "id", "el"};
    private static final Map<String, String[]> T = new HashMap<>();
    private static int col = -1; // -1 = English
    private static Locale locale = Locale.ENGLISH;
    private static Collator collator = collator(Locale.ENGLISH);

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
    }

    static Locale locale() {
        return locale;
    }

    static String t(String en) {
        if (col < 0) return en;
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

    static String upper(String en) {
        return t(en).toUpperCase(locale);
    }

    /** "1 channel" / "12 channels", "1 station" / "12 stations". */
    static String count(int n, boolean radio) {
        if (n == 1) return t(radio ? "1 station" : "1 channel");
        return f(radio ? "%d stations" : "%d channels", n);
    }

    // Android looks these up slowly; lists and searches ask for them again and again.
    private static final Map<String, String> COUNTRY_NAMES = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, String> ENGLISH_NAMES = new java.util.concurrent.ConcurrentHashMap<>();

    /** A country's name in the menu language, or the fallback when Android doesn't know the code. */
    static String country(String code, String fallback) {
        if (col < 0 || code == null || code.length() != 2) return fallback;
        String c = code.equalsIgnoreCase("UK") ? "GB" : code.toUpperCase(Locale.ROOT);
        String n = COUNTRY_NAMES.get(c);
        if (n == null) COUNTRY_NAMES.put(c, n = new Locale("", c).getDisplayCountry(locale));
        return n.isEmpty() || n.equalsIgnoreCase(c) ? fallback : n;
    }

    /** The English country name, so English searches keep working in any language. */
    static String countryEnglish(String code) {
        if (code == null || code.length() != 2) return "";
        String c = code.equalsIgnoreCase("UK") ? "GB" : code.toUpperCase(Locale.ROOT);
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
        String iso = code.equalsIgnoreCase("UK") ? "GB" : code.toUpperCase(Locale.ROOT);
        String abbr = query.replace(".", "").trim();
        if (abbr.isEmpty()) return false;
        if (iso.equalsIgnoreCase(abbr) || abbr.equals(ISO3.get(iso))) return true;
        String aliases = ALIASES.get(iso);
        if (aliases != null && aliases.contains(abbr)) return true;
        return Channel.norm(name).contains(query) || Channel.norm(countryEnglish(iso)).contains(query);
    }

    /** Leading symbols ("_DEEJAY", "- DJ", ".977") don't count, so names file under their first letter or digit. */
    private static final java.util.regex.Pattern LEADING_SYMBOLS = java.util.regex.Pattern.compile("^[^\\p{L}\\p{N}]+");
    /** Sort keys stay valid until the menu language changes; channels that are no longer listed drop out. */
    private static final Map<Channel, java.text.CollationKey> SORT_KEYS = new java.util.WeakHashMap<>();

    private static java.text.CollationKey sortKey(Channel c) {
        java.text.CollationKey k = SORT_KEYS.get(c);
        if (k == null) SORT_KEYS.put(c, k = collator.getCollationKey(LEADING_SYMBOLS.matcher(c.name).replaceFirst("")));
        return k;
    }

    /** Sorts channels by name in the menu language, using cached keys (fast for 10,000+ stations). */
    static synchronized void sortByName(java.util.List<Channel> list) {
        // A list already in order (the TV channels, a page of a list) is left as it is, without building anything.
        boolean sorted = true;
        for (int i = 1; i < list.size() && sorted; i++) sorted = sortKey(list.get(i - 1)).compareTo(sortKey(list.get(i))) <= 0;
        if (sorted) return;
        java.util.List<Object[]> keyed = new java.util.ArrayList<>(list.size());
        for (Channel c : list) keyed.add(new Object[]{sortKey(c), c});
        java.util.Collections.sort(keyed, (x, y) -> ((java.text.CollationKey) x[0]).compareTo((java.text.CollationKey) y[0]));
        for (int i = 0; i < list.size(); i++) list.set(i, (Channel) keyed.get(i)[1]);
    }

    /** The same order as {@link #sortByName}, one pair at a time (merging a new page into a sorted list). */
    static synchronized int compareNames(Channel a, Channel b) {
        return sortKey(a).compareTo(sortKey(b));
    }

    static synchronized int compare(String a, String b) {
        return collator.compare(a, b);
    }

    private static String[] row(String en) {
        String[] r = T.get(en);
        if (r == null) {
            T.put(en, r = new String[COLUMNS.length]);
            r[COLUMNS.length - 1] = en;
        }
        return r;
    }

    /** Spanish, French, German, Portuguese, Italian, Greek. */
    private static void m(String en, String es, String fr, String de, String pt, String it, String el) {
        String[] r = row(en);
        r[0] = es;
        r[1] = fr;
        r[2] = de;
        r[3] = pt;
        r[4] = it;
        r[12] = el;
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

    static {
        // ---- Menu and guide
        m("Radio", "Radio", "Radio", "Radio", "Rádio", "Radio", "Ραδιόφωνο");

        m("Favorites", "Favoritos", "Favoris", "Favoriten", "Favoritos", "Preferiti", "Αγαπημένα");

        m("Recent", "Recientes", "Récents", "Zuletzt gesehen", "Recentes", "Recenti", "Πρόσφατα");

        m("Recent is off.\nTurn it on in %s.", "Recientes está desactivado.\nActívalo en %s.", "Les récents sont désactivés.\nActivez-les dans %s.", "„Zuletzt“ ist aus.\nSchalte es unter %s ein.", "Recentes está desativado.\nAtive em %s.", "I recenti sono disattivati.\nAttivali in %s.", "Recent is off.\nTurn it on in %s.");
        m("Nothing here yet.\nChannels you watch show up here.", "Aún no hay nada.\nAquí aparecerán los canales que veas.", "Rien pour l'instant.\nLes chaînes que vous regardez apparaîtront ici.", "Noch nichts hier.\nHier erscheinen Sender, die du ansiehst.", "Nada aqui ainda.\nOs canais que você assistir aparecem aqui.", "Ancora niente.\nQui compariranno i canali che guardi.", "Nothing here yet.\nChannels you watch show up here.");
        m("Nothing here yet.\nStations you listen to show up here.", "Aún no hay nada.\nAquí aparecerán las emisoras que escuches.", "Rien pour l'instant.\nLes stations que vous écoutez apparaîtront ici.", "Noch nichts hier.\nHier erscheinen Sender, die du hörst.", "Nada aqui ainda.\nAs estações que você ouvir aparecem aqui.", "Ancora niente.\nQui compariranno le stazioni che ascolti.", "Nothing here yet.\nStations you listen to show up here.");
        m("Recently played", "Reproducidos recientemente", "Lus récemment", "Zuletzt gespielt", "Tocados recentemente", "Riprodotti di recente", "Παίχτηκαν πρόσφατα");

        m("How many to remember, for TV and for radio", "Cuántos recordar, para TV y para radio", "Combien en garder, pour la TV et pour la radio", "Wie viele gemerkt werden, je für TV und Radio", "Quantos lembrar, para TV e para rádio", "Quanti ricordarne, per TV e per radio", "How many to remember, for TV and for radio");
        m("Clear recently played", "Borrar reproducidos recientemente", "Effacer l'historique", "Verlauf löschen", "Limpar os recentes", "Cancella i recenti", "Εκκαθάριση προσφάτων");

        m("Removes %d recently played channels and stations", "Quita %d canales y emisoras recientes", "Retire %d chaînes et stations récentes", "Entfernt %d zuletzt gespielte Sender", "Remove %d canais e estações recentes", "Rimuove %d canali e stazioni recenti", "Removes %d recently played channels and stations");
        m("Nothing played yet", "Aún no se ha reproducido nada", "Rien n'a encore été lu", "Noch nichts abgespielt", "Nada tocado ainda", "Ancora niente riprodotto", "Nothing played yet");
        m("Clear recent searches", "Borrar búsquedas recientes", "Effacer les recherches récentes", "Letzte Suchen löschen", "Limpar pesquisas recentes", "Cancella le ricerche recenti", "Εκκαθάριση πρόσφατων αναζητήσεων");

        m("Removes %d recent TV and radio searches", "Quita %d búsquedas recientes de TV y radio", "Retire %d recherches récentes TV et radio", "Entfernt %d letzte TV- und Radiosuchen", "Remove %d pesquisas recentes de TV e rádio", "Rimuove %d ricerche recenti di TV e radio", "Removes %d recent TV and radio searches");
        m("No recent searches", "No hay búsquedas recientes", "Aucune recherche récente", "Keine letzten Suchen", "Nenhuma pesquisa recente", "Nessuna ricerca recente", "No recent searches");
        m("Recent searches cleared", "Búsquedas recientes borradas", "Recherches récentes effacées", "Letzte Suchen gelöscht", "Pesquisas recentes limpas", "Ricerche recenti cancellate", "Recent searches cleared");
        m("Clear all", "Borrar todo", "Tout effacer", "Alle löschen", "Limpar tudo", "Cancella tutto", "Εκκαθάριση όλων");

        m("Clear all recent searches?", "¿Borrar todas las búsquedas recientes?", "Effacer toutes les recherches récentes ?", "Alle letzten Suchen löschen?", "Limpar todas as pesquisas recentes?", "Cancellare tutte le ricerche recenti?", "Clear all recent searches?");
        m("Lists", "Listas", "Listes", "Listen", "Listas", "Elenchi", "Λίστες");

        m("What's shown", "Qué se muestra", "Ce qui s’affiche", "Was angezeigt wird", "O que aparece", "Cosa viene mostrato", "What's shown");
        m("Watching", "Al ver", "Visionnage", "Beim Ansehen", "Ao assistir", "Visione", "Παρακολούθηση");

        m("Changing channels", "Al cambiar de canal", "Changement de chaîne", "Beim Umschalten", "Ao mudar de canal", "Cambio canale", "Αλλαγή καναλιών");

        m("Channel lists", "Listas de canales", "Listes de chaînes", "Senderlisten", "Listas de canais", "Elenchi dei canali", "Λίστες καναλιών");

        m("Clear data", "Borrar datos", "Effacer les données", "Daten löschen", "Limpar dados", "Cancella dati", "Εκκαθάριση δεδομένων");

        m("Change station", "Cambiar emisora", "Changer de station", "Sender wechseln", "Mudar de estação", "Cambia stazione", "Αλλαγή σταθμού");

        m("All languages", "Todos los idiomas", "Toutes les langues", "Alle Sprachen", "Todos os idiomas", "Tutte le lingue", "Όλες οι γλώσσες");

        m("Same as the menus", "Igual que los menús", "Comme les menus", "Wie die Menüs", "Igual aos menus", "Come i menu", "Όπως τα μενού");

        m("Remove", "Quitar", "Retirer", "Entfernen", "Remover", "Rimuovi", "Αφαίρεση");

        m("Remove “%s” from recent searches?", "¿Quitar «%s» de las búsquedas recientes?", "Retirer « %s » des recherches récentes ?", "„%s“ aus den letzten Suchen entfernen?", "Remover “%s” das pesquisas recentes?", "Rimuovere “%s” dalle ricerche recenti?", "Remove “%s” from recent searches?");
        m("Recently played cleared", "Recientes borrados", "Historique effacé", "Verlauf gelöscht", "Recentes limpos", "Recenti cancellati", "Recently played cleared");
        m("Globe", "Globo", "Globe", "Globus", "Globo", "Globo", "Υδρόγειος");

        m("Popular worldwide", "Populares en el mundo", "Populaires dans le monde", "Weltweit beliebt", "Populares no mundo", "Popolari nel mondo", "Δημοφιλή παγκοσμίως");

        m("Settings", "Ajustes", "Paramètres", "Einstellungen", "Configurações", "Impostazioni", "Ρυθμίσεις");

        m("Refresh channel list", "Actualizar la lista de canales", "Actualiser la liste des chaînes", "Senderliste aktualisieren", "Atualizar a lista de canais", "Aggiorna l'elenco dei canali", "Ανανέωση λίστας καναλιών");

        m("Refresh stations", "Actualizar emisoras", "Actualiser les stations", "Sender aktualisieren", "Atualizar estações", "Aggiorna le stazioni", "Ανανέωση σταθμών");

        m("Other / unsorted", "Otros / sin clasificar", "Autres / non classés", "Sonstige / unsortiert", "Outros / sem classificação", "Altro / non classificati", "Άλλα / μη ταξινομημένα");

        m("Type a name…", "Escribe un nombre…", "Tapez un nom…", "Namen eingeben…", "Digite um nome…", "Scrivi un nome…", "Πληκτρολόγησε όνομα…");

        m("Nothing playing", "No se reproduce nada", "Rien en lecture", "Es läuft nichts", "Nada tocando", "Niente in riproduzione", "Δεν παίζει τίποτα");

        m("Pick a channel", "Elige un canal", "Choisissez une chaîne", "Wähle einen Sender", "Escolha um canal", "Scegli un canale", "Επίλεξε κανάλι");

        m("OK  ·  play in the preview", "OK  ·  reproducir en la vista previa", "OK  ·  lire dans l'aperçu", "OK  ·  in der Vorschau abspielen", "OK  ·  tocar na prévia", "OK  ·  riproduci nell'anteprima", "OK  ·  play in the preview");
        m("Hold ▲  ·  jump to the TV / Radio switch", "Mantén ▲  ·  ir al selector TV / Radio", "▲ maintenu  ·  aller au choix TV / Radio", "▲ halten  ·  zum TV-/Radio-Schalter", "Segure ▲  ·  ir ao seletor TV / Rádio", "Tieni premuto ▲  ·  vai al selettore TV / Radio", "Hold ▲  ·  jump to the TV / Radio switch");
        m("▶ / OK again  ·  watch full screen", "▶ / OK otra vez  ·  ver a pantalla completa", "▶ / OK encore  ·  regarder en plein écran", "▶ / Nochmal OK  ·  im Vollbild ansehen", "▶ / OK de novo  ·  assistir em tela cheia", "▶ / OK di nuovo  ·  guarda a schermo intero", "▶ / OK again  ·  watch full screen");
        m("◀  list", "◀  lista", "◀  liste", "◀  Liste", "◀  lista", "◀  elenco", "◀  list");
        m("Last 14 days", "Últimos 14 días", "14 derniers jours", "Letzte 14 Tage", "Últimos 14 dias", "Ultimi 14 giorni", "Τελευταίες 14 ημέρες");

        m("Habits", "Hábitos", "Habitudes", "Gewohnheiten", "Hábitos", "Abitudini", "Συνήθειες");

        m("Current streak", "Racha actual", "Série en cours", "Aktuelle Serie", "Sequência atual", "Serie attuale", "Τρέχουσα σειρά");

        m("Longest streak", "Racha más larga", "Plus longue série", "Längste Serie", "Maior sequência", "Serie più lunga", "Μεγαλύτερη σειρά");

        m("Daily average", "Promedio diario", "Moyenne par jour", "Tagesdurchschnitt", "Média diária", "Media giornaliera", "Ημερήσιος μέσος όρος");

        m("on days you tune in", "en los días que sintonizas", "les jours où vous regardez ou écoutez", "an Tagen, an denen du einschaltest", "nos dias em que você sintoniza", "nei giorni in cui ti sintonizzi", "on days you tune in");
        m("%d days", "%d días", "%d jours", "%d Tage", "%d dias", "%d giorni", "%d days");
        m("1 day", "1 día", "1 jour", "1 Tag", "1 dia", "1 giorno", "1 ημέρα");

        m("TV and radio", "TV y radio", "TV et radio", "TV und Radio", "TV e rádio", "TV e radio", "TV και ραδιόφωνο");

        m("TV", "TV", "TV", "TV", "TV", "TV", "TV");

        m("Countries explored", "Países explorados", "Pays explorés", "Entdeckte Länder", "Países explorados", "Paesi esplorati", "Εξερευνημένες χώρες");

        m("OK to see them on the globe", "OK para verlos en el globo", "OK pour les voir sur le globe", "OK, um sie auf dem Globus zu sehen", "OK para vê-los no globo", "OK per vederli sul globo", "OK to see them on the globe");
        m("Your %d in WorldTV", "Tu %d en WorldTV", "Votre %d sur WorldTV", "Dein %d mit WorldTV", "Seu %d no WorldTV", "Il tuo %d su WorldTV", "Your %d in WorldTV");
        m("Time tuned in", "Tiempo sintonizado", "Temps passé", "Eingeschaltete Zeit", "Tempo sintonizado", "Tempo di visione e ascolto", "Χρόνος παρακολούθησης");

        m("Days you tuned in", "Días que sintonizaste", "Jours d'écoute", "Tage mit WorldTV", "Dias em que você sintonizou", "Giorni di visione e ascolto", "Ημέρες παρακολούθησης");

        m("Month by month", "Mes a mes", "Mois par mois", "Monat für Monat", "Mês a mês", "Mese per mese", "Μήνας με μήνα");

        m("Busiest month", "Mes más activo", "Mois le plus actif", "Aktivster Monat", "Mês mais ativo", "Mese più attivo", "Πιο ενεργός μήνας");

        m("Busiest day", "Día más activo", "Jour le plus actif", "Aktivster Tag", "Dia mais ativo", "Giorno più attivo", "Πιο ενεργή ημέρα");

        m("Streams that failed most", "Transmisiones que más fallaron", "Flux qui ont le plus échoué", "Am häufigsten ausgefallen", "Transmissões que mais falharam", "Flussi che hanno fallito di più", "Streams that failed most");
        m("Failed %d of %d tries", "Falló %d de %d intentos", "Échec %d fois sur %d", "%d von %d Versuchen fehlgeschlagen", "Falhou %d de %d tentativas", "Fallito %d volte su %d", "Failed %d of %d tries");
        m("OK on a channel or station plays it", "OK en un canal o emisora lo reproduce", "OK sur une chaîne ou une station la lance", "OK auf einem Sender startet ihn", "OK num canal ou estação reproduz", "OK su un canale o una stazione lo avvia", "OK on a channel or station plays it");
        m("BACK to return to Stats", "ATRÁS para volver a Estadísticas", "RETOUR pour revenir aux statistiques", "ZURÜCK zur Statistik", "VOLTAR para regressar às estatísticas", "INDIETRO per tornare alle statistiche", "BACK to return to Stats");
        m("Countries you've tuned in to", "Países que has sintonizado", "Pays que vous avez explorés", "Länder, die du entdeckt hast", "Países que você sintonizou", "Paesi che hai esplorato", "Countries you've tuned in to");
        m("Hide streams that failed", "Ocultar transmisiones que fallaron", "Masquer les flux en échec", "Ausgefallene Streams ausblenden", "Ocultar transmissões que falharam", "Nascondi i flussi non funzionanti", "Hide streams that failed");
        m("Channels and stations that didn't play the last time; they're tried again after a week", "Canales y emisoras que no funcionaron la última vez; se vuelven a probar al cabo de una semana", "Chaînes et stations qui n'ont pas fonctionné la dernière fois ; elles sont réessayées au bout d'une semaine", "Sender, die beim letzten Mal nicht liefen; sie werden nach einer Woche wieder versucht", "Canais e estações que não funcionaram da última vez; voltam a ser testados após uma semana", "Canali e stazioni che l'ultima volta non hanno funzionato; vengono riprovati dopo una settimana", "Channels and stations that didn't play the last time; they're tried again after a week");
        m("That channel isn't working. Trying another…", "Ese canal no funciona. Probando otro…", "Cette chaîne ne fonctionne pas. Essai d'une autre…", "Dieser Sender funktioniert nicht. Ich versuche einen anderen…", "Esse canal não está funcionando. Tentando outro…", "Questo canale non funziona. Ne provo un altro…", "That channel isn't working. Trying another…");
        m("That station isn't working. Trying another…", "Esa emisora no funciona. Probando otra…", "Cette station ne fonctionne pas. Essai d'une autre…", "Dieser Sender funktioniert nicht. Ich versuche einen anderen…", "Essa estação não está funcionando. Tentando outra…", "Questa stazione non funziona. Ne provo un'altra…", "That station isn't working. Trying another…");
        m("All countries", "Todos los países", "Tous les pays", "Alle Länder", "Todos os países", "Tutti i paesi", "Όλες οι χώρες");

        m("Any", "Cualquiera", "Toutes", "Alle", "Qualquer", "Qualsiasi", "Οποιοδήποτε");

        m("◀ ▶ / hold ▲ ▼  jump by letter", "◀ ▶ / mantén ▲ ▼  saltar por letra", "◀ ▶ / ▲ ▼ maintenu  sauter par lettre", "◀ ▶ / ▲ ▼ halten  nach Buchstaben springen", "◀ ▶ / segure ▲ ▼  pular por letra", "◀ ▶ / tieni premuto ▲ ▼  salta per lettera", "◀ ▶ / hold ▲ ▼  jump by letter");
        m("OK  select  ·  BACK  cancel", "OK  elegir  ·  ATRÁS  cancelar", "OK  choisir  ·  RETOUR  annuler", "OK  wählen  ·  ZURÜCK  abbrechen", "OK  escolher  ·  VOLTAR  cancelar", "OK  scegli  ·  INDIETRO  annulla", "OK  select  ·  BACK  cancel");
        m("Broadcast language", "Idioma de emisión", "Langue de diffusion", "Sendesprache", "Idioma de transmissão", "Lingua di trasmissione", "Γλώσσα μετάδοσης");

        m("Skip broken channels while surfing", "Saltar canales caídos al hacer zapping", "Ignorer les chaînes en panne en zappant", "Defekte Sender beim Zappen überspringen", "Pular canais fora do ar ao mudar", "Salta i canali non funzionanti facendo zapping", "Skip broken channels while surfing");
        m("When changing channels with ▲ / ▼, automatically try the next one if a stream fails", "Al cambiar de canal con ▲ / ▼, prueba el siguiente si falla la transmisión", "En changeant de chaîne avec ▲ / ▼, passe automatiquement à la suivante si un flux échoue", "Beim Senderwechsel mit ▲ / ▼ automatisch den nächsten versuchen, wenn ein Stream ausfällt", "Ao mudar de canal com ▲ / ▼, tenta o próximo automaticamente se falhar", "Cambiando canale con ▲ / ▼, prova automaticamente il successivo se un flusso fallisce", "When changing channels with ▲ / ▼, automatically try the next one if a stream fails");
        m("That channel isn't working. Skipping to next…", "Ese canal no funciona. Saltando al siguiente…", "Cette chaîne ne fonctionne pas. Passage à la suivante…", "Dieser Sender funktioniert nicht. Springe zum nächsten…", "Esse canal não está funcionando. Pulando para o próximo…", "Questo canale non funziona. Passo al successivo…", "That channel isn't working. Skipping to next…");
        m("That station isn't working. Skipping to next…", "Esa emisora no funciona. Saltando a la siguiente…", "Cette station ne fonctionne pas. Passage à la suivante…", "Dieser Sender funktioniert nicht. Springe zum nächsten…", "Essa estação não está funcionando. Pulando para a próxima…", "Questa stazione non funziona. Passo alla successiva…", "That station isn't working. Skipping to next…");
        m("Sleep timer", "Temporizador de apagado", "Minuterie de veille", "Sleep-Timer", "Temporizador", "Timer di spegnimento", "Χρονοδιακόπτης ύπνου");

        m("Automatically stop playback after a set time", "Detiene la reproducción automáticamente pasado un tiempo", "Arrête automatiquement la lecture après un délai défini", "Stoppt die Wiedergabe automatisch nach einer festgelegten Zeit", "Para a reprodução automaticamente após um tempo definido", "Interrompe automaticamente la riproduzione dopo un tempo impostato", "Automatically stop playback after a set time");
        m("%d min left", "Quedan %d min", "%d min restantes", "Noch %d Min.", "Faltam %d min", "%d min rimasti", "%d min left");
        m("Sleep timer off", "Temporizador desactivado", "Minuterie désactivée", "Sleep-Timer aus", "Temporizador desativado", "Timer disattivato", "Χρονοδιακόπτης ανενεργός");

        m("Sleep timer: %d min", "Temporizador: %d min", "Minuterie : %d min", "Sleep-Timer: %d Min.", "Temporizador: %d min", "Timer: %d min", "Sleep timer: %d min");
        m("Sleep timer: stopping in 1 minute", "Temporizador: se detendrá en 1 minuto", "Minuterie : arrêt dans 1 minute", "Sleep-Timer: Stopp in 1 Minute", "Temporizador: parando em 1 minuto", "Timer: arresto tra 1 minuto", "Sleep timer: stopping in 1 minute");
        m("Sleep timer ended  ·  press ▶ to resume", "Temporizador terminado  ·  pulsa ▶ para reanudar", "Minuterie terminée  ·  appuyez sur ▶ pour reprendre", "Sleep-Timer abgelaufen  ·  ▶ zum Fortsetzen", "Temporizador encerrado  ·  pressione ▶ para continuar", "Timer terminato  ·  premi ▶ per riprendere", "Sleep timer ended  ·  press ▶ to resume");
        m("OK  choose  ·  ◀ or BACK  go back", "OK  elegir  ·  ◀ o ATRÁS  volver", "OK  choisir  ·  ◀ ou RETOUR  revenir", "OK  wählen  ·  ◀ oder ZURÜCK  zurückgehen", "OK  escolher  ·  ◀ ou VOLTAR  voltar", "OK  scegli  ·  ◀ o INDIETRO  torna", "OK  choose  ·  ◀ or BACK  go back");
        m("Previous channel", "Canal anterior", "Chaîne précédente", "Vorheriger Sender", "Canal anterior", "Canale precedente", "Προηγούμενο κανάλι");

        m("Previous station", "Emisora anterior", "Station précédente", "Vorheriger Sender", "Estação anterior", "Stazione precedente", "Προηγούμενος σταθμός");

        m("No previous station yet", "Aún no hay emisora anterior", "Aucune station précédente", "Noch kein vorheriger Sender", "Nenhuma estação anterior ainda", "Nessuna stazione precedente", "No previous station yet");
        m("No previous channel yet", "Aún no hay canal anterior", "Aucune chaîne précédente", "Noch kein vorheriger Sender", "Nenhum canal anterior ainda", "Nessun canale precedente", "No previous channel yet");
        m("OK  ·  play something from this list", "OK  ·  reproducir algo de esta lista", "OK  ·  lire au hasard dans cette liste", "OK  ·  etwas aus dieser Liste abspielen", "OK  ·  reproduzir algo desta lista", "OK  ·  riproduci qualcosa da questo elenco", "OK  ·  play something from this list");
        m("◀ ▶  ·  other lists", "◀ ▶  ·  otras listas", "◀ ▶  ·  autres listes", "◀ ▶  ·  andere Listen", "◀ ▶  ·  outras listas", "◀ ▶  ·  altri elenchi", "◀ ▶  ·  other lists");
        m("Groups", "Grupos", "Groupes", "Gruppen", "Grupos", "Gruppi", "Ομάδες");

        m("New group", "Nuevo grupo", "Nouveau groupe", "Neue Gruppe", "Novo grupo", "Nuovo gruppo", "Νέα ομάδα");

        m("Group name", "Nombre del grupo", "Nom du groupe", "Name der Gruppe", "Nome do grupo", "Nome del gruppo", "Όνομα ομάδας");

        m("Open in multi-view", "Abrir en multivista", "Ouvrir en multi-vue", "In Multi-View öffnen", "Abrir em multitela", "Apri in multi-view", "Άνοιγμα σε πολλαπλή προβολή");

        m("Edit", "Editar", "Modifier", "Bearbeiten", "Editar", "Modifica", "Επεξεργασία");

        m("Rename", "Cambiar nombre", "Renommer", "Umbenennen", "Renomear", "Rinomina", "Μετονομασία");

        m("Delete", "Eliminar", "Supprimer", "Löschen", "Excluir", "Elimina", "Διαγραφή");

        m("Delete the group “%s”?", "¿Eliminar el grupo «%s»?", "Supprimer le groupe « %s » ?", "Gruppe „%s“ löschen?", "Excluir o grupo “%s”?", "Eliminare il gruppo “%s”?", "Delete the group “%s”?");
        m("A group with this name already exists", "Ya existe un grupo con este nombre", "Un groupe porte déjà ce nom", "Eine Gruppe mit diesem Namen gibt es schon", "Já existe um grupo com esse nome", "Esiste già un gruppo con questo nome", "A group with this name already exists");
        m("Added to %s", "Añadido a %s", "Ajouté à %s", "Zu %s hinzugefügt", "Adicionado a %s", "Aggiunto a %s", "Added to %s");
        m("Removed from %s", "Quitado de %s", "Retiré de %s", "Aus %s entfernt", "Removido de %s", "Tolto da %s", "Removed from %s");
        m("Not in a group", "En ningún grupo", "Dans aucun groupe", "In keiner Gruppe", "Em nenhum grupo", "In nessun gruppo", "Δεν ανήκει σε ομάδα");

        m("No groups yet.\nHold OK on a channel to add it to one.", "Aún no hay grupos.\nMantén OK en un canal para añadirlo a uno.", "Pas encore de groupes.\nMaintenez OK sur une chaîne pour l'ajouter à un groupe.", "Noch keine Gruppen.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Nenhum grupo ainda.\nSegure OK em um canal para adicioná-lo a um.", "Ancora nessun gruppo.\nTieni premuto OK su un canale per aggiungerlo.", "Δεν υπάρχουν ακόμη ομάδες.\nΚράτησε πατημένο το ΟΚ σε ένα κανάλι για να το προσθέσεις.");

        m("No groups yet.\nHold OK on a station to add it to one.", "Aún no hay grupos.\nMantén OK en una emisora para añadirla a uno.", "Pas encore de groupes.\nMaintenez OK sur une station pour l'ajouter à un groupe.", "Noch keine Gruppen.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Nenhum grupo ainda.\nSegure OK em uma estação para adicioná-la a um.", "Ancora nessun gruppo.\nTieni premuto OK su una stazione per aggiungerla.", "No groups yet.\nHold OK on a station to add it to one.");
        m("This group is empty.\nHold OK on a channel to add it to a group.", "Este grupo está vacío.\nMantén OK en un canal para añadirlo a un grupo.", "Ce groupe est vide.\nMaintenez OK sur une chaîne pour l'ajouter à un groupe.", "Diese Gruppe ist leer.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Este grupo está vazio.\nSegure OK em um canal para adicioná-lo a um grupo.", "Questo gruppo è vuoto.\nTieni premuto OK su un canale per aggiungerlo a un gruppo.", "This group is empty.\nHold OK on a channel to add it to a group.");
        m("This group is empty.\nHold OK on a station to add it to a group.", "Este grupo está vacío.\nMantén OK en una emisora para añadirla a un grupo.", "Ce groupe est vide.\nMaintenez OK sur une station pour l'ajouter à un groupe.", "Diese Gruppe ist leer.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Este grupo está vazio.\nSegure OK em uma estação para adicioná-la a um grupo.", "Questo gruppo è vuoto.\nTieni premuto OK su una stazione per aggiungerla a un gruppo.", "This group is empty.\nHold OK on a station to add it to a group.");
        m("Hold OK  ·  add to or remove from a group", "Mantén OK  ·  añadir a un grupo o quitar de él", "OK maintenu  ·  ajouter à un groupe ou l'en retirer", "OK halten  ·  zu einer Gruppe hinzufügen oder entfernen", "Segure OK  ·  adicionar a um grupo ou remover dele", "Tieni premuto OK  ·  aggiungi a un gruppo o rimuovi", "Hold OK  ·  add to or remove from a group");
        m("Delete all groups", "Eliminar todos los grupos", "Supprimer tous les groupes", "Alle Gruppen löschen", "Excluir todos os grupos", "Elimina tutti i gruppi", "Delete all groups");
        m("No groups", "No hay grupos", "Aucun groupe", "Keine Gruppen", "Nenhum grupo", "Nessun gruppo", "No groups");
        m("All groups deleted", "Grupos eliminados", "Groupes supprimés", "Alle Gruppen gelöscht", "Grupos excluídos", "Gruppi eliminati", "All groups deleted");
        m("The first %d of %d channels", "Los primeros %d de %d canales", "Les %d premières chaînes sur %d", "Die ersten %d von %d Sendern", "Os primeiros %d de %d canais", "I primi %d di %d canali", "The first %d of %d channels");
        m("Time, busiest month, top channels and more", "Tiempo, mes más activo, canales más vistos y más", "Temps, mois le plus actif, chaînes les plus vues et plus", "Zeit, aktivster Monat, meistgesehene Sender und mehr", "Tempo, mês mais ativo, canais mais vistos e mais", "Tempo, mese più attivo, canali più visti e altro", "Time, busiest month, top channels and more");
        m("didn't work last time", "no funcionó la última vez", "n'a pas marché la dernière fois", "ging beim letzten Mal nicht", "não funcionou da última vez", "l'ultima volta non ha funzionato", "didn't work last time");
        m("Switch stream", "Cambiar de emisión", "Changer de flux", "Stream wechseln", "Trocar transmissão", "Cambia flusso", "Switch stream");
        m("%d streams. They can show different programs.", "%d emisiones. Pueden emitir programas distintos.", "%d flux. Ils peuvent diffuser des programmes différents.", "%d Streams. Sie können verschiedene Programme zeigen.", "%d transmissões. Elas podem exibir programas diferentes.", "%d flussi. Possono trasmettere programmi diversi.", "%d streams. They can show different programs.");
        m("Audio track", "Pista de audio", "Piste audio", "Tonspur", "Faixa de áudio", "Traccia audio", "Audio track");
        m("Track %d", "Pista %d", "Piste %d", "Spur %d", "Faixa %d", "Traccia %d", "Track %d");
        m("Watch up to 4 channels at once", "Ver hasta 4 canales a la vez", "Regarder jusqu'à 4 chaînes à la fois", "Bis zu 4 Sender gleichzeitig ansehen", "Assistir a até 4 canais ao mesmo tempo", "Guarda fino a 4 canali contemporaneamente", "Watch up to 4 channels at once");
        m("◀ ▲ ▼ ▶  pick stream", "◀ ▲ ▼ ▶  elegir pantalla", "◀ ▲ ▼ ▶  choisir un flux", "◀ ▲ ▼ ▶  Stream wählen", "◀ ▲ ▼ ▶  escolher tela", "◀ ▲ ▼ ▶  scegli schermo", "◀ ▲ ▼ ▶  pick stream");
        m("Layout", "Diseño", "Disposition", "Layout", "Layout", "Disposizione", "Layout");
        m("Grid", "Cuadrícula", "Grille", "Raster", "Grade", "Griglia", "Grid");
        m("Focus", "Enfoque", "Focus", "Fokus", "Foco", "Primo piano", "Focus");
        m("Put in main view", "Ampliar este canal", "Afficher en grand", "Als Hauptbild zeigen", "Exibir em destaque", "Mostra in primo piano", "Put in main view");
        m("Add stream", "Añadir canal", "Ajouter un flux", "Stream hinzufügen", "Adicionar canal", "Aggiungi canale", "Add stream");
        m("%d of %d streams", "%d de %d canales", "%d sur %d flux", "%d von %d Streams", "%d de %d canais", "%d di %d canali", "%d of %d streams");
        m("Remove this stream", "Quitar este canal", "Retirer ce flux", "Diesen Stream entfernen", "Remover este canal", "Rimuovi questo canale", "Remove this stream");
        m("%d streams", "%d emisiones", "%d flux", "%d Streams", "%d transmissões", "%d flussi", "%d streams");
        m("No more channels available", "No hay más canales disponibles", "Plus aucune chaîne disponible", "Keine weiteren Sender verfügbar", "Não há mais canais disponíveis", "Nessun altro canale disponibile", "No more channels available");
        m("Change channel", "Cambiar canal", "Changer de chaîne", "Kanal wechseln", "Trocar canal", "Cambia canale", "Change channel");
        m("OK  change stream", "OK  cambiar canal", "OK  changer de flux", "OK  Stream wechseln", "OK  trocar canal", "OK  cambia canale", "OK  change stream");
        m("OK or BACK  close", "OK o ATRÁS  cerrar", "OK ou RETOUR  fermer", "OK oder ZURÜCK  schließen", "OK ou VOLTAR  fechar", "OK o INDIETRO  chiudi", "OK or BACK  close");
        m("Hold OK  options", "Mantén OK  opciones", "OK maintenu  options", "OK halten  Optionen", "Segure OK  opções", "Tieni OK  opzioni", "Hold OK  options");
        m("◀ ▶  switch tab  ·  OK  select  ·  BACK  go back", "◀ ▶  pestañas  ·  OK  elegir  ·  ATRÁS  volver", "◀ ▶  onglets  ·  OK  choisir  ·  RETOUR  revenir", "◀ ▶  Reiter  ·  OK  wählen  ·  ZURÜCK  zurückgehen", "◀ ▶  abas  ·  OK  escolher  ·  VOLTAR  voltar", "◀ ▶  schede  ·  OK  scegli  ·  INDIETRO  torna", "◀ ▶  switch tab  ·  OK  select  ·  BACK  go back");
        m("Random", "Al azar", "Au hasard", "Zufall", "Aleatório", "A caso", "Random");
        m("BACK  exit multi-view", "ATRÁS  salir", "RETOUR  quitter", "ZURÜCK  beenden", "VOLTAR  sair", "INDIETRO  esci", "BACK  exit multi-view");
        m("Companion website", "Sitio web complementario", "Site web compagnon", "Begleit-Website", "Site complementar", "Sito web associato", "Companion website");
        m("Change settings, add channels, back up and more with a phone or computer", "Cambia ajustes, añade canales, haz copias y más con un teléfono u ordenador", "Réglages, ajout de chaînes, sauvegardes et plus depuis un téléphone ou un ordinateur", "Einstellungen, eigene Sender, Backups und mehr per Handy oder Computer", "Mude configurações, adicione canais, faça backup e mais com um celular ou computador", "Impostazioni, canali, backup e altro da telefono o computer", "Change settings, add channels, back up and more with a phone or computer");
        m("From a phone or computer on your home network", "Desde un móvil u ordenador de tu red doméstica", "Depuis un téléphone ou un ordinateur de votre réseau domestique", "Von einem Handy oder Computer im Heimnetz", "De um celular ou computador da sua rede doméstica", "Da un telefono o computer della rete di casa", "From a phone or computer on your home network");
        m("Not connected to a network", "Sin conexión a la red", "Non connecté à un réseau", "Nicht mit einem Netzwerk verbunden", "Não conectado a uma rede", "Non connesso a una rete", "Not connected to a network");
        m("Sync with another TV", "Sincronizar con otro televisor", "Synchroniser avec une autre TV", "Mit anderem Fernseher synchronisieren", "Sincronizar com outra TV", "Sincronizza con un'altra TV", "Sync with another TV");
        m("Copy your setup to or from another TV on your home network", "Copia tu configuración a otro televisor de tu red doméstica, o desde él", "Copiez votre configuration vers ou depuis une autre TV de votre réseau domestique", "Deine Einrichtung auf einen anderen Fernseher im Heimnetz kopieren oder von dort holen", "Copie sua configuração para outra TV da rede doméstica, ou dela", "Copia la configurazione verso o da un'altra TV della rete di casa", "Copy your setup to or from another TV on your home network");
        m("Looking for other TVs…", "Buscando otros televisores…", "Recherche d'autres TV…", "Suche nach anderen Fernsehern…", "Procurando outras TVs…", "Ricerca di altre TV…", "Looking for other TVs…");
        m("No other TVs found", "No se encontraron otros televisores", "Aucune autre TV trouvée", "Keine anderen Fernseher gefunden", "Nenhuma outra TV encontrada", "Nessun'altra TV trovata", "No other TVs found");
        m("Open WorldTV on the other TV on your home network.", "Abre WorldTV en el otro televisor de tu red doméstica.", "Ouvrez WorldTV sur l'autre TV de votre réseau domestique.", "Öffne WorldTV auf dem anderen Fernseher im Heimnetz.", "Abra o WorldTV na outra TV da sua rede doméstica.", "Apri WorldTV sull'altra TV della rete di casa.", "Open WorldTV on the other TV on your home network.");
        m("Scan again", "Buscar de nuevo", "Rechercher à nouveau", "Erneut suchen", "Procurar de novo", "Cerca di nuovo", "Scan again");
        m("Copy from %s to this TV", "Copiar de %s a este televisor", "Copier de %s vers cette TV", "Von %s auf diesen Fernseher kopieren", "Copiar de %s para esta TV", "Copia da %s a questa TV", "Copy from %s to this TV");
        m("Send this TV's setup to %s", "Enviar la configuración de este televisor a %s", "Envoyer la configuration de cette TV à %s", "Einrichtung dieses Fernsehers an %s senden", "Enviar a configuração desta TV para %s", "Invia la configurazione di questa TV a %s", "Send this TV's setup to %s");
        m("The TV that receives it gets the other one's settings, groups, own channels, Recent and stats in place of its own.", "El televisor que la recibe cambia sus ajustes, grupos, canales propios, recientes y estadísticas por los del otro.", "La TV qui reçoit remplace ses réglages, groupes, chaînes perso, récents et statistiques par ceux de l'autre.", "Beim Empfänger werden Einstellungen, Gruppen, eigene Sender, Zuletzt gesehen und Statistik durch die des anderen ersetzt.", "A TV que recebe troca suas configurações, grupos, canais próprios, recentes e estatísticas pelos da outra.", "La TV che riceve sostituisce impostazioni, gruppi, canali propri, recenti e statistiche con quelli dell'altra.", "The TV that receives it gets the other one's settings, groups, own channels, Recent and stats in place of its own.");
        m("Waiting for %s…", "Esperando a %s…", "En attente de %s…", "Warten auf %s…", "Aguardando %s…", "In attesa di %s…", "Waiting for %s…");
        m("Choose Allow on that TV.", "Elige Permitir en ese televisor.", "Choisissez Autoriser sur cette TV-là.", "Wähle dort Zulassen.", "Escolha Permitir naquela TV.", "Scegli Consenti su quella TV.", "Choose Allow on that TV.");
        m("Replace this TV's setup with the one from %s?", "¿Cambiar la configuración de este televisor por la de %s?", "Remplacer la configuration de cette TV par celle de %s ?", "Einrichtung dieses Fernsehers durch die von %s ersetzen?", "Trocar a configuração desta TV pela de %s?", "Sostituire la configurazione di questa TV con quella di %s?", "Replace this TV's setup with the one from %s?");
        m("Copy this TV's setup to %s?", "¿Copiar la configuración de este televisor a %s?", "Copier la configuration de cette TV vers %s ?", "Einrichtung dieses Fernsehers auf %s kopieren?", "Copiar a configuração desta TV para %s?", "Copiare la configurazione di questa TV su %s?", "Copy this TV's setup to %s?");
        m("This TV's settings, groups, own channels, Recent and stats are replaced.", "Se reemplazan los ajustes, grupos, canales propios, recientes y estadísticas de este televisor.", "Les réglages, groupes, chaînes perso, récents et statistiques de cette TV sont remplacés.", "Einstellungen, Gruppen, eigene Sender, Zuletzt gesehen und Statistik dieses Fernsehers werden ersetzt.", "As configurações, grupos, canais próprios, recentes e estatísticas desta TV são substituídos.", "Impostazioni, gruppi, canali propri, recenti e statistiche di questa TV vengono sostituiti.", "This TV's settings, groups, own channels, Recent and stats are replaced.");
        m("Its settings, groups, own channels, Recent and stats are sent. Nothing changes on this TV.", "Se envían sus ajustes, grupos, canales propios, recientes y estadísticas. Nada cambia en este televisor.", "Ses réglages, groupes, chaînes perso, récents et statistiques sont envoyés. Rien ne change sur cette TV.", "Einstellungen, Gruppen, eigene Sender, Zuletzt gesehen und Statistik werden gesendet. An diesem Fernseher ändert sich nichts.", "São enviados as configurações, grupos, canais próprios, recentes e estatísticas. Nada muda nesta TV.", "Vengono inviati impostazioni, gruppi, canali propri, recenti e statistiche. Su questa TV non cambia nulla.", "Its settings, groups, own channels, Recent and stats are sent. Nothing changes on this TV.");
        m("Allow", "Permitir", "Autoriser", "Zulassen", "Permitir", "Consenti", "Allow");
        m("Decline", "Rechazar", "Refuser", "Ablehnen", "Recusar", "Rifiuta", "Decline");
        m("Synced with %s", "Sincronizado con %s", "Synchronisé avec %s", "Mit %s synchronisiert", "Sincronizado com %s", "Sincronizzato con %s", "Synced with %s");
        m("%s declined", "%s lo rechazó", "%s a refusé", "%s hat abgelehnt", "%s recusou", "%s ha rifiutato", "%s declined");
        m("No answer from %s", "%s no respondió", "Pas de réponse de %s", "Keine Antwort von %s", "Sem resposta de %s", "Nessuna risposta da %s", "No answer from %s");
        m("%s is busy. Try again in a minute.", "%s está ocupado. Inténtalo en un minuto.", "%s est occupée. Réessayez dans une minute.", "%s ist beschäftigt. Versuche es in einer Minute erneut.", "%s está ocupada. Tente de novo em um minuto.", "%s è occupata. Riprova tra un minuto.", "%s is busy. Try again in a minute.");
        m("Couldn't sync with %s", "No se pudo sincronizar con %s", "Impossible de synchroniser avec %s", "Synchronisierung mit %s fehlgeschlagen", "Não foi possível sincronizar com %s", "Impossibile sincronizzare con %s", "Couldn't sync with %s");
        m("Open this address in a web browser. It works whenever WorldTV is open on this TV:", "Abre esta dirección en un navegador. Funciona siempre que WorldTV esté abierto en este televisor:", "Ouvrez cette adresse dans un navigateur. Elle fonctionne dès que WorldTV est ouvert sur ce téléviseur :", "Öffne diese Adresse im Browser. Sie funktioniert, sobald WorldTV auf diesem Fernseher offen ist:", "Abra este endereço em um navegador. Ele funciona sempre que o WorldTV estiver aberto nesta TV:", "Apri questo indirizzo in un browser. Funziona ogni volta che WorldTV è aperto su questa TV:", "Open this address in a web browser. It works whenever WorldTV is open on this TV:");
        m("Close", "Cerrar", "Fermer", "Schließen", "Fechar", "Chiudi", "Κλείσιμο");

        m("Couldn't start local backup server", "No se pudo iniciar el servidor local", "Impossible de démarrer le serveur local", "Lokaler Sicherungsserver konnte nicht gestartet werden", "Não foi possível iniciar o servidor local", "Impossibile avviare il server locale", "Couldn't start local backup server");
        m("Backup restored", "Copia restaurada", "Sauvegarde restaurée", "Sicherung wiederhergestellt", "Backup restaurado", "Backup ripristinato", "Backup restored");
        m("Category", "Categoría", "Catégorie", "Kategorie", "Categoria", "Categoria", "Κατηγορία");

        m("All categories", "Todas las categorías", "Toutes les catégories", "Alle Kategorien", "Todas as categorias", "Tutte le categorie", "Όλες οι κατηγορίες");

        m("Search, groups, recent, or by country", "Buscar, grupos, recientes o por país", "Recherche, groupes, récents ou par pays", "Suche, Gruppen, Verlauf oder nach Land", "Pesquisa, grupos, recentes ou por país", "Cerca, gruppi, recenti o per paese", "Αναζήτηση, ομάδες, πρόσφατα ή ανά χώρα");

        m("▲ ▼  scroll", "▲ ▼  desplazar", "▲ ▼  faire défiler", "▲ ▼  blättern", "▲ ▼  rolar", "▲ ▼  scorri", "▲ ▼  scroll");
        m("Country", "País", "Pays", "Land", "País", "Paese", "Χώρα");

        m("OK to open", "OK para abrir", "OK pour ouvrir", "OK zum Öffnen", "OK para abrir", "OK per aprire", "ΟΚ για άνοιγμα");

        m("1 channel", "1 canal", "1 chaîne", "1 Sender", "1 canal", "1 canale", "1 κανάλι");

        m("%d channels", "%d canales", "%d chaînes", "%d Sender", "%d canais", "%d canali", "%d channels");
        m("1 station", "1 emisora", "1 station", "1 Sender", "1 estação", "1 stazione", "1 σταθμός");

        m("%d stations", "%d emisoras", "%d stations", "%d Sender", "%d estações", "%d stazioni", "%d stations");
        m("1 country", "1 país", "1 pays", "1 Land", "1 país", "1 paese", "1 country");
        m("%d countries", "%d países", "%d pays", "%d Länder", "%d países", "%d paesi", "%d countries");
        m("loading more…", "cargando más…", "chargement…", "lädt weitere…", "carregando mais…", "caricamento…", "loading more…");
        m("Other", "Otros", "Autres", "Sonstige", "Outros", "Altro", "Other");
        m("Loading…", "Cargando…", "Chargement…", "Wird geladen…", "Carregando…", "Caricamento…", "Φόρτωση…");


        // ---- Mode switch
        m("Live TV", "TV en directo", "TV en direct", "Live-TV", "TV ao vivo", "TV in diretta", "Live TV");

        // ---- Loading, empty and error messages
        m("TV channels", "Canales de TV", "Chaînes TV", "TV-Sender", "Canais de TV", "Canali TV", "TV channels");
        m("Loading the channel list…\nThe first launch takes a little longer.", "Cargando la lista de canales…\nLa primera vez tarda un poco más.", "Chargement de la liste des chaînes…\nLe premier lancement est un peu plus long.", "Senderliste wird geladen…\nDer erste Start dauert etwas länger.", "Carregando a lista de canais…\nA primeira vez demora um pouco mais.", "Caricamento dell'elenco dei canali…\nIl primo avvio richiede un po' più di tempo.", "Loading the channel list…\nThe first launch takes a little longer.");
        m("Couldn't load the channel list.", "No se pudo cargar la lista de canales.", "Impossible de charger la liste des chaînes.", "Die Senderliste konnte nicht geladen werden.", "Não foi possível carregar a lista de canais.", "Impossibile caricare l'elenco dei canali.", "Couldn't load the channel list.");
        m("Check the internet connection, then choose “Refresh channel list”.", "Revisa la conexión a internet y elige «Actualizar la lista de canales».", "Vérifiez la connexion internet, puis choisissez « Actualiser la liste des chaînes ».", "Prüfe die Internetverbindung und wähle dann „Senderliste aktualisieren“.", "Verifique a conexão com a internet e escolha “Atualizar a lista de canais”.", "Controlla la connessione a internet, poi scegli «Aggiorna l'elenco dei canali».", "Check the internet connection, then choose “Refresh channel list”.");
        m("Loading radio stations…", "Cargando emisoras…", "Chargement des stations…", "Radiosender werden geladen…", "Carregando estações…", "Caricamento delle stazioni…", "Loading radio stations…");
        m("Sorting channels…", "Ordenando canales…", "Tri des chaînes…", "Sender werden sortiert…", "Organizando canais…", "Ordinamento dei canali…", "Sorting channels…");
        m("Downloading the channel list (%s)…", "Descargando la lista de canales (%s)…", "Téléchargement de la liste des chaînes (%s)…", "Senderliste wird heruntergeladen (%s)…", "Baixando a lista de canais (%s)…", "Download dell'elenco dei canali (%s)…", "Downloading the channel list (%s)…");
        m("No stations found.", "No se encontraron emisoras.", "Aucune station trouvée.", "Keine Sender gefunden.", "Nenhuma estação encontrada.", "Nessuna stazione trovata.", "No stations found.");
        m("No channels here.", "No hay canales aquí.", "Aucune chaîne ici.", "Hier gibt es keine Sender.", "Nenhum canal aqui.", "Nessun canale qui.", "No channels here.");
        m("No stations here.", "No hay emisoras aquí.", "Aucune station ici.", "Hier gibt es keine Sender.", "Nenhuma estação aqui.", "Nessuna stazione qui.", "No stations here.");
        m("Couldn't load this list.\nCheck the internet connection and try again.", "No se pudo cargar esta lista.\nRevisa la conexión a internet e inténtalo de nuevo.", "Impossible de charger cette liste.\nVérifiez la connexion internet et réessayez.", "Diese Liste konnte nicht geladen werden.\nPrüfe die Internetverbindung und versuche es erneut.", "Não foi possível carregar esta lista.\nVerifique a conexão com a internet e tente de novo.", "Impossibile caricare questo elenco.\nControlla la connessione a internet e riprova.", "Couldn't load this list.\nCheck the internet connection and try again.");
        m("No stations match “%s”.", "Ninguna emisora coincide con «%s».", "Aucune station ne correspond à « %s ».", "Keine Sender passen zu „%s“.", "Nenhuma estação corresponde a “%s”.", "Nessuna stazione corrisponde a «%s».", "No stations match “%s”.");
        m("No channels or countries match “%s”.", "Ningún canal ni país coincide con «%s».", "Aucune chaîne ni aucun pays ne correspond à « %s ».", "Keine Sender oder Länder passen zu „%s“.", "Nenhum canal ou país corresponde a “%s”.", "Nessun canale o paese corrisponde a «%s».", "No channels or countries match “%s”.");
        m("Couldn't load the rest of this list", "No se pudo cargar el resto de la lista", "Impossible de charger la suite de la liste", "Der Rest der Liste konnte nicht geladen werden", "Não foi possível carregar o resto da lista", "Impossibile caricare il resto dell'elenco", "Couldn't load the rest of this list");
        m("Couldn't reach the radio directory", "No se pudo conectar con el directorio de radio", "Impossible de joindre l'annuaire radio", "Das Radioverzeichnis ist nicht erreichbar", "Não foi possível acessar o diretório de rádio", "Impossibile raggiungere l'elenco delle radio", "Couldn't reach the radio directory");
        m("The channel list is still loading", "La lista de canales aún se está cargando", "La liste des chaînes est encore en chargement", "Die Senderliste wird noch geladen", "A lista de canais ainda está carregando", "L'elenco dei canali è ancora in caricamento", "The channel list is still loading");
        m("The station list is still loading", "La lista de emisoras aún se está cargando", "La liste des stations est encore en chargement", "Die Senderliste wird noch geladen", "A lista de estações ainda está carregando", "L'elenco delle stazioni è ancora in caricamento", "The station list is still loading");
        m("Couldn't load the map", "No se pudo cargar el mapa", "Impossible de charger la carte", "Die Karte konnte nicht geladen werden", "Não foi possível carregar o mapa", "Impossibile caricare la mappa", "Couldn't load the map");

        // ---- Playback
        m("Trying backup stream %d of %d…", "Probando la fuente de respaldo %d de %d…", "Essai du flux de secours %d sur %d…", "Versuche Ersatz-Stream %d von %d…", "Tentando a transmissão reserva %d de %d…", "Provo il flusso di riserva %d di %d…", "Trying backup stream %d of %d…");
        m("This channel isn't working right now.\nIt may be offline or blocked in your region.", "Este canal no funciona ahora mismo.\nPuede estar caído o bloqueado en tu región.", "Cette chaîne ne fonctionne pas pour le moment.\nElle est peut-être hors ligne ou bloquée dans votre région.", "Dieser Sender funktioniert gerade nicht.\nEr ist evtl. offline oder in deiner Region gesperrt.", "Este canal não está funcionando agora.\nPode estar fora do ar ou bloqueado na sua região.", "Questo canale non funziona al momento.\nPotrebbe essere offline o bloccato nella tua zona.", "This channel isn't working right now.\nIt may be offline or blocked in your region.");
        m("This station isn't working right now.\nIt may be offline or blocked in your region.", "Esta emisora no funciona ahora mismo.\nPuede estar caída o bloqueada en tu región.", "Cette station ne fonctionne pas pour le moment.\nElle est peut-être hors ligne ou bloquée dans votre région.", "Dieser Sender funktioniert gerade nicht.\nEr ist evtl. offline oder in deiner Region gesperrt.", "Esta estação não está funcionando agora.\nPode estar fora do ar ou bloqueada na sua região.", "Questa stazione non funziona al momento.\nPotrebbe essere offline o bloccata nella tua zona.", "This station isn't working right now.\nIt may be offline or blocked in your region.");
        m("Press ▲ or ▼ for another one.", "Pulsa ▲ o ▼ para otro.", "Appuyez sur ▲ ou ▼ pour en changer.", "Drücke ▲ oder ▼ für einen anderen.", "Pressione ▲ ou ▼ para outro.", "Premi ▲ o ▼ per un altro.", "Press ▲ or ▼ for another one.");
        m("Paused  ·  press ▶ to resume", "En pausa  ·  pulsa ▶ para continuar", "En pause  ·  appuyez sur ▶ pour reprendre", "Pausiert  ·  ▶ drücken zum Fortsetzen", "Pausado  ·  pressione ▶ para continuar", "In pausa  ·  premi ▶ per riprendere", "Paused  ·  press ▶ to resume");
        m("Stream %d of %d", "Fuente %d de %d", "Flux %d sur %d", "Stream %d von %d", "Transmissão %d de %d", "Flusso %d di %d", "Stream %d of %d");
        m("▲ ▼  change channel", "▲ ▼  cambiar de canal", "▲ ▼  changer de chaîne", "▲ ▼  Sender wechseln", "▲ ▼  mudar de canal", "▲ ▼  cambia canale", "▲ ▼  change channel");
        m("▲ ▼  change station", "▲ ▼  cambiar de emisora", "▲ ▼  changer de station", "▲ ▼  Sender wechseln", "▲ ▼  mudar de estação", "▲ ▼  cambia stazione", "▲ ▼  change station");
        m("region-locked", "bloqueado por región", "bloqué par région", "regional gesperrt", "bloqueado por região", "bloccato per zona", "region-locked");

        // ---- Multi-view options and stream health
        m("Audio", "Audio", "Audio", "Audio", "Áudio", "Audio", "Audio");
        m("Automatic", "Automática", "Automatique", "Automatisch", "Automática", "Automatica", "Automatic");
        m("Bottom left", "Abajo a la izquierda", "En bas à gauche", "Unten links", "Inferior esquerdo", "In basso a sinistra", "Κάτω αριστερά");

        m("Bottom right", "Abajo a la derecha", "En bas à droite", "Unten rechts", "Inferior direito", "In basso a destra", "Κάτω δεξιά");

        m("Buffer", "Búfer", "Tampon", "Puffer", "Buffer", "Buffer", "Buffer");
        m("Buffering", "Cargando búfer", "Mise en mémoire tampon", "Puffern", "Carregando", "Buffering", "Buffering");
        m("Codec", "Códec", "Codec", "Codec", "Codec", "Codec", "Codec");
        m("Dropped frames", "Fotogramas perdidos", "Images perdues", "Verworfene Frames", "Quadros descartados", "Fotogrammi persi", "Dropped frames");
        m("Hidden", "Oculto", "Masqué", "Ausgeblendet", "Oculto", "Nascosto", "Κρυμμένο");

        m("feed stopped updating", "la señal dejó de actualizarse", "le flux ne se met plus à jour", "Feed wird nicht mehr aktualisiert", "o sinal parou de atualizar", "il flusso non si aggiorna più", "feed stopped updating");
        m("Live delay", "Retraso en directo", "Retard du direct", "Live-Verzögerung", "Atraso ao vivo", "Ritardo diretta", "Live delay");
        m("Paused", "En pausa", "En pause", "Pausiert", "Em pausa", "In pausa", "Paused");
        m("Playback details in a corner of the screen", "Datos de reproducción en una esquina de la pantalla", "Détails de lecture dans un coin de l’écran", "Wiedergabedetails in einer Ecke des Bildschirms", "Detalhes da reprodução em um canto da tela", "Dettagli di riproduzione in un angolo dello schermo", "Playback details in a corner of the screen");
        m("Playback error", "Error de reproducción", "Erreur de lecture", "Wiedergabefehler", "Erro de reprodução", "Errore di riproduzione", "Playback error");
        m("Playing", "Reproduciendo", "Lecture", "Wiedergabe", "Reproduzindo", "In riproduzione", "Playing");
        m("Quality", "Calidad", "Qualité", "Qualität", "Qualidade", "Qualità", "Ποιότητα");

        m("Shown", "Visible", "Affiché", "Angezeigt", "Visível", "Visibile", "Εμφανίζεται");

        m("Stream health", "Estado de la transmisión", "État du flux", "Streamstatus", "Saúde da transmissão", "Stato dello stream", "Κατάσταση ροής");

        m("Stream health position", "Posición del estado de la transmisión", "Position de l'état du flux", "Position des Stream-Zustands", "Posição da saúde da transmissão", "Posizione dello stato dello stream", "Θέση κατάστασης ροής");

        m("The corner where they appear", "La esquina donde aparecen", "Le coin où ils apparaissent", "Die Ecke, in der sie erscheinen", "O canto onde aparecem", "L'angolo in cui appaiono", "The corner where they appear");
        m("The stream has ended.", "La transmisión ha terminado.", "Le stream est terminé.", "Der Stream ist beendet.", "A transmissão terminou.", "La diretta è terminata.", "The stream has ended.");
        m("Time buffering", "Tiempo de búfer", "Temps de mise en mémoire tampon", "Pufferzeit", "Tempo de buffer", "Tempo di buffering", "Time buffering");
        m("Top left", "Arriba a la izquierda", "En haut à gauche", "Oben links", "Superior esquerdo", "In alto a sinistra", "Πάνω αριστερά");

        m("Top right", "Arriba a la derecha", "En haut à droite", "Oben rechts", "Superior direito", "In alto a destra", "Πάνω δεξιά");

        m("Video", "Vídeo", "Vidéo", "Video", "Vídeo", "Video", "Video");
        m("Watch this one full screen", "Ver este directo a pantalla completa", "Regarder ce direct en plein écran", "Diesen im Vollbild ansehen", "Assistir esta em tela cheia", "Guarda questa a schermo intero", "Watch this one full screen");

        // ---- Search & browse and Settings sections
        m("Search & browse", "Buscar y explorar", "Rechercher et parcourir", "Suchen & entdecken", "Pesquisar e explorar", "Cerca ed esplora", "Search & browse");
        m("Recent searches", "Búsquedas recientes", "Recherches récentes", "Letzte Suchen", "Pesquisas recentes", "Ricerche recenti", "Πρόσφατες αναζητήσεις");

        m("About & updates", "Información y actualizaciones", "À propos et mises à jour", "Info & Updates", "Sobre e atualizações", "Info e aggiornamenti", "About & updates");
        m("Other TVs", "Otros televisores", "Autres téléviseurs", "Andere Fernseher", "Outras TVs", "Altri televisori", "Other TVs");
        m("Sync & data", "Sincronización y datos", "Synchronisation et données", "Sync & Daten", "Sincronização e dados", "Sincronizzazione e dati", "Sync & data");
        m("Hold OK  ·  remove", "Mantén OK  ·  quitar", "Maintenir OK  ·  retirer", "OK halten  ·  entfernen", "Segure OK  ·  remover", "Tieni premuto OK  ·  rimuovi", "Hold OK  ·  remove");
        m("◀ ▶  ·  other filters", "◀ ▶  ·  otros filtros", "◀ ▶  ·  autres filtres", "◀ ▶  ·  andere Filter", "◀ ▶  ·  outros filtros", "◀ ▶  ·  altri filtri", "◀ ▶  ·  other filters");
        m("OK  ·  choose", "OK  ·  elegir", "OK  ·  choisir", "OK  ·  auswählen", "OK  ·  escolher", "OK  ·  scegli", "OK  ·  choose");

        // ---- Globe
        m("Pick a country", "Elige un país", "Choisissez un pays", "Wähle ein Land", "Escolha um país", "Scegli un paese", "Pick a country");
        m("◀ ▲ ▼ ▶  next country", "◀ ▲ ▼ ▶  país siguiente", "◀ ▲ ▼ ▶  pays suivant", "◀ ▲ ▼ ▶  nächstes Land", "◀ ▲ ▼ ▶  próximo país", "◀ ▲ ▼ ▶  paese successivo", "◀ ▲ ▼ ▶  next country");
        m("OK  open   ·   BACK  close", "OK  abrir   ·   ATRÁS  cerrar", "OK  ouvrir   ·   RETOUR  fermer", "OK  öffnen   ·   ZURÜCK  schließen", "OK  abrir   ·   VOLTAR  fechar", "OK  apri   ·   INDIETRO  chiudi", "OK  open   ·   BACK  close");
        m("Hold ▲  filters", "Mantén ▲  filtros", "Maintenir ▲  filtres", "▲ halten  Filter", "Segure ▲  filtros", "Tieni premuto ▲  filtri", "Hold ▲  filters");
        m("▼  back to the globe", "▼  volver al globo", "▼  retour au globe", "▼  zurück zum Globus", "▼  voltar ao globo", "▼  torna al globo", "▼  back to the globe");
        m("No channels match these filters", "Ningún canal coincide con estos filtros", "Aucune chaîne ne correspond à ces filtres", "Keine Sender passen zu diesen Filtern", "Nenhum canal corresponde a estes filtros", "Nessun canale corrisponde a questi filtri", "No channels match these filters");
        m("▲ at the top  ·  TV or radio", "▲ arriba del todo  ·  TV o radio", "▲ tout en haut  ·  TV ou radio", "▲ ganz oben  ·  TV oder Radio", "▲ no topo  ·  TV ou rádio", "▲ in cima  ·  TV o radio", "▲ at the top  ·  TV or radio");
        m("▲ ▼  next country", "▲ ▼  país siguiente", "▲ ▼  pays suivant", "▲ ▼  nächstes Land", "▲ ▼  próximo país", "▲ ▼  paese successivo", "▲ ▼  next country");
        m("OK  what you played there   ·   BACK  close", "OK  lo que viste allí   ·   ATRÁS  cerrar", "OK  ce que vous y avez lu   ·   RETOUR  fermer", "OK  was du dort gespielt hast   ·   ZURÜCK  schließen", "OK  o que você reproduziu lá   ·   VOLTAR  fechar", "OK  cosa hai riprodotto lì   ·   INDIETRO  chiudi", "OK  what you played there   ·   BACK  close");

        // ---- Settings
        m("On", "Sí", "Oui", "An", "Sim", "Sì", "Ενεργό");

        m("Off", "No", "Non", "Aus", "Não", "No", "Ανενεργό");

        m("Language", "Idioma", "Langue", "Sprache", "Idioma", "Lingua", "Γλώσσα");

        m("Menu language", "Idioma de los menús", "Langue des menus", "Menüsprache", "Idioma dos menus", "Lingua dei menu", "Γλώσσα μενού");

        m("Language for menus and messages", "Idioma de los menús y mensajes", "Langue des menus et des messages", "Sprache für Menüs und Meldungen", "Idioma dos menus e mensagens", "Lingua di menu e messaggi", "Language for menus and messages");
        m("Device language", "Idioma del dispositivo", "Langue de l'appareil", "Gerätesprache", "Idioma do aparelho", "Lingua del dispositivo", "Device language");
        m("Start-up", "Al iniciar", "Démarrage", "Start", "Ao abrir", "Avvio", "Start-up");
        m("The same list, channel, full screen and multi-view as when you left", "La misma lista, canal, pantalla completa y multivista que al salir", "La même liste, chaîne, plein écran et multi-vue qu'en quittant", "Dieselbe Liste, derselbe Sender, Vollbild und Multi-View wie beim Verlassen", "A mesma lista, canal, tela cheia e multitela de quando você saiu", "Stessa lista, canale, schermo intero e multi-view di quando sei uscito", "The same list, channel, full screen and multi-view as when you left");
        m("Where you left off", "Donde lo dejaste", "Là où vous en étiez", "Wo du aufgehört hast", "De onde parou", "Dove eri rimasto", "Where you left off");
        m("Start in", "Empezar en", "Démarrer sur", "Starten mit", "Começar em", "Avvia in", "Start in");
        m("Which mode WorldTV opens in", "En qué modo se abre WorldTV", "Le mode à l'ouverture de WorldTV", "In welchem Modus WorldTV startet", "Em qual modo o WorldTV abre", "La modalità con cui si apre WorldTV", "Which mode WorldTV opens in");
        m("Browsing", "Navegación", "Navigation", "Navigation", "Navegação", "Navigazione", "Browsing");
        m("Hide region-locked TV channels", "Ocultar canales bloqueados por región", "Masquer les chaînes bloquées par région", "Regional gesperrte Sender ausblenden", "Ocultar canais bloqueados por região", "Nascondi i canali bloccati per zona", "Hide region-locked TV channels");
        m("Channels marked as working only in some countries", "Canales que solo funcionan en algunos países", "Chaînes qui ne fonctionnent que dans certains pays", "Sender, die nur in manchen Ländern funktionieren", "Canais que só funcionam em alguns países", "Canali che funzionano solo in alcuni paesi", "Channels marked as working only in some countries");
        m("Playback", "Reproducción", "Lecture", "Wiedergabe", "Reprodução", "Riproduzione", "Playback");
        m("Even volume", "Volumen uniforme", "Volume égalisé", "Gleichmäßige Lautstärke", "Volume uniforme", "Volume uniforme", "Even volume");
        m("Evens out loud and quiet channels and stations", "Iguala los canales y emisoras más fuertes y más bajos", "Égalise les chaînes et stations fortes et faibles", "Gleicht laute und leise Sender an", "Iguala canais e estações mais altos e mais baixos", "Uniforma canali e stazioni forti e deboli", "Evens out loud and quiet channels and stations");
        m("Sound in the preview", "Sonido en la vista previa", "Son dans l'aperçu", "Ton in der Vorschau", "Som na prévia", "Audio nell'anteprima", "Sound in the preview");
        m("Turn off to hear sound only in full screen", "Desactívalo para oír sonido solo en pantalla completa", "Désactivez pour n'avoir le son qu'en plein écran", "Aus: Ton nur im Vollbild", "Desligue para ouvir o som só em tela cheia", "Disattiva per sentire l'audio solo a schermo intero", "Turn off to hear sound only in full screen");
        m("Give up on a stream after", "Abandonar una fuente tras", "Abandonner un flux après", "Stream aufgeben nach", "Desistir de uma transmissão após", "Abbandona un flusso dopo", "Give up on a stream after");
        m("How long to wait before trying the backup stream", "Cuánto esperar antes de probar la fuente de respaldo", "Délai avant d'essayer le flux de secours", "Wartezeit, bevor der Ersatz-Stream versucht wird", "Quanto esperar antes de tentar a transmissão reserva", "Quanto attendere prima di provare il flusso di riserva", "How long to wait before trying the backup stream");
        m("%d seconds", "%d segundos", "%d secondes", "%d Sekunden", "%d segundos", "%d secondi", "%d seconds");
        m("Channel info in full screen", "Info del canal en pantalla completa", "Infos de la chaîne en plein écran", "Senderinfo im Vollbild", "Informações do canal em tela cheia", "Info canale a schermo intero", "Channel info in full screen");
        m("How long the name stays up after changing channel", "Cuánto tiempo se ve el nombre al cambiar de canal", "Durée d'affichage du nom après un changement de chaîne", "Wie lange der Name nach dem Umschalten bleibt", "Quanto tempo o nome fica na tela ao mudar de canal", "Per quanto resta il nome dopo il cambio canale", "How long the name stays up after changing channel");
        m("Refresh lists", "Actualizar listas", "Actualiser les listes", "Listen aktualisieren", "Atualizar listas", "Aggiorna gli elenchi", "Refresh lists");
        m("How often the TV and radio lists are downloaded again", "Cada cuánto se vuelven a descargar las listas de TV y radio", "Fréquence de téléchargement des listes TV et radio", "Wie oft die TV- und Radiolisten neu geladen werden", "Com que frequência as listas de TV e rádio são baixadas de novo", "Ogni quanto si riscaricano gli elenchi TV e radio", "How often the TV and radio lists are downloaded again");
        m("Every %d hours", "Cada %d horas", "Toutes les %d heures", "Alle %d Stunden", "A cada %d horas", "Ogni %d ore", "Every %d hours");
        m("Daily", "A diario", "Chaque jour", "Täglich", "Diariamente", "Ogni giorno", "Daily");
        m("Every %d days", "Cada %d días", "Tous les %d jours", "Alle %d Tage", "A cada %d dias", "Ogni %d giorni", "Every %d days");
        m("Weekly", "Cada semana", "Chaque semaine", "Wöchentlich", "Semanalmente", "Ogni settimana", "Weekly");
        m("Refresh lists now", "Actualizar listas ahora", "Actualiser les listes maintenant", "Listen jetzt aktualisieren", "Atualizar listas agora", "Aggiorna gli elenchi ora", "Refresh lists now");
        m("Download the latest TV channels and radio stations", "Descarga los últimos canales de TV y emisoras de radio", "Télécharge les dernières chaînes TV et stations de radio", "Lädt die neuesten TV- und Radiosender", "Baixa os canais de TV e estações de rádio mais recentes", "Scarica gli ultimi canali TV e stazioni radio", "Download the latest TV channels and radio stations");
        m("Refresh", "Actualizar", "Actualiser", "Aktualisieren", "Atualizar", "Aggiorna", "Refresh");
        m("Updating the channel list…", "Actualizando la lista de canales…", "Mise à jour de la liste des chaînes…", "Senderliste wird aktualisiert…", "Atualizando a lista de canais…", "Aggiornamento dell'elenco dei canali…", "Updating the channel list…");
        m("Updating the stations…", "Actualizando las emisoras…", "Mise à jour des stations…", "Sender werden aktualisiert…", "Atualizando as estações…", "Aggiornamento delle stazioni…", "Updating the stations…");
        m("Updating the guide…", "Actualizando la guía…", "Mise à jour du guide…", "Programm wird aktualisiert…", "Atualizando o guia…", "Aggiornamento della guida…", "Updating the guide…");
        m("Checking for updates…", "Buscando actualizaciones…", "Recherche de mises à jour…", "Suche nach Updates…", "Procurando atualizações…", "Ricerca di aggiornamenti…", "Checking for updates…");
        m("Downloading the update…", "Descargando la actualización…", "Téléchargement de la mise à jour…", "Update wird heruntergeladen…", "Baixando a atualização…", "Download dell'aggiornamento…", "Downloading the update…");
        m("Couldn't update the channel list", "No se pudo actualizar la lista de canales", "Impossible de mettre à jour la liste des chaînes", "Senderliste konnte nicht aktualisiert werden", "Não foi possível atualizar a lista de canais", "Impossibile aggiornare l'elenco dei canali", "Couldn't update the channel list");
        // ---- Stats
        m("Stats", "Estadísticas", "Statistiques", "Statistik", "Estatísticas", "Statistiche", "Στατιστικά");

        m("Time spent watching and listening on this TV  ·  BACK to close", "Tiempo de TV y radio en este televisor  ·  ATRÁS para cerrar", "Temps passé à regarder et écouter sur cette TV  ·  RETOUR pour fermer", "Seh- und Hörzeit auf diesem Fernseher  ·  ZURÜCK zum Schließen", "Tempo assistindo e ouvindo nesta TV  ·  VOLTAR para fechar", "Tempo di visione e ascolto su questa TV  ·  INDIETRO per chiudere", "Time spent watching and listening on this TV  ·  BACK to close");
        m("Watched in total", "Visto en total", "Temps total de visionnage", "Insgesamt gesehen", "Total assistido", "Visto in totale", "Watched in total");
        m("Listened in total", "Escuchado en total", "Temps total d'écoute", "Insgesamt gehört", "Total ouvido", "Ascoltato in totale", "Listened in total");
        m("Last 7 days", "Últimos 7 días", "7 derniers jours", "Letzte 7 Tage", "Últimos 7 dias", "Ultimi 7 giorni", "Last 7 days");
        m("Channels watched", "Canales vistos", "Chaînes regardées", "Gesehene Sender", "Canais assistidos", "Canali guardati", "Channels watched");
        m("Stations listened to", "Emisoras escuchadas", "Stations écoutées", "Gehörte Sender", "Estações ouvidas", "Stazioni ascoltate", "Stations listened to");
        m("Most watched channels", "Canales más vistos", "Chaînes les plus regardées", "Meistgesehene Sender", "Canais mais assistidos", "Canali più visti", "Most watched channels");
        m("Most played stations", "Emisoras más escuchadas", "Stations les plus écoutées", "Meistgehörte Sender", "Estações mais ouvidas", "Stazioni più ascoltate", "Most played stations");
        m("Top countries", "Países principales", "Pays les plus suivis", "Top-Länder", "Principais países", "Paesi principali", "Top countries");
        m("Nothing yet", "Nada todavía", "Rien pour l'instant", "Noch nichts", "Nada ainda", "Ancora niente", "Nothing yet");
        m("%d h %d min", "%d h %d min", "%d h %d min", "%d Std. %d Min.", "%d h %d min", "%d h %d min", "%d h %d min");
        m("%d min", "%d min", "%d min", "%d Min.", "%d min", "%d min", "%d min");
        m("under a minute", "menos de un minuto", "moins d'une minute", "unter einer Minute", "menos de um minuto", "meno di un minuto", "under a minute");
        m("Stats are kept only on this TV.", "Las estadísticas solo se guardan en este televisor.", "Les statistiques restent sur cette TV.", "Die Statistik bleibt auf diesem Fernseher.", "As estatísticas ficam só nesta TV.", "Le statistiche restano solo su questa TV.", "Stats are kept only on this TV.");
        m("Clear stats", "Borrar estadísticas", "Effacer les statistiques", "Statistik löschen", "Limpar estatísticas", "Cancella le statistiche", "Clear stats");
        m("Clears all watching and listening times", "Borra todos los tiempos de TV y radio", "Efface tous les temps de visionnage et d'écoute", "Löscht alle Seh- und Hörzeiten", "Apaga todos os tempos de TV e rádio", "Cancella tutti i tempi di visione e ascolto", "Clears all watching and listening times");
        m("Stats cleared", "Estadísticas borradas", "Statistiques effacées", "Statistik gelöscht", "Estatísticas apagadas", "Statistiche azzerate", "Stats cleared");

        // ---- Updates
        m("Check for updates", "Buscar actualizaciones", "Rechercher des mises à jour", "Nach Updates suchen", "Verificar atualizações", "Cerca aggiornamenti", "Check for updates");
        m("Installed version: %s", "Versión instalada: %s", "Version installée : %s", "Installierte Version: %s", "Versão instalada: %s", "Versione installata: %s", "Installed version: %s");
        m("Version %s is available", "La versión %s está disponible", "La version %s est disponible", "Version %s ist verfügbar", "A versão %s está disponível", "È disponibile la versione %s", "Version %s is available");
        m("Check", "Buscar", "Vérifier", "Prüfen", "Verificar", "Verifica", "Check");
        m("Checking…", "Buscando…", "Vérification…", "Wird geprüft…", "Verificando…", "Verifica in corso…", "Checking…");
        m("Up to date", "Actualizada", "À jour", "Aktuell", "Atualizado", "Aggiornata", "Up to date");
        m("Downloading…", "Descargando…", "Téléchargement…", "Wird geladen…", "Baixando…", "Download in corso…", "Downloading…");
        m("Couldn't check", "No se pudo comprobar", "Échec de la vérification", "Prüfung fehlgeschlagen", "Não foi possível verificar", "Verifica non riuscita", "Couldn't check");
        m("Couldn't install the update", "No se pudo instalar la actualización", "Impossible d'installer la mise à jour", "Update konnte nicht installiert werden", "Não foi possível instalar a atualização", "Impossibile installare l'aggiornamento", "Couldn't install the update");
        m("Try again", "Reintentar", "Réessayer", "Erneut versuchen", "Tentar de novo", "Riprova", "Δοκιμάστε ξανά");


        m("Release notes", "Notas de la versión", "Notes de version", "Versionshinweise", "Notas da versão", "Note di rilascio", "Release notes");
        m("Update available", "Actualización disponible", "Mise à jour disponible", "Update verfügbar", "Atualização disponível", "Aggiornamento disponibile", "Update available");
        m("WorldTV %s is ready to install. You have %s.", "WorldTV %s está lista para instalar. Tienes la %s.", "WorldTV %s est prête à être installée. Vous avez la %s.", "WorldTV %s kann installiert werden. Installiert ist %s.", "O WorldTV %s está pronto para instalar. Você tem a %s.", "WorldTV %s è pronta da installare. Hai la %s.", "WorldTV %s is ready to install. You have %s.");
        m("Install now", "Instalar ahora", "Installer maintenant", "Jetzt installieren", "Instalar agora", "Installa ora", "Install now");
        m("Later", "Más tarde", "Plus tard", "Später", "Depois", "Più tardi", "Later");

        // ---- My channels / My stations
        m("My channels", "Mis canales", "Mes chaînes", "Meine Sender", "Meus canais", "I miei canali", "My channels");
        m("My stations", "Mis emisoras", "Mes stations", "Meine Radiosender", "Minhas estações", "Le mie stazioni", "My stations");
        m("Add a channel", "Añadir un canal", "Ajouter une chaîne", "Sender hinzufügen", "Adicionar um canal", "Aggiungi un canale", "Add a channel");
        m("Add a station", "Añadir una emisora", "Ajouter une station", "Radiosender hinzufügen", "Adicionar uma estação", "Aggiungi una stazione", "Add a station");
        m("A stream link, or an .m3u playlist to add many at once", "Un enlace de emisión, o una lista .m3u para añadir muchos a la vez", "Un lien de flux, ou une liste .m3u pour en ajouter plusieurs d'un coup", "Ein Stream-Link oder eine .m3u-Liste, um viele auf einmal hinzuzufügen", "Um link de transmissão, ou uma lista .m3u para adicionar vários de uma vez", "Un link di streaming, o una playlist .m3u per aggiungerne molti insieme", "A stream link, or an .m3u playlist to add many at once");
        m("A stream link (.mp3, .aac, .m3u8, .pls, .m3u)", "Un enlace de emisión (.mp3, .aac, .m3u8, .pls, .m3u)", "Un lien de flux (.mp3, .aac, .m3u8, .pls, .m3u)", "Ein Stream-Link (.mp3, .aac, .m3u8, .pls, .m3u)", "Um link de transmissão (.mp3, .aac, .m3u8, .pls, .m3u)", "Un link di streaming (.mp3, .aac, .m3u8, .pls, .m3u)", "A stream link (.mp3, .aac, .m3u8, .pls, .m3u)");
        m("Name (optional)", "Nombre (opcional)", "Nom (facultatif)", "Name (optional)", "Nome (opcional)", "Nome (facoltativo)", "Name (optional)");
        m("Link (http:// or https://)", "Enlace (http:// o https://)", "Lien (http:// ou https://)", "Link (http:// oder https://)", "Link (http:// ou https://)", "Link (http:// o https://)", "Link (http:// or https://)");
        m("Save", "Guardar", "Enregistrer", "Speichern", "Salvar", "Salva", "Αποθήκευση");

        m("Cancel", "Cancelar", "Annuler", "Abbrechen", "Cancelar", "Annulla", "Ακύρωση");

        m("Adding…", "Añadiendo…", "Ajout…", "Wird hinzugefügt…", "Adicionando…", "Aggiunta…", "Adding…");
        m("Added %s", "Añadido: %s", "Ajouté : %s", "Hinzugefügt: %s", "Adicionado: %s", "Aggiunto: %s", "Added %s");
        m("Added %d channels", "Se añadieron %d canales", "%d chaînes ajoutées", "%d Sender hinzugefügt", "%d canais adicionados", "%d canali aggiunti", "Added %d channels");
        m("Added %d stations", "Se añadieron %d emisoras", "%d stations ajoutées", "%d Radiosender hinzugefügt", "%d estações adicionadas", "%d stazioni aggiunte", "Added %d stations");
        m("Enter a link that starts with http:// or https://", "Escribe un enlace que empiece por http:// o https://", "Saisissez un lien commençant par http:// ou https://", "Gib einen Link ein, der mit http:// oder https:// beginnt", "Digite um link que comece com http:// ou https://", "Inserisci un link che inizi con http:// o https://", "Enter a link that starts with http:// or https://");
        m("Couldn't read that link", "No se pudo leer ese enlace", "Impossible de lire ce lien", "Dieser Link konnte nicht gelesen werden", "Não foi possível ler esse link", "Impossibile leggere quel link", "Couldn't read that link");
        m("Removed %s", "Eliminado: %s", "Supprimé : %s", "Entfernt: %s", "Removido: %s", "Rimosso: %s", "Removed %s");

        m("Sort lists", "Ordenar listas", "Trier les listes", "Listen sortieren", "Ordenar listas", "Ordina gli elenchi", "Sort lists");
        m("A–Z", "A–Z", "A–Z", "A–Z", "A–Z", "A–Z", "A–Z");

        // ---- On-screen key hints
        m("OK  ·  open", "OK  ·  abrir", "OK  ·  ouvrir", "OK  ·  öffnen", "OK  ·  abrir", "OK  ·  apri", "OK  ·  open");
        m("▶  ·  go into the list", "▶  ·  entrar en la lista", "▶  ·  aller dans la liste", "▶  ·  in die Liste", "▶  ·  entrar na lista", "▶  ·  vai all'elenco", "▶  ·  go into the list");
        m("BACK  ·  exit", "ATRÁS  ·  salir", "RETOUR  ·  quitter", "ZURÜCK  ·  beenden", "VOLTAR  ·  sair", "INDIETRO  ·  esci", "BACK  ·  exit");
        m("◀  ·  show the menu", "◀  ·  mostrar el menú", "◀  ·  afficher le menu", "◀  ·  Menü zeigen", "◀  ·  mostrar o menu", "◀  ·  mostra il menu", "◀  ·  show the menu");
        m("▲ at the top  ·  choose a group", "▲ arriba del todo  ·  elegir un grupo", "▲ tout en haut  ·  choisir un groupe", "▲ ganz oben  ·  Gruppe wählen", "▲ no topo  ·  escolher um grupo", "▲ in cima  ·  scegli un gruppo", "▲ at the top  ·  choose a group");
        m("▲ at the top  ·  go to the filters", "▲ arriba del todo  ·  ir a los filtros", "▲ tout en haut  ·  aller aux filtres", "▲ ganz oben  ·  zu den Filtern", "▲ no topo  ·  ir para os filtros", "▲ in cima  ·  vai ai filtri", "▲ at the top  ·  go to the filters");
        m("Hold ▲ ▼  ·  jump by letter", "Mantén ▲ ▼  ·  saltar por letra", "▲ ▼ maintenu  ·  sauter par lettre", "▲ ▼ halten  ·  nach Buchstaben springen", "Segure ▲ ▼  ·  pular por letra", "Tieni premuto ▲ ▼  ·  salta per lettera", "Hold ▲ ▼  ·  jump by letter");
        m("Hold OK  ·  remove from this list", "Mantén OK  ·  quitar de esta lista", "OK maintenu  ·  retirer de cette liste", "OK halten  ·  aus dieser Liste entfernen", "Segure OK  ·  remover desta lista", "Tieni premuto OK  ·  togli da questo elenco", "Hold OK  ·  remove from this list");
        m("OK  ·  switch between TV and Radio", "OK  ·  cambiar entre TV y Radio", "OK  ·  passer de la TV à la radio", "OK  ·  zwischen TV und Radio wechseln", "OK  ·  alternar entre TV e Rádio", "OK  ·  passa tra TV e Radio", "OK  ·  switch between TV and Radio");
        m("▼  ·  back to the menu", "▼  ·  volver al menú", "▼  ·  retour au menu", "▼  ·  zurück zum Menü", "▼  ·  voltar ao menu", "▼  ·  torna al menu", "▼  ·  back to the menu");
        m("OK  ·  search", "OK  ·  buscar", "OK  ·  rechercher", "OK  ·  suchen", "OK  ·  pesquisar", "OK  ·  cerca", "OK  ·  search");
        m("Type a name, then ✓ on the keyboard", "Escribe un nombre y pulsa ✓ en el teclado", "Tapez un nom, puis ✓ sur le clavier", "Namen eingeben, dann ✓ auf der Tastatur", "Digite um nome e depois ✓ no teclado", "Scrivi un nome, poi ✓ sulla tastiera", "Type a name, then ✓ on the keyboard");
        m("▼  ·  results", "▼  ·  resultados", "▼  ·  résultats", "▼  ·  Ergebnisse", "▼  ·  resultados", "▼  ·  risultati", "▼  ·  results");

        m("Channels and stations by name, or what you play most first", "Canales y emisoras por nombre, o lo que más reproduces primero", "Chaînes et stations par nom, ou ce que vous lisez le plus d'abord", "Sender nach Namen oder zuerst, was du am meisten spielst", "Canais e estações por nome, ou o que você mais toca primeiro", "Canali e stazioni per nome, o prima quelli che riproduci di più", "Channels and stations by name, or what you play most first");
        m("Most played by you", "Lo que más reproduces", "Les plus lus par vous", "Am meisten von dir gespielt", "Mais tocados por você", "I più riprodotti da te", "Most played by you");
        m("Show captions", "Mostrar subtítulos", "Afficher les sous-titres", "Untertitel anzeigen", "Mostrar legendas", "Mostra sottotitoli", "Show captions");
        m("Size", "Tamaño", "Taille", "Größe", "Tamanho", "Dimensione", "Size");
        m("Caption text size", "Tamaño del texto de los subtítulos", "Taille du texte des sous-titres", "Schriftgröße der Untertitel", "Tamanho do texto das legendas", "Dimensione del testo dei sottotitoli", "Caption text size");
        m("Placement", "Posición", "Position", "Position", "Posição", "Posizione", "Placement");
        m("Where captions appear", "Dónde aparecen los subtítulos", "Emplacement des sous-titres", "Position der Untertitel", "Onde as legendas aparecem", "Posizione dei sottotitoli", "Where captions appear");
        m("Top", "Arriba", "En haut", "Oben", "Em cima", "In alto", "Top");
        m("Middle", "Centro", "Au milieu", "Mitte", "Centro", "Al centro", "Middle");
        m("Bottom", "Abajo", "En bas", "Unten", "Embaixo", "In basso", "Bottom");
        m("Closed Captions", "Subtítulos", "Sous-titres", "Untertitel", "Legendas", "Sottotitoli", "Closed Captions");
        m("Shown when a channel includes them", "Se muestran cuando el canal los incluye", "Affichés quand la chaîne en propose", "Werden gezeigt, wenn der Sender welche hat", "Exibidas quando o canal as inclui", "Mostrati quando il canale li include", "Shown when a channel includes them");
        m("Same as the TV", "Como el televisor", "Comme la TV", "Wie am Fernseher", "Igual à TV", "Come la TV", "Same as the TV");
        m("Clear", "Borrar", "Effacer", "Löschen", "Limpar", "Cancella", "Clear");
        m("Press OK again", "Pulsa OK otra vez", "Appuyez à nouveau sur OK", "Nochmal OK drücken", "Pressione OK de novo", "Premi di nuovo OK", "Press OK again");
        m("TV channels: iptv-org  ·  Radio: radio-browser.info", "Canales de TV: iptv-org  ·  Radio: radio-browser.info", "Chaînes TV : iptv-org  ·  Radio : radio-browser.info", "TV-Sender: iptv-org  ·  Radio: radio-browser.info", "Canais de TV: iptv-org  ·  Rádio: radio-browser.info", "Canali TV: iptv-org  ·  Radio: radio-browser.info", "TV channels: iptv-org  ·  Radio: radio-browser.info");
        m("Privacy", "Privacidad", "Confidentialité", "Datenschutz", "Privacidade", "Privacy", "Privacy");
        m("No accounts, ads or tracking", "Sin cuentas, anuncios ni rastreo", "Ni compte, ni publicité, ni suivi", "Keine Konten, keine Werbung, kein Tracking", "Sem contas, anúncios nem rastreamento", "Niente account, pubblicità o tracciamento", "No accounts, ads or tracking");
        m("WorldTV collects no data about you.", "WorldTV no recopila datos sobre ti.", "WorldTV ne collecte aucune donnée sur vous.", "WorldTV sammelt keine Daten über dich.", "O WorldTV não coleta dados sobre você.", "WorldTV non raccoglie dati su di te.", "WorldTV collects no data about you.");
        m("Kept on this TV", "Se guarda en este televisor", "Conservé sur cette TV", "Bleibt auf diesem TV", "Fica nesta TV", "Resta su questa TV", "Kept on this TV");
        m("Your settings, groups, own channels, Recent, stats and diagnostics stay here unless you back up, sync or download them.", "Tus ajustes, grupos, canales propios, recientes, estadísticas y diagnósticos se quedan aquí, salvo que los copies, sincronices o descargues.", "Vos réglages, groupes, chaînes ajoutées, récents, statistiques et diagnostics restent ici, sauf si vous les sauvegardez, synchronisez ou téléchargez.", "Einstellungen, Gruppen, eigene Sender, zuletzt Gesehenes, Statistik und Diagnose bleiben hier, außer du sicherst, synchronisierst oder lädst sie herunter.", "Suas configurações, grupos, canais próprios, recentes, estatísticas e diagnósticos ficam aqui, a menos que você faça backup, sincronize ou baixe.", "Impostazioni, gruppi, canali tuoi, recenti, statistiche e diagnostica restano qui, a meno che tu non li salvi, sincronizzi o scarichi.", "Your settings, groups, own channels, Recent, stats and diagnostics stay here unless you back up, sync or download them.");
        m("%d hours", "%d horas", "%d heures", "%d Stunden", "%d horas", "%d ore", "%d hours");
        m("Download the guide ahead", "Descargar la guía por adelantado", "Télécharger le programme à l'avance", "Programm im Voraus laden", "Baixar o guia com antecedência", "Scarica la guida in anticipo", "Download the guide ahead");
        m("How far ahead the Guide lists programs; some channels publish less", "Con cuánta antelación muestra programas la Guía; algunos canales publican menos", "Jusqu'où le Guide affiche les programmes ; certaines chaînes en publient moins", "Wie weit voraus das Programm Sendungen zeigt; manche Sender veröffentlichen weniger", "Com quanta antecedência o Guia mostra programas; alguns canais publicam menos", "Con quanto anticipo la Guida elenca i programmi; alcuni canali ne pubblicano meno", "How far ahead the Guide lists programs; some channels publish less");
        m("Clear failed streams", "Borrar emisiones fallidas", "Effacer les flux en échec", "Ausgefallene Streams löschen", "Limpar transmissões com falha", "Cancella i flussi non riusciti", "Clear failed streams");
        m("Brings back channels and stations that were hidden because they failed", "Vuelve a mostrar los canales y emisoras ocultos por fallar", "Affiche à nouveau les chaînes et stations masquées après un échec", "Zeigt wegen Ausfall ausgeblendete Sender wieder an", "Mostra de novo os canais e estações ocultos por falha", "Mostra di nuovo i canali e le stazioni nascosti perché non riusciti", "Brings back channels and stations that were hidden because they failed");
        m("No failed streams", "No hay emisiones fallidas", "Aucun flux en échec", "Keine ausgefallenen Streams", "Nenhuma transmissão com falha", "Nessun flusso non riuscito", "No failed streams");
        m("Failed streams cleared", "Emisiones fallidas borradas", "Flux en échec effacés", "Ausgefallene Streams gelöscht", "Transmissões com falha limpas", "Flussi non riusciti cancellati", "Failed streams cleared");
        m("Guide", "Guía", "Guide", "Programm", "Guia", "Guida", "Οδηγός");

        m("Only streams with a published program guide are listed.", "Solo aparecen las emisiones con una guía de programación publicada.", "Seuls les flux dont le programme est publié sont listés.", "Nur Streams mit veröffentlichtem Programm werden angezeigt.", "Só aparecem as transmissões com um guia de programação publicado.", "Sono elencati solo i flussi con una guida ai programmi pubblicata.", "Only streams with a published program guide are listed.");
        m("Loading the guide…", "Cargando la guía…", "Chargement du programme…", "Programm wird geladen…", "Carregando o guia…", "Caricamento della guida…", "Loading the guide…");
        m("Listings end", "Fin de la programación", "Fin du programme", "Ende der Programmliste", "Fim da programação", "Fine del palinsesto", "Listings end");
        m("No channels with a guide right now.", "Ahora no hay canales con guía.", "Aucune chaîne avec programme pour le moment.", "Gerade keine Sender mit Programm.", "Nenhum canal com guia no momento.", "Nessun canale con guida al momento.", "No channels with a guide right now.");
        m("OK again  ·  watch full screen", "OK otra vez  ·  ver a pantalla completa", "OK encore  ·  regarder en plein écran", "Nochmal OK  ·  im Vollbild ansehen", "OK de novo  ·  assistir em tela cheia", "OK di nuovo  ·  guarda a schermo intero", "OK again  ·  watch full screen");
        m("◀ ▶  ·  earlier or later programs", "◀ ▶  ·  programas anteriores o siguientes", "◀ ▶  ·  programmes précédents ou suivants", "◀ ▶  ·  frühere oder spätere Sendungen", "◀ ▶  ·  programas anteriores ou seguintes", "◀ ▶  ·  programmi precedenti o successivi", "◀ ▶  ·  earlier or later programs");
        m("BACK  ·  close the Guide", "ATRÁS  ·  cerrar la guía", "RETOUR  ·  fermer le guide", "ZURÜCK  ·  Programmführer schließen", "VOLTAR  ·  fechar o guia", "INDIETRO  ·  chiudi la guida", "BACK  ·  close the Guide");
        m("Program guide", "Guía de programación", "Programme TV", "Programmführer", "Guia de programação", "Guida ai programmi", "Program guide");
        m("WorldTV downloads listings from iptv-org, i.mjh.nz (on GitHub) and epg.kanya.io for the Guide and full-screen channel info.", "WorldTV descarga la programación de iptv-org, i.mjh.nz (en GitHub) y epg.kanya.io para la Guía y la información del canal en pantalla completa.", "WorldTV télécharge les programmes depuis iptv-org, i.mjh.nz (sur GitHub) et epg.kanya.io pour le guide et les infos de la chaîne en plein écran.", "WorldTV lädt Programmdaten von iptv-org, i.mjh.nz (auf GitHub) und epg.kanya.io für den Programmführer und die Senderinfos im Vollbild.", "O WorldTV baixa a programação de iptv-org, i.mjh.nz (no GitHub) e epg.kanya.io para o guia e os detalhes do canal em tela cheia.", "WorldTV scarica i palinsesti da iptv-org, i.mjh.nz (su GitHub) ed epg.kanya.io per la guida e le informazioni del canale a schermo intero.", "WorldTV downloads listings from iptv-org, i.mjh.nz (on GitHub) and epg.kanya.io for the Guide and full-screen channel info.");
        m("Over the internet", "Por internet", "Sur Internet", "Über das Internet", "Pela internet", "Su Internet", "Over the internet");
        m("Channel lists come from iptv-org and radio-browser.info, which also receives your radio searches. Streams and logos come from their own servers, program guides from GitHub and epg.kanya.io, updates from GitHub. Like any website, they can see your internet address.", "Las listas vienen de iptv-org y radio-browser.info, que también recibe tus búsquedas de radio. Las emisiones y logos vienen de sus propios servidores; las guías de programación, de GitHub y epg.kanya.io; las actualizaciones, de GitHub. Como cualquier web, pueden ver tu dirección de internet.", "Les listes viennent d'iptv-org et de radio-browser.info, qui reçoit aussi vos recherches de radios. Les flux et logos viennent de leurs propres serveurs, les guides des programmes de GitHub et d'epg.kanya.io, les mises à jour de GitHub. Comme tout site web, ils peuvent voir votre adresse Internet.", "Senderlisten kommen von iptv-org und radio-browser.info, das auch deine Radiosuchen erhält. Streams und Logos kommen von ihren eigenen Servern, Programmübersichten von GitHub und epg.kanya.io, Updates von GitHub. Wie jede Website können sie deine Internetadresse sehen.", "As listas vêm do iptv-org e do radio-browser.info, que também recebe suas buscas de rádio. Transmissões e logos vêm dos próprios servidores; guias de programação, do GitHub e do epg.kanya.io; atualizações, do GitHub. Como qualquer site, eles podem ver seu endereço de internet.", "Gli elenchi vengono da iptv-org e radio-browser.info, che riceve anche le tue ricerche radio. Flussi e loghi vengono dai rispettivi server, le guide TV da GitHub ed epg.kanya.io, gli aggiornamenti da GitHub. Come ogni sito, possono vedere il tuo indirizzo Internet.", "Channel lists come from iptv-org and radio-browser.info, which also receives your radio searches. Streams and logos come from their own servers, program guides from GitHub and epg.kanya.io, updates from GitHub. Like any website, they can see your internet address.");
        m("On your home network", "En tu red doméstica", "Sur votre réseau domestique", "In deinem Heimnetz", "Na sua rede doméstica", "Sulla tua rete di casa", "On your home network");
        m("While WorldTV is open, any device at home can use the companion website: see stats and Recent, change settings, add channels and download backups.",
                "Mientras WorldTV está abierto, cualquier dispositivo de casa puede usar el sitio web complementario: ver las estadísticas y Recientes, cambiar los ajustes, añadir canales y descargar copias de seguridad.",
                "Quand WorldTV est ouvert, tout appareil de la maison peut utiliser le site web compagnon : voir les statistiques et Récents, modifier les réglages, ajouter des chaînes et télécharger des sauvegardes.",
                "Solange WorldTV offen ist, kann jedes Gerät im Heimnetz die Begleit-Website nutzen: Statistiken und Zuletzt gesehen ansehen, Einstellungen ändern, Sender hinzufügen und Backups herunterladen.",
                "Enquanto o WorldTV está aberto, qualquer aparelho da casa pode usar o site complementar: ver as estatísticas e Recentes, mudar as configurações, adicionar canais e baixar backups.",
                "Quando WorldTV è aperto, ogni dispositivo di casa può usare il sito web associato: vedere statistiche e Recenti, cambiare le impostazioni, aggiungere canali e scaricare i backup.",
                "Όσο το WorldTV είναι ανοικτό, οποιαδήποτε συσκευή στο σπίτι μπορεί να χρησιμοποιήσει τον συμπληρωματικό ιστότοπο: να δείτε στατιστικά και Πρόσφατα, να αλλάξετε ρυθμίσεις, να προσθέσετε κανάλια και να κατεβάσετε αντίγραφα ασφαλείας.");
        m("Other TVs with WorldTV at home can see this TV's name, model and number of groups. They get or replace its setup only after you choose Allow on this TV.",
                "Otros televisores de casa con WorldTV pueden ver el nombre, el modelo y el número de grupos de este televisor. Solo reciben o reemplazan su configuración después de que elijas Permitir en este televisor.",
                "Les autres téléviseurs de la maison avec WorldTV peuvent voir le nom, le modèle et le nombre de groupes de ce téléviseur. Ils ne reçoivent ou ne remplacent sa configuration qu'après que vous avez choisi Autoriser sur ce téléviseur.",
                "Andere Fernseher im Heimnetz mit WorldTV sehen Name, Modell und Anzahl der Gruppen dieses Fernsehers. Sie erhalten oder ersetzen seine Einrichtung erst, wenn du auf diesem Fernseher Zulassen wählst.",
                "Outras TVs da casa com o WorldTV podem ver o nome, o modelo e o número de grupos desta TV. Elas só recebem ou substituem a configuração dela depois que você escolhe Permitir nesta TV.",
                "Gli altri televisori di casa con WorldTV possono vedere nome, modello e numero di gruppi di questo televisore. Ne ricevono o sostituiscono la configurazione solo dopo che hai scelto Consenti su questo televisore.",
                "Άλλες τηλεοράσεις με το WorldTV στο σπίτι μπορούν να δουν το όνομα, το μοντέλο και τον αριθμό ομάδων αυτής της τηλεόρασης. Λαμβάνουν ή αντικαθιστούν τη ρύθμισή της μόνο αφού επιλέξεις Επιτρέπεται σε αυτή την τηλεόραση.");
        m("WorldTV hosts no video or audio; it only plays publicly listed streams.", "WorldTV no aloja vídeo ni audio; solo reproduce fuentes públicas.", "WorldTV n'héberge ni vidéo ni audio ; il lit seulement des flux publics.", "WorldTV hostet weder Video noch Audio, sondern spielt nur öffentlich gelistete Streams.", "O WorldTV não hospeda vídeo nem áudio; só toca transmissões públicas.", "WorldTV non ospita video né audio; riproduce solo flussi pubblici.", "WorldTV hosts no video or audio; it only plays publicly listed streams.");

        // ---- TV categories (iptv-org)
        m("Animation", "Animación", "Animation", "Animation", "Animação", "Animazione", "Animation");
        m("Auto", "Motor", "Auto", "Auto", "Automóveis", "Motori", "Auto");
        m("Business", "Negocios", "Économie", "Wirtschaft", "Negócios", "Economia", "Οικονομικά");

        m("Classic", "Clásicos", "Classiques", "Klassiker", "Clássicos", "Classici", "Classic");
        m("Comedy", "Comedia", "Comédie", "Comedy", "Comédia", "Commedia", "Κωμωδία");

        m("Cooking", "Cocina", "Cuisine", "Kochen", "Culinária", "Cucina", "Cooking");
        m("Culture", "Cultura", "Culture", "Kultur", "Cultura", "Cultura", "Culture");
        m("Documentary", "Documentales", "Documentaires", "Dokumentationen", "Documentários", "Documentari", "Ντοκιμαντέρ");

        m("Education", "Educación", "Éducation", "Bildung", "Educação", "Istruzione", "Εκπαίδευση");

        m("Entertainment", "Entretenimiento", "Divertissement", "Unterhaltung", "Entretenimento", "Intrattenimento", "Ψυχαγωγία");

        m("Family", "Familia", "Famille", "Familie", "Família", "Famiglia", "Οικογένεια");

        m("General", "Generalistas", "Généralistes", "Allgemein", "Variedades", "Generalisti", "General");
        m("Interactive", "Interactivos", "Interactif", "Interaktiv", "Interativos", "Interattivi", "Interactive");
        m("Kids", "Infantil", "Jeunesse", "Kinder", "Infantil", "Bambini", "Παιδικά");

        m("Legislative", "Legislativo", "Parlementaire", "Parlament", "Legislativo", "Parlamento", "Legislative");
        m("Lifestyle", "Estilo de vida", "Art de vivre", "Lifestyle", "Estilo de vida", "Lifestyle", "Lifestyle");

        m("Movies", "Películas", "Films", "Filme", "Filmes", "Film", "Ταινίες");

        m("Music", "Música", "Musique", "Musik", "Música", "Musica", "Μουσική");

        m("News", "Noticias", "Infos", "Nachrichten", "Notícias", "Notizie", "Ειδήσεις");

        m("Outdoor", "Aire libre", "Plein air", "Outdoor", "Ar livre", "All'aperto", "Outdoor");
        m("Public", "Públicos", "Service public", "Öffentlich-rechtlich", "Públicos", "Servizio pubblico", "Δημόσια");

        m("Relax", "Relax", "Détente", "Entspannung", "Relaxar", "Relax", "Relax");
        m("Religious", "Religión", "Religion", "Religion", "Religião", "Religione", "Θρησκευτικά");

        m("Science", "Ciencia", "Sciences", "Wissenschaft", "Ciência", "Scienza", "Επιστήμη");

        m("Series", "Series", "Séries", "Serien", "Séries", "Serie", "Series");
        m("Shop", "Compras", "Téléachat", "Shopping", "Compras", "Televendite", "Αγορές");

        m("Sports", "Deportes", "Sport", "Sport", "Esportes", "Sport", "Αθλητικά");

        m("Travel", "Viajes", "Voyage", "Reisen", "Viagem", "Viaggi", "Ταξίδια");

        m("Weather", "El tiempo", "Météo", "Wetter", "Tempo", "Meteo", "Καιρός");


        // ---- Radio genres (News, Sports and Kids are shared with the TV categories above)
        m("Talk", "Tertulia", "Débats", "Talk", "Programas falados", "Talk", "Ομιλία");

        m("Pop", "Pop", "Pop", "Pop", "Pop", "Pop", "Pop");
        m("Hits & top 40", "Éxitos y top 40", "Tubes et top 40", "Hits & Top 40", "Sucessos e top 40", "Successi e top 40", "Hits & top 40");
        m("Rock", "Rock", "Rock", "Rock", "Rock", "Rock", "Rock");
        m("Metal", "Metal", "Métal", "Metal", "Metal", "Metal", "Metal");
        m("Country music", "Música country", "Country", "Country", "Música country", "Musica country", "Country music");
        m("Oldies & classics", "Clásicos de siempre", "Rétro et classiques", "Oldies & Klassiker", "Antigas e clássicas", "Oldies e classici", "Oldies & classics");
        m("Dance & electronic", "Dance y electrónica", "Dance et électro", "Dance & Elektro", "Dance e eletrônica", "Dance ed elettronica", "Dance & electronic");
        m("Hip-hop & rap", "Hip-hop y rap", "Hip-hop et rap", "Hip-Hop & Rap", "Hip-hop e rap", "Hip-hop e rap", "Hip-hop & rap");
        m("R&B & soul", "R&B y soul", "R&B et soul", "R&B & Soul", "R&B e soul", "R&B e soul", "R&B & soul");
        m("Jazz", "Jazz", "Jazz", "Jazz", "Jazz", "Jazz", "Τζαζ");

        m("Blues", "Blues", "Blues", "Blues", "Blues", "Blues", "Μπλουζ");

        m("Classical", "Clásica", "Classique", "Klassik", "Clássica", "Classica", "Κλασική");

        m("Latin", "Latina", "Latino", "Latin", "Latina", "Latina", "Λάτιν");

        m("Reggae", "Reggae", "Reggae", "Reggae", "Reggae", "Reggae", "Ρεγκαΐ");

        m("Christian & gospel", "Cristiana y gospel", "Chrétienne et gospel", "Christlich & Gospel", "Cristã e gospel", "Cristiana e gospel", "Christian & gospel");
        m("Chill & lounge", "Chill y lounge", "Chill et lounge", "Chill & Lounge", "Chill e lounge", "Chill e lounge", "Chill & lounge");
        m("World & folk", "Músicas del mundo y folk", "Musiques du monde et folk", "Weltmusik & Folk", "Música do mundo e folk", "World e folk", "World & folk");

        I18nAsia.load();
    }

    private I18n() {
    }
}
