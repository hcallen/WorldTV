package app.worldtv;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** The licenses of WorldTV and of the open-source parts in it (owner, 2026-12-29), whole, as files in the app: they are there offline too. */
final class Licenses {
    /** What each is for, a name in every language alike, and its file in assets/licenses. */
    static final String[][] ALL = {
            {"WorldTV (PolyForm Noncommercial 1.0.0)", "worldtv.txt"},
            {"AndroidX, Media3, Material icons, Guava, Kotlin, JSpecify (Apache 2.0)", "apache-2.0.txt"},
            {"FFmpeg (LGPL 2.1)", "ffmpeg-lgpl-2.1.txt"},
            {"QR Code generator (MIT)", "qr-code-generator-mit.txt"}};

    /** Opens one of the app's files. */
    interface Files {
        InputStream open(String path) throws IOException;
    }

    private Licenses() {
    }

    static String text(Files files, int which) throws IOException {
        try (InputStream in = files.open("licenses/" + ALL[which][1])) {
            String text = new String(Util.readAll(in, 1024 * 1024), StandardCharsets.UTF_8);
            return which == 0 ? plain(text, null) : text; // WorldTV's own is the repository's LICENSE.md
        }
    }

    /** WorldTV's license as the TV shows it: its headings are the {start, end} added to headings. */
    static String own(Files files, List<int[]> headings) throws IOException {
        try (InputStream in = files.open("licenses/" + ALL[0][1])) {
            return plain(new String(Util.readAll(in, 1024 * 1024), StandardCharsets.UTF_8), headings);
        }
    }

    /** A Markdown text without its marks, every word as it is (owner, 2026-12-29); where its headings are goes in headings, if any. */
    static String plain(String markdown, List<int[]> headings) {
        StringBuilder out = new StringBuilder();
        for (String line : markdown.split("\n", -1)) {
            boolean heading = line.matches("#+ .*");
            String words = line.replaceFirst("^(#+|>) ", "").replaceAll("\\[([^\\]]*)]\\([^)]*\\)", "$1")
                    .replaceAll("<(https?://[^>]*)>", "$1").replaceAll("\\*+|`", "").replaceAll("(?<=\\S)  +", " ");
            if (heading && headings != null) headings.add(new int[]{out.length(), out.length() + words.length()});
            out.append(words).append('\n');
        }
        out.setLength(out.length() - 1);
        return out.toString();
    }

    /** All of them one after another, for the website. */
    static String all(Files files) throws IOException {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < ALL.length; i++) {
            out.append(i == 0 ? "" : "\n\n").append("======== ").append(ALL[i][0]).append(" ========\n\n").append(text(files, i));
        }
        return out.toString();
    }
}
