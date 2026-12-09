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
    static final String[] CODES = {"auto", "en", "es", "fr", "de", "pt", "it"};
    static final String[] NAMES = {"Device language", "English", "Español", "Français", "Deutsch", "Português", "Italiano"};

    private static final String[] COLUMNS = {"es", "fr", "de", "pt", "it"};
    private static final Map<String, String[]> T = new HashMap<>();
    private static int col = -1; // -1 = English
    private static Locale locale = Locale.ENGLISH;
    private static Collator collator = Collator.getInstance(Locale.ENGLISH);

    static synchronized void set(String code) {
        String lang = code == null || code.equals("auto") ? Locale.getDefault().getLanguage() : code;
        col = -1;
        for (int i = 0; i < COLUMNS.length; i++) if (COLUMNS[i].equals(lang)) col = i;
        locale = col < 0 ? Locale.ENGLISH : new Locale(COLUMNS[col]);
        collator = Collator.getInstance(locale);
        collator.setStrength(Collator.PRIMARY); // ignore case and accents when sorting
    }

    static Locale locale() {
        return locale;
    }

    static String t(String en) {
        if (col < 0) return en;
        String[] tr = T.get(en);
        return tr != null && tr[col] != null ? tr[col] : en;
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

    /** A country's name in the menu language, or the fallback when Android doesn't know the code. */
    static String country(String code, String fallback) {
        if (col < 0 || code == null || code.length() != 2) return fallback;
        String c = code.equalsIgnoreCase("UK") ? "GB" : code.toUpperCase(Locale.ROOT);
        String n = new Locale("", c).getDisplayCountry(locale);
        return n.isEmpty() || n.equalsIgnoreCase(c) ? fallback : n;
    }

    /** The English country name, so English searches keep working in any language. */
    static String countryEnglish(String code) {
        if (code == null || code.length() != 2) return "";
        String c = code.equalsIgnoreCase("UK") ? "GB" : code.toUpperCase(Locale.ROOT);
        String n = new Locale("", c).getDisplayCountry(Locale.ENGLISH);
        return n.equalsIgnoreCase(c) ? "" : n;
    }

    /** Well-known former or informal names, so searching "turkey" finds Türkiye, "holland" the Netherlands, etc. */
    private static final Map<String, String> ALIASES = new HashMap<>();

    static {
        ALIASES.put("TR", "turkey turkiye");
        ALIASES.put("CZ", "czech republic czechia");
        ALIASES.put("SZ", "swaziland");
        ALIASES.put("CI", "ivory coast cote d'ivoire");
        ALIASES.put("MK", "macedonia");
        ALIASES.put("MM", "burma");
        ALIASES.put("CV", "cape verde");
        ALIASES.put("TL", "east timor");
        ALIASES.put("NL", "holland");
        ALIASES.put("GB", "uk britain great britain england scotland wales");
        ALIASES.put("UK", "uk britain great britain england scotland wales");
        ALIASES.put("US", "usa america united states of america");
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

    static String aliases(String code) {
        String a = code == null ? null : ALIASES.get(code.toUpperCase(Locale.ROOT));
        return a == null ? "" : a;
    }

    static synchronized int compare(String a, String b) {
        return collator.compare(a, b);
    }

    private static void m(String en, String es, String fr, String de, String pt, String it) {
        T.put(en, new String[]{es, fr, de, pt, it});
    }

    static {
        // ---- Menu and guide
        m("Radio", "Radio", "Radio", "Radio", "Rádio", "Radio");
        m("Favorites", "Favoritos", "Favoris", "Favoriten", "Favoritos", "Preferiti");
        m("Recent", "Recientes", "Récents", "Zuletzt gesehen", "Recentes", "Recenti");
        m("Nothing here yet.\nChannels you watch show up here.", "Aún no hay nada.\nAquí aparecerán los canales que veas.", "Rien pour l'instant.\nLes chaînes que vous regardez apparaîtront ici.", "Noch nichts hier.\nHier erscheinen Sender, die du ansiehst.", "Nada aqui ainda.\nOs canais que você assistir aparecem aqui.", "Ancora niente.\nQui compariranno i canali che guardi.");
        m("Nothing here yet.\nStations you listen to show up here.", "Aún no hay nada.\nAquí aparecerán las emisoras que escuches.", "Rien pour l'instant.\nLes stations que vous écoutez apparaîtront ici.", "Noch nichts hier.\nHier erscheinen Sender, die du hörst.", "Nada aqui ainda.\nAs estações que você ouvir aparecem aqui.", "Ancora niente.\nQui compariranno le stazioni che ascolti.");
        m("Recently played", "Reproducidos recientemente", "Lus récemment", "Zuletzt gespielt", "Tocados recentemente", "Riprodotti di recente");
        m("How many to remember, for TV and for radio", "Cuántos recordar, para TV y para radio", "Combien en garder, pour la TV et pour la radio", "Wie viele gemerkt werden, je für TV und Radio", "Quantos lembrar, para TV e para rádio", "Quanti ricordarne, per TV e per radio");
        m("Clear recently played", "Borrar reproducidos recientemente", "Effacer l'historique", "Verlauf löschen", "Limpar os recentes", "Cancella i recenti");
        m("Removes %d recently played channels and stations", "Quita %d canales y emisoras recientes", "Retire %d chaînes et stations récentes", "Entfernt %d zuletzt gespielte Sender", "Remove %d canais e estações recentes", "Rimuove %d canali e stazioni recenti");
        m("Nothing played yet", "Aún no se ha reproducido nada", "Rien n'a encore été lu", "Noch nichts abgespielt", "Nada tocado ainda", "Ancora niente riprodotto");
        m("Recently played cleared", "Recientes borrados", "Historique effacé", "Verlauf gelöscht", "Recentes limpos", "Recenti cancellati");
        m("Search", "Buscar", "Rechercher", "Suche", "Pesquisar", "Cerca");
        m("Globe", "Globo", "Globe", "Globus", "Globo", "Globo");
        m("Random channel", "Canal al azar", "Chaîne au hasard", "Zufälliger Sender", "Canal aleatório", "Canale a caso");
        m("Random station", "Emisora al azar", "Station au hasard", "Zufälliger Sender", "Estação aleatória", "Stazione a caso");
        m("Popular worldwide", "Populares en el mundo", "Populaires dans le monde", "Weltweit beliebt", "Populares no mundo", "Popolari nel mondo");
        m("Settings", "Ajustes", "Paramètres", "Einstellungen", "Configurações", "Impostazioni");
        m("Refresh channel list", "Actualizar la lista de canales", "Actualiser la liste des chaînes", "Senderliste aktualisieren", "Atualizar a lista de canais", "Aggiorna l'elenco dei canali");
        m("Refresh stations", "Actualizar emisoras", "Actualiser les stations", "Sender aktualisieren", "Atualizar estações", "Aggiorna le stazioni");
        m("TV channels by country", "Canales de TV por país", "Chaînes TV par pays", "TV-Sender nach Land", "Canais de TV por país", "Canali TV per paese");
        m("TV channels by category", "Canales de TV por categoría", "Chaînes TV par catégorie", "TV-Sender nach Kategorie", "Canais de TV por categoria", "Canali TV per categoria");
        m("Radio stations by country", "Emisoras de radio por país", "Stations de radio par pays", "Radiosender nach Land", "Estações de rádio por país", "Stazioni radio per paese");
        m("Other / unsorted", "Otros / sin clasificar", "Autres / non classés", "Sonstige / unsortiert", "Outros / sem classificação", "Altro / non classificati");
        m("Type a name…", "Escribe un nombre…", "Tapez un nom…", "Namen eingeben…", "Digite um nome…", "Scrivi un nome…");
        m("Nothing playing", "No se reproduce nada", "Rien en lecture", "Es läuft nichts", "Nada tocando", "Niente in riproduzione");
        m("Pick a channel", "Elige un canal", "Choisissez une chaîne", "Wähle einen Sender", "Escolha um canal", "Scegli un canale");
        m("OK  ·  play, then full screen", "OK  ·  reproducir, luego pantalla completa", "OK  ·  lire, puis plein écran", "OK  ·  abspielen, dann Vollbild", "OK  ·  tocar, depois tela cheia", "OK  ·  riproduci, poi schermo intero");
        m("←  ·  show the menu, again for search", "←  ·  mostrar el menú, otra vez para buscar", "←  ·  afficher le menu, encore pour rechercher", "←  ·  Menü zeigen, nochmal für Suche", "←  ·  mostrar o menu, de novo para pesquisar", "←  ·  mostra il menu, ancora per cercare");
        m("Hold ↑  ·  jump to the TV / Radio switch", "Mantén ↑  ·  ir al selector TV / Radio", "↑ maintenu  ·  aller au choix TV / Radio", "↑ halten  ·  zum TV-/Radio-Schalter", "Segure ↑  ·  ir ao seletor TV / Rádio", "Tieni premuto ↑  ·  vai al selettore TV / Radio");
        m("BACK in the menu  ·  🌍 globe", "ATRÁS en el menú  ·  🌍 globo", "RETOUR dans le menu  ·  🌍 globe", "ZURÜCK im Menü  ·  🌍 Globus", "VOLTAR no menu  ·  🌍 globo", "INDIETRO nel menu  ·  🌍 globo");
        m("Hold OK  ·  add / remove favorite", "Mantén OK  ·  añadir / quitar favorito", "OK maintenu  ·  ajouter / retirer des favoris", "OK halten  ·  Favorit hinzufügen / entfernen", "Segure OK  ·  adicionar / remover favorito", "Tieni premuto OK  ·  aggiungi / togli preferito");
        m("↑ ↓ in full screen  ·  change channel", "↑ ↓ en pantalla completa  ·  cambiar de canal", "↑ ↓ en plein écran  ·  changer de chaîne", "↑ ↓ im Vollbild  ·  Sender wechseln", "↑ ↓ em tela cheia  ·  mudar de canal", "↑ ↓ a schermo intero  ·  cambia canale");
        m("BACK  ·  return to the guide", "ATRÁS  ·  volver a la guía", "RETOUR  ·  revenir au guide", "ZURÜCK  ·  zurück zur Übersicht", "VOLTAR  ·  voltar ao guia", "INDIETRO  ·  torna alla guida");
        m("Streams: iptv-org community list and radio-browser.info. WorldTV hosts no video; some channels may be offline or region-locked.",
                "Fuentes: lista comunitaria de iptv-org y radio-browser.info. WorldTV no aloja vídeo; algunos canales pueden estar caídos o bloqueados en tu región.",
                "Sources : liste communautaire iptv-org et radio-browser.info. WorldTV n'héberge aucune vidéo ; certaines chaînes peuvent être hors ligne ou bloquées dans votre région.",
                "Quellen: Community-Liste von iptv-org und radio-browser.info. WorldTV hostet keine Videos; manche Sender sind evtl. offline oder in deiner Region gesperrt.",
                "Fontes: lista da comunidade iptv-org e radio-browser.info. O WorldTV não hospeda vídeo; alguns canais podem estar fora do ar ou bloqueados na sua região.",
                "Fonti: elenco della comunità iptv-org e radio-browser.info. WorldTV non ospita video; alcuni canali possono essere offline o bloccati nella tua zona.");
        m("Country", "País", "Pays", "Land", "País", "Paese");
        m("OK to open", "OK para abrir", "OK pour ouvrir", "OK zum Öffnen", "OK para abrir", "OK per aprire");
        m("1 channel", "1 canal", "1 chaîne", "1 Sender", "1 canal", "1 canale");
        m("%d channels", "%d canales", "%d chaînes", "%d Sender", "%d canais", "%d canali");
        m("1 station", "1 emisora", "1 station", "1 Sender", "1 estação", "1 stazione");
        m("%d stations", "%d emisoras", "%d stations", "%d Sender", "%d estações", "%d stazioni");
        m("1 country", "1 país", "1 pays", "1 Land", "1 país", "1 paese");
        m("%d countries", "%d países", "%d pays", "%d Länder", "%d países", "%d paesi");
        m("loading more…", "cargando más…", "chargement…", "lädt weitere…", "carregando mais…", "caricamento…");
        m("All", "Todo", "Tout", "Alle", "Tudo", "Tutti");
        m("Other", "Otros", "Autres", "Sonstige", "Outros", "Altro");
        m("Loading…", "Cargando…", "Chargement…", "Wird geladen…", "Carregando…", "Caricamento…");

        // ---- Mode switch
        m("Live TV", "TV en directo", "TV en direct", "Live-TV", "TV ao vivo", "TV in diretta");
        m("Now browsing live TV channels from every country", "Ahora ves canales de TV en directo de todos los países", "Vous parcourez les chaînes TV en direct de tous les pays", "Du siehst jetzt Live-TV-Sender aus allen Ländern", "Agora você vê canais de TV ao vivo de todos os países", "Ora stai sfogliando i canali TV in diretta di tutti i paesi");
        m("Now browsing internet radio stations from every country", "Ahora ves emisoras de radio por internet de todos los países", "Vous parcourez les radios internet de tous les pays", "Du siehst jetzt Internetradiosender aus allen Ländern", "Agora você vê estações de rádio online de todos os países", "Ora stai sfogliando le radio online di tutti i paesi");
        m("“%s” keeps playing until you pick a channel", "«%s» sigue sonando hasta que elijas un canal", "« %s » continue jusqu'à ce que vous choisissiez une chaîne", "„%s“ läuft weiter, bis du einen Sender wählst", "“%s” continua tocando até você escolher um canal", "«%s» continua finché non scegli un canale");
        m("“%s” keeps playing until you pick a station", "«%s» sigue sonando hasta que elijas una emisora", "« %s » continue jusqu'à ce que vous choisissiez une station", "„%s“ läuft weiter, bis du einen Sender wählst", "“%s” continua tocando até você escolher uma estação", "«%s» continua finché non scegli una stazione");

        // ---- Loading, empty and error messages
        m("TV channels", "Canales de TV", "Chaînes TV", "TV-Sender", "Canais de TV", "Canali TV");
        m("Loading the channel list…\nThe first launch takes a little longer.", "Cargando la lista de canales…\nLa primera vez tarda un poco más.", "Chargement de la liste des chaînes…\nLe premier lancement est un peu plus long.", "Senderliste wird geladen…\nDer erste Start dauert etwas länger.", "Carregando a lista de canais…\nA primeira vez demora um pouco mais.", "Caricamento dell'elenco dei canali…\nIl primo avvio richiede un po' più di tempo.");
        m("Couldn't load the channel list.", "No se pudo cargar la lista de canales.", "Impossible de charger la liste des chaînes.", "Die Senderliste konnte nicht geladen werden.", "Não foi possível carregar a lista de canais.", "Impossibile caricare l'elenco dei canali.");
        m("Check the internet connection, then choose “Refresh channel list”.", "Revisa la conexión a internet y elige «Actualizar la lista de canales».", "Vérifiez la connexion internet, puis choisissez « Actualiser la liste des chaînes ».", "Prüfe die Internetverbindung und wähle dann „Senderliste aktualisieren“.", "Verifique a conexão com a internet e escolha “Atualizar a lista de canais”.", "Controlla la connessione a internet, poi scegli «Aggiorna l'elenco dei canali».");
        m("Loading radio stations…", "Cargando emisoras…", "Chargement des stations…", "Radiosender werden geladen…", "Carregando estações…", "Caricamento delle stazioni…");
        m("Sorting channels…", "Ordenando canales…", "Tri des chaînes…", "Sender werden sortiert…", "Organizando canais…", "Ordinamento dei canali…");
        m("Downloading the channel list (%s)…", "Descargando la lista de canales (%s)…", "Téléchargement de la liste des chaînes (%s)…", "Senderliste wird heruntergeladen (%s)…", "Baixando a lista de canais (%s)…", "Download dell'elenco dei canali (%s)…");
        m("No favorites yet.\nHold OK on a channel to add it here.", "Aún no hay favoritos.\nMantén OK en un canal para añadirlo aquí.", "Pas encore de favoris.\nMaintenez OK sur une chaîne pour l'ajouter ici.", "Noch keine Favoriten.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Nenhum favorito ainda.\nSegure OK em um canal para adicioná-lo aqui.", "Nessun preferito.\nTieni premuto OK su un canale per aggiungerlo qui.");
        m("No favorites yet.\nHold OK on a station to add it here.", "Aún no hay favoritos.\nMantén OK en una emisora para añadirla aquí.", "Pas encore de favoris.\nMaintenez OK sur une station pour l'ajouter ici.", "Noch keine Favoriten.\nHalte OK auf einem Sender gedrückt, um ihn hinzuzufügen.", "Nenhum favorito ainda.\nSegure OK em uma estação para adicioná-la aqui.", "Nessun preferito.\nTieni premuto OK su una stazione per aggiungerla qui.");
        m("No stations found.", "No se encontraron emisoras.", "Aucune station trouvée.", "Keine Sender gefunden.", "Nenhuma estação encontrada.", "Nessuna stazione trovata.");
        m("No channels here.", "No hay canales aquí.", "Aucune chaîne ici.", "Hier gibt es keine Sender.", "Nenhum canal aqui.", "Nessun canale qui.");
        m("No stations here.", "No hay emisoras aquí.", "Aucune station ici.", "Hier gibt es keine Sender.", "Nenhuma estação aqui.", "Nessuna stazione qui.");
        m("Couldn't load this list.\nCheck the internet connection and try again.", "No se pudo cargar esta lista.\nRevisa la conexión a internet e inténtalo de nuevo.", "Impossible de charger cette liste.\nVérifiez la connexion internet et réessayez.", "Diese Liste konnte nicht geladen werden.\nPrüfe die Internetverbindung und versuche es erneut.", "Não foi possível carregar esta lista.\nVerifique a conexão com a internet e tente de novo.", "Impossibile caricare questo elenco.\nControlla la connessione a internet e riprova.");
        m("Type a station or country name, then press Search.", "Escribe el nombre de una emisora o país y pulsa Buscar.", "Tapez le nom d'une station ou d'un pays, puis appuyez sur Rechercher.", "Gib einen Sender- oder Ländernamen ein und drücke Suchen.", "Digite o nome de uma estação ou país e pressione Pesquisar.", "Scrivi il nome di una stazione o di un paese, poi premi Cerca.");
        m("Type part of a channel or country name.", "Escribe parte del nombre de un canal o país.", "Tapez une partie du nom d'une chaîne ou d'un pays.", "Gib einen Teil eines Sender- oder Ländernamens ein.", "Digite parte do nome de um canal ou país.", "Scrivi parte del nome di un canale o di un paese.");
        m("No stations match “%s”.", "Ninguna emisora coincide con «%s».", "Aucune station ne correspond à « %s ».", "Keine Sender passen zu „%s“.", "Nenhuma estação corresponde a “%s”.", "Nessuna stazione corrisponde a «%s».");
        m("No channels or countries match “%s”.", "Ningún canal ni país coincide con «%s».", "Aucune chaîne ni aucun pays ne correspond à « %s ».", "Keine Sender oder Länder passen zu „%s“.", "Nenhum canal ou país corresponde a “%s”.", "Nessun canale o paese corrisponde a «%s».");
        m("Couldn't load the rest of this list", "No se pudo cargar el resto de la lista", "Impossible de charger la suite de la liste", "Der Rest der Liste konnte nicht geladen werden", "Não foi possível carregar o resto da lista", "Impossibile caricare il resto dell'elenco");
        m("Couldn't reach the radio directory", "No se pudo conectar con el directorio de radio", "Impossible de joindre l'annuaire radio", "Das Radioverzeichnis ist nicht erreichbar", "Não foi possível acessar o diretório de rádio", "Impossibile raggiungere l'elenco delle radio");
        m("The channel list is still loading", "La lista de canales aún se está cargando", "La liste des chaînes est encore en chargement", "Die Senderliste wird noch geladen", "A lista de canais ainda está carregando", "L'elenco dei canali è ancora in caricamento");
        m("The station list is still loading", "La lista de emisoras aún se está cargando", "La liste des stations est encore en chargement", "Die Senderliste wird noch geladen", "A lista de estações ainda está carregando", "L'elenco delle stazioni è ancora in caricamento");
        m("Couldn't load the map", "No se pudo cargar el mapa", "Impossible de charger la carte", "Die Karte konnte nicht geladen werden", "Não foi possível carregar o mapa", "Impossibile caricare la mappa");
        m("Added to favorites", "Añadido a favoritos", "Ajouté aux favoris", "Zu Favoriten hinzugefügt", "Adicionado aos favoritos", "Aggiunto ai preferiti");
        m("Removed from favorites", "Quitado de favoritos", "Retiré des favoris", "Aus Favoriten entfernt", "Removido dos favoritos", "Tolto dai preferiti");

        // ---- Playback
        m("Trying backup stream %d of %d…", "Probando la fuente de respaldo %d de %d…", "Essai du flux de secours %d sur %d…", "Versuche Ersatz-Stream %d von %d…", "Tentando a transmissão reserva %d de %d…", "Provo il flusso di riserva %d di %d…");
        m("This channel isn't working right now.\nIt may be offline or blocked in your region.", "Este canal no funciona ahora mismo.\nPuede estar caído o bloqueado en tu región.", "Cette chaîne ne fonctionne pas pour le moment.\nElle est peut-être hors ligne ou bloquée dans votre région.", "Dieser Sender funktioniert gerade nicht.\nEr ist evtl. offline oder in deiner Region gesperrt.", "Este canal não está funcionando agora.\nPode estar fora do ar ou bloqueado na sua região.", "Questo canale non funziona al momento.\nPotrebbe essere offline o bloccato nella tua zona.");
        m("This station isn't working right now.\nIt may be offline or blocked in your region.", "Esta emisora no funciona ahora mismo.\nPuede estar caída o bloqueada en tu región.", "Cette station ne fonctionne pas pour le moment.\nElle est peut-être hors ligne ou bloquée dans votre région.", "Dieser Sender funktioniert gerade nicht.\nEr ist evtl. offline oder in deiner Region gesperrt.", "Esta estação não está funcionando agora.\nPode estar fora do ar ou bloqueada na sua região.", "Questa stazione non funziona al momento.\nPotrebbe essere offline o bloccata nella tua zona.");
        m("Press ↑ or ↓ for another one.", "Pulsa ↑ o ↓ para otro.", "Appuyez sur ↑ ou ↓ pour en changer.", "Drücke ↑ oder ↓ für einen anderen.", "Pressione ↑ ou ↓ para outro.", "Premi ↑ o ↓ per un altro.");
        m("Paused  ·  press ▶ to resume", "En pausa  ·  pulsa ▶ para continuar", "En pause  ·  appuyez sur ▶ pour reprendre", "Pausiert  ·  ▶ drücken zum Fortsetzen", "Pausado  ·  pressione ▶ para continuar", "In pausa  ·  premi ▶ per riprendere");
        m("Stream %d of %d", "Fuente %d de %d", "Flux %d sur %d", "Stream %d von %d", "Transmissão %d de %d", "Flusso %d di %d");
        m("↑ ↓  change channel", "↑ ↓  cambiar de canal", "↑ ↓  changer de chaîne", "↑ ↓  Sender wechseln", "↑ ↓  mudar de canal", "↑ ↓  cambia canale");
        m("↑ ↓  change station", "↑ ↓  cambiar de emisora", "↑ ↓  changer de station", "↑ ↓  Sender wechseln", "↑ ↓  mudar de estação", "↑ ↓  cambia stazione");
        m("Hold OK  favorite", "Mantén OK  favorito", "OK maintenu  favori", "OK halten  Favorit", "Segure OK  favorito", "Tieni OK  preferito");
        m("BACK  guide", "ATRÁS  guía", "RETOUR  guide", "ZURÜCK  Übersicht", "VOLTAR  guia", "INDIETRO  guida");
        m("region-locked", "bloqueado por región", "bloqué par région", "regional gesperrt", "bloqueado por região", "bloccato per zona");

        // ---- Globe
        m("Pick a country", "Elige un país", "Choisissez un pays", "Wähle ein Land", "Escolha um país", "Scegli un paese");
        m("◀ ▲ ▼ ▶  next country", "◀ ▲ ▼ ▶  país siguiente", "◀ ▲ ▼ ▶  pays suivant", "◀ ▲ ▼ ▶  nächstes Land", "◀ ▲ ▼ ▶  próximo país", "◀ ▲ ▼ ▶  paese successivo");
        m("OK  open   ·   BACK  close", "OK  abrir   ·   ATRÁS  cerrar", "OK  ouvrir   ·   RETOUR  fermer", "OK  öffnen   ·   ZURÜCK  schließen", "OK  abrir   ·   VOLTAR  fechar", "OK  apri   ·   INDIETRO  chiudi");

        // ---- Settings
        m("OK or ← → to change  ·  BACK to close", "OK o ← → para cambiar  ·  ATRÁS para cerrar", "OK ou ← → pour modifier  ·  RETOUR pour fermer", "OK oder ← → zum Ändern  ·  ZURÜCK zum Schließen", "OK ou ← → para mudar  ·  VOLTAR para fechar", "OK o ← → per cambiare  ·  INDIETRO per chiudere");
        m("On", "Sí", "Oui", "An", "Sim", "Sì");
        m("Off", "No", "Non", "Aus", "Não", "No");
        m("Language", "Idioma", "Langue", "Sprache", "Idioma", "Lingua");
        m("Menu language", "Idioma de los menús", "Langue des menus", "Menüsprache", "Idioma dos menus", "Lingua dei menu");
        m("Language for menus and messages", "Idioma de los menús y mensajes", "Langue des menus et des messages", "Sprache für Menüs und Meldungen", "Idioma dos menus e mensagens", "Lingua di menu e messaggi");
        m("Device language", "Idioma del dispositivo", "Langue de l'appareil", "Gerätesprache", "Idioma do aparelho", "Lingua del dispositivo");
        m("Start-up", "Al iniciar", "Démarrage", "Start", "Ao abrir", "Avvio");
        m("Start in", "Empezar en", "Démarrer sur", "Starten mit", "Começar em", "Avvia in");
        m("Which mode WorldTV opens in", "En qué modo se abre WorldTV", "Le mode à l'ouverture de WorldTV", "In welchem Modus WorldTV startet", "Em qual modo o WorldTV abre", "La modalità con cui si apre WorldTV");
        m("Last used", "El último usado", "Le dernier utilisé", "Zuletzt verwendet", "O último usado", "L'ultima usata");
        m("Resume the last channel", "Reanudar el último canal", "Reprendre la dernière chaîne", "Letzten Sender fortsetzen", "Retomar o último canal", "Riprendi l'ultimo canale");
        m("Keep playing what was on when you left", "Sigue con lo que estabas viendo al salir", "Reprend ce qui passait quand vous êtes parti", "Spielt weiter, was beim Beenden lief", "Continua o que estava passando quando você saiu", "Continua ciò che era in onda quando sei uscito");
        m("Start in full screen", "Empezar en pantalla completa", "Démarrer en plein écran", "Im Vollbild starten", "Começar em tela cheia", "Avvia a schermo intero");
        m("When resuming, go straight to full screen", "Al reanudar, ir directo a pantalla completa", "À la reprise, passer directement en plein écran", "Beim Fortsetzen direkt ins Vollbild", "Ao retomar, ir direto para tela cheia", "Alla ripresa, passa subito a schermo intero");
        m("Browsing", "Navegación", "Navigation", "Navigation", "Navegação", "Navigazione");
        m("Fold the menu while browsing", "Plegar el menú al navegar", "Replier le menu pendant la navigation", "Menü beim Blättern einklappen", "Recolher o menu ao navegar", "Chiudi il menu durante la navigazione");
        m("Hide the left menu when you move into a list", "Oculta el menú izquierdo al entrar en una lista", "Masque le menu de gauche quand vous entrez dans une liste", "Blendet das linke Menü in einer Liste aus", "Esconde o menu da esquerda ao entrar em uma lista", "Nasconde il menu a sinistra quando entri in un elenco");
        m("Hide region-locked TV channels", "Ocultar canales bloqueados por región", "Masquer les chaînes bloquées par région", "Regional gesperrte Sender ausblenden", "Ocultar canais bloqueados por região", "Nascondi i canali bloccati per zona");
        m("Channels marked as working only in some countries", "Canales que solo funcionan en algunos países", "Chaînes qui ne fonctionnent que dans certains pays", "Sender, die nur in manchen Ländern funktionieren", "Canais que só funcionam em alguns países", "Canali che funzionano solo in alcuni paesi");
        m("Playback", "Reproducción", "Lecture", "Wiedergabe", "Reprodução", "Riproduzione");
        m("Sound in the preview", "Sonido en la vista previa", "Son dans l'aperçu", "Ton in der Vorschau", "Som na prévia", "Audio nell'anteprima");
        m("Turn off to hear sound only in full screen", "Desactívalo para oír sonido solo en pantalla completa", "Désactivez pour n'avoir le son qu'en plein écran", "Aus: Ton nur im Vollbild", "Desligue para ouvir o som só em tela cheia", "Disattiva per sentire l'audio solo a schermo intero");
        m("Give up on a stream after", "Abandonar una fuente tras", "Abandonner un flux après", "Stream aufgeben nach", "Desistir de uma transmissão após", "Abbandona un flusso dopo");
        m("How long to wait before trying the backup stream", "Cuánto esperar antes de probar la fuente de respaldo", "Délai avant d'essayer le flux de secours", "Wartezeit, bevor der Ersatz-Stream versucht wird", "Quanto esperar antes de tentar a transmissão reserva", "Quanto attendere prima di provare il flusso di riserva");
        m("%d seconds", "%d segundos", "%d secondes", "%d Sekunden", "%d segundos", "%d secondi");
        m("Channel info in full screen", "Info del canal en pantalla completa", "Infos de la chaîne en plein écran", "Senderinfo im Vollbild", "Informações do canal em tela cheia", "Info canale a schermo intero");
        m("How long the name stays up after changing channel", "Cuánto tiempo se ve el nombre al cambiar de canal", "Durée d'affichage du nom après un changement de chaîne", "Wie lange der Name nach dem Umschalten bleibt", "Quanto tempo o nome fica na tela ao mudar de canal", "Per quanto resta il nome dopo il cambio canale");
        m("Data", "Datos", "Données", "Daten", "Dados", "Dati");
        m("Refresh lists", "Actualizar listas", "Actualiser les listes", "Listen aktualisieren", "Atualizar listas", "Aggiorna gli elenchi");
        m("How often the TV and radio lists are downloaded again", "Cada cuánto se vuelven a descargar las listas de TV y radio", "Fréquence de téléchargement des listes TV et radio", "Wie oft die TV- und Radiolisten neu geladen werden", "Com que frequência as listas de TV e rádio são baixadas de novo", "Ogni quanto si riscaricano gli elenchi TV e radio");
        m("Every %d hours", "Cada %d horas", "Toutes les %d heures", "Alle %d Stunden", "A cada %d horas", "Ogni %d ore");
        m("Daily", "A diario", "Chaque jour", "Täglich", "Diariamente", "Ogni giorno");
        m("Every %d days", "Cada %d días", "Tous les %d jours", "Alle %d Tage", "A cada %d dias", "Ogni %d giorni");
        m("Weekly", "Cada semana", "Chaque semaine", "Wöchentlich", "Semanalmente", "Ogni settimana");
        m("Refresh lists now", "Actualizar listas ahora", "Actualiser les listes maintenant", "Listen jetzt aktualisieren", "Atualizar listas agora", "Aggiorna gli elenchi ora");
        m("Download the latest TV channels and radio stations", "Descarga los últimos canales de TV y emisoras de radio", "Télécharge les dernières chaînes TV et stations de radio", "Lädt die neuesten TV- und Radiosender", "Baixa os canais de TV e estações de rádio mais recentes", "Scarica gli ultimi canali TV e stazioni radio");
        m("Refresh", "Actualizar", "Actualiser", "Aktualisieren", "Atualizar", "Aggiorna");
        m("Refreshing the lists…", "Actualizando las listas…", "Actualisation des listes…", "Listen werden aktualisiert…", "Atualizando as listas…", "Aggiornamento degli elenchi…");
        m("Still playing: %s", "Sigue sonando: %s", "Toujours en lecture : %s", "Läuft weiter: %s", "Ainda tocando: %s", "Ancora in riproduzione: %s");
        m("Clear favorites", "Borrar favoritos", "Effacer les favoris", "Favoriten löschen", "Limpar favoritos", "Cancella i preferiti");
        m("No favorites saved", "No hay favoritos guardados", "Aucun favori enregistré", "Keine Favoriten gespeichert", "Nenhum favorito salvo", "Nessun preferito salvato");
        m("Removes all %d TV and radio favorites", "Quita los %d favoritos de TV y radio", "Retire les %d favoris TV et radio", "Entfernt alle %d TV- und Radio-Favoriten", "Remove os %d favoritos de TV e rádio", "Rimuove tutti i %d preferiti TV e radio");
        m("Clear", "Borrar", "Effacer", "Löschen", "Limpar", "Cancella");
        m("Press OK again", "Pulsa OK otra vez", "Appuyez à nouveau sur OK", "Nochmal OK drücken", "Pressione OK de novo", "Premi di nuovo OK");
        m("Favorites cleared", "Favoritos borrados", "Favoris effacés", "Favoriten gelöscht", "Favoritos limpos", "Preferiti cancellati");
        m("TV channels: iptv-org  ·  Radio: radio-browser.info", "Canales de TV: iptv-org  ·  Radio: radio-browser.info", "Chaînes TV : iptv-org  ·  Radio : radio-browser.info", "TV-Sender: iptv-org  ·  Radio: radio-browser.info", "Canais de TV: iptv-org  ·  Rádio: radio-browser.info", "Canali TV: iptv-org  ·  Radio: radio-browser.info");
        m("WorldTV hosts no video or audio; it only plays publicly listed streams.", "WorldTV no aloja vídeo ni audio; solo reproduce fuentes públicas.", "WorldTV n'héberge ni vidéo ni audio ; il lit seulement des flux publics.", "WorldTV hostet weder Video noch Audio, sondern spielt nur öffentlich gelistete Streams.", "O WorldTV não hospeda vídeo nem áudio; só toca transmissões públicas.", "WorldTV non ospita video né audio; riproduce solo flussi pubblici.");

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

        // ---- Radio genres (News, Sports and Kids are shared with the TV categories above)
        m("Talk", "Tertulia", "Débats", "Talk", "Programas falados", "Talk");
        m("Pop", "Pop", "Pop", "Pop", "Pop", "Pop");
        m("Hits & top 40", "Éxitos y top 40", "Tubes et top 40", "Hits & Top 40", "Sucessos e top 40", "Successi e top 40");
        m("Rock", "Rock", "Rock", "Rock", "Rock", "Rock");
        m("Metal", "Metal", "Métal", "Metal", "Metal", "Metal");
        m("Country music", "Música country", "Country", "Country", "Música country", "Musica country");
        m("Oldies & classics", "Clásicos de siempre", "Rétro et classiques", "Oldies & Klassiker", "Antigas e clássicas", "Oldies e classici");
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
    }

    private I18n() {
    }
}
