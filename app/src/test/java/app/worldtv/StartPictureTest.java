package app.worldtv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What Android shows until WorldTV's first picture is there (owner, 2026-12-29): it is made by tools/make_icons.py, and goes with the app's look. The README's logo, made there too, does as well. */
public class StartPictureTest {
    @Test
    public void itsLogoAndColoursAreTheApps() throws Exception {
        String logo = read("res/drawable/start_logo.xml");
        assertEquals("run tools/make_icons.py", Arrays.asList(LogoDrawable.GLOBE, LogoDrawable.SIGNAL), all(logo, "pathData=\"([^\"]+)\""));
        assertEquals("run tools/make_icons.py", Arrays.asList(hex(Palette.TEXT), hex(Palette.ACCENT)), all(logo, "strokeColor=\"([^\"]+)\""));
        assertEquals("run tools/make_icons.py", Arrays.asList(hex(Palette.BG)), all(read("res/values/colors.xml"), "<color name=\"start\">([^<]+)<"));
        assertEquals("run tools/make_icons.py", Arrays.asList(hex(Palette.ACCENT)), all(read("res/values/colors.xml"), "<color name=\"accent\">([^<]+)<"));
    }

    /** Android 12 cuts the logo off outside a circle two thirds as wide as its picture (found 2026-12-30): the ends of its lines are in it. */
    @Test
    public void theLogoIsWhollyInTheCircleAndroidShows() throws Exception {
        String logo = read("res/drawable/start_logo.xml");
        float scale = Float.parseFloat(all(logo, "scaleX=\"([^\"]+)\"").get(0)), half = Float.parseFloat(all(logo, "strokeWidth=\"([^\"]+)\"").get(0)) / 2;
        assertEquals(Arrays.asList("192"), all(logo, "viewportWidth=\"([^\"]+)\""));
        for (float[] end : new float[][]{{32, 96}, {88, 40}, {88, 152}, {134, 42}, {134, 150}, {153, 96}}) { // the globe's left, top and bottom, the outer wave's ends and middle
            double out = (Math.hypot(end[0] - 96, end[1] - 96) + half) * scale;
            assertTrue(end[0] + "," + end[1] + " is " + out + " from the middle, of 64", out <= 64);
        }
    }

    /** Android's own grey was there for seconds; from Android 12 on it draws the start picture from two entries of its own. */
    @Test
    public void theAppStartsWithItOnEveryAndroid() throws Exception {
        assertEquals(Arrays.asList("WorldTV"), all(read("AndroidManifest.xml"), "android:theme=\"@style/([^\"]+)\""));
        for (String values : new String[]{"values", "values-v31"}) {
            String theme = read("res/" + values + "/themes.xml");
            assertTrue(values, theme.contains("<style name=\"WorldTV\"") && theme.contains("\"android:windowBackground\">@drawable/start<"));
            assertTrue(values + ": the cursor in a text box is Android's green", theme.contains("\"android:colorAccent\">@color/accent<"));
        }
        String splash = read("res/values-v31/themes.xml");
        assertTrue(splash, splash.contains("windowSplashScreenBackground\">@color/start<") && splash.contains("windowSplashScreenAnimatedIcon\">@drawable/start_logo<"));
        String start = read("res/drawable/start.xml");
        assertTrue(start, start.contains("@color/start\"") && start.contains("@drawable/start_logo\""));
    }

    /** The README's logo (owner, 2026-12-31): the app's lines in a circle, with empty room under it, which lifts it level with the name. */
    @Test
    public void theReadmesLogoIsTheAppsInACircle() throws Exception {
        String title = read("../../../README.md").split("\n")[0], logo = read("../../../docs/logo.svg");
        assertTrue(title, title.matches("# <img src=\"docs/logo\\.svg\" .*> WorldTV"));
        assertEquals("run tools/make_icons.py", Arrays.asList(LogoDrawable.GLOBE, LogoDrawable.SIGNAL), all(logo, "<path d=\"([^\"]+)\""));
        assertEquals("a square behind it", Arrays.asList(), all(logo, "(<rect)"));
        float bottom = Float.parseFloat(all(logo, " cy=\"([^\"]+)\"").get(0)) + Float.parseFloat(all(logo, " r=\"([^\"]+)\"").get(0));
        float high = Float.parseFloat(all(logo, "viewBox=\"0 0 192 ([^\"]+)\"").get(0));
        assertTrue("no room under the circle: " + bottom + " of " + high, high - bottom > 20);
    }

    private static String hex(int colour) {
        return String.format("#%06X", colour & 0xFFFFFF);
    }

    private static List<String> all(String text, String pattern) {
        List<String> out = new ArrayList<>();
        for (Matcher m = Pattern.compile(pattern).matcher(text); m.find(); ) out.add(m.group(1));
        return out;
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File("src/main/" + path).toPath()), StandardCharsets.UTF_8);
    }
}
