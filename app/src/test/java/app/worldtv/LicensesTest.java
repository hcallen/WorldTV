package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** The licenses in the app (owner, 2026-12-29): whole, WorldTV's own as in the repository, and one for each part that is in it. */
public class LicensesTest {
    private static final Licenses.Files ASSETS = path -> new FileInputStream("src/main/assets/" + path);

    @Test
    public void eachIsThereWhole() throws Exception {
        assertEquals("WorldTV's own is the repository's", read("../LICENSE.md"), read("src/main/assets/licenses/worldtv.txt"));
        String[] ends = {"", "limitations under the License.", "That's all there is to it!", "other dealings in the Software."};
        for (int i = 1; i < ends.length; i++) assertTrue(Licenses.ALL[i][0], Licenses.text(ASSETS, i).trim().endsWith(ends[i]));
        assertEquals("a file for each, and none forgotten", Licenses.ALL.length, new File("src/main/assets/licenses").list().length);
        String all = Licenses.all(ASSETS);
        for (int i = 0; i < Licenses.ALL.length; i++) assertTrue(all.contains("======== " + Licenses.ALL[i][0] + " ========\n\n" + Licenses.text(ASSETS, i)));
    }

    /** Owner (2026-12-29): WorldTV's license showed its Markdown marks. Every word stays, and the headings are bold on the TV. */
    @Test
    public void worldTvsOwnIsShownWithoutItsMarks() throws Exception {
        java.util.List<int[]> headings = new java.util.ArrayList<>();
        String shown = Licenses.own(ASSETS, headings);
        assertEquals(shown, Licenses.text(ASSETS, 0));
        assertTrue(shown, shown.startsWith("Required Notice: Copyright 2026 hcallen (https://github.com/hcallen/WorldTV)\n\nPolyForm Noncommercial License 1.0.0\n\nhttps://polyformproject.org/licenses/noncommercial/1.0.0\n\nAcceptance\n"));
        assertTrue(shown, shown.contains("distribute the software according to Distribution License and make changes or new works based on the software according to Changes and New Works License."));
        assertTrue(shown, shown.contains("lines beginning with Required Notice: that the licensor"));
        assertTrue(shown, shown.contains("\nRequired Notice: Copyright Yoyodyne, Inc. (http://example.com)\n"));
        assertTrue(shown, !shown.matches("(?s).*([#*`<>\\[\\]]).*"));
        assertEquals("as many headings as in the file", read("../LICENSE.md").split("\n#+ ").length - 1, headings.size());
        for (int[] h : headings) assertTrue((h[0] == 0 || shown.charAt(h[0] - 1) == '\n') && shown.charAt(h[1]) == '\n' && h[1] > h[0]);
    }

    /** The FFmpeg in the app is the one its build script makes: the notice names the same source. */
    @Test
    public void ffmpegsNoticeNamesTheSourceItIsBuiltFrom() throws Exception {
        java.util.regex.Matcher commit = java.util.regex.Pattern.compile("FFMPEG_COMMIT=([0-9a-f]{40})").matcher(read("../tools/build_ffmpeg_decoder.sh"));
        assertTrue(commit.find());
        assertTrue(Licenses.text(ASSETS, 2).contains(commit.group(1)));
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }
}
