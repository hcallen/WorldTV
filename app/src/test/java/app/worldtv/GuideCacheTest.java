package app.worldtv;

import org.junit.Test;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

/** A guide file's programs kept on disk come back as they were, and only from a file made the same way. */
public class GuideCacheTest {
    private static final String FILE = "https://example.org/us.xml.gz";
    private static final long DAY = 24L * 60 * 60 * 1000;

    private static File temp() throws IOException {
        return new File(Fakes.tempDir(), "g.bin");
    }

    @Test
    public void aScheduleComesBackAsItWasKept() throws Exception {
        long t = 1_797_000_000_000L;
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 250; i++) longTitle.append((char) ('a' + i % 26));
        Map<String, Guide.Program[]> s = new HashMap<>();
        s.put("A.us@SD", new Guide.Program[]{
                new Guide.Program(t, t + 1_800_000, "News", "Headlines from around the world"),
                new Guide.Program(t + 1_800_000, t + 3_600_000, new String("News"), "")});
        s.put("B.us", new Guide.Program[]{new Guide.Program(t - 600_000, t + 7_200_000, longTitle.toString(), "Ünïcödé ✓")});
        s.put("C.us", new Guide.Program[0]);
        File f = temp();
        Guide.writeSchedule(s, f, FILE, DAY, null);

        Map<String, Guide.Program[]> back = Guide.readSchedule(f, FILE, DAY / 2, null, false); // kept for longer than asked: fine
        assertEquals(3, back.size());
        Guide.Program[] a = back.get("A.us@SD");
        assertEquals(2, a.length);
        assertEquals(t, a[0].start);
        assertEquals(t + 1_800_000, a[0].stop);
        assertEquals("News", a[0].title);
        assertEquals("Headlines from around the world", a[0].description);
        assertEquals(t + 1_800_000, a[1].start);
        assertEquals(t + 3_600_000, a[1].stop);
        assertEquals("", a[1].description);
        assertSame("a show that comes back is kept once", a[0].title, a[1].title);
        Guide.Program b = back.get("B.us")[0];
        assertEquals(t - 600_000, b.start);
        assertEquals(t + 7_200_000, b.stop);
        assertEquals("long titles are cut", longTitle.substring(0, 200), b.title);
        assertEquals("Ünïcödé ✓", b.description);
        assertEquals(0, back.get("C.us").length);

        assertEquals(2, Guide.readSchedule(f, FILE, DAY, null, false).get("A.us@SD").length); // exactly as far ahead
        assertOutdated(f, FILE, DAY + 1); // kept for a shorter time than asked for now
        assertOutdated(f, "https://example.org/other.xml", DAY); // another file's programs
    }

    /** A file kept by WorldTV 1.3.5 and before, whose layout differs: read as outdated, never misread. */
    @Test
    public void aScheduleKeptTheOldWayIsOutdated() throws Exception {
        File f = temp();
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            out.writeInt(5); // the old format
            out.writeUTF(FILE);
            out.writeLong(DAY);
            out.writeInt(0); // none of the channels WorldTV knows were in it
        }
        assertOutdated(f, FILE, DAY);
    }

    @Test
    public void aScheduleCutShortIsNotUsed() throws Exception {
        Map<String, Guide.Program[]> s = new HashMap<>();
        s.put("A.us", new Guide.Program[]{new Guide.Program(1000, 2000, "News")});
        File f = temp();
        Guide.writeSchedule(s, f, FILE, DAY, null);
        byte[] all = Files.readAllBytes(f.toPath());
        Files.write(f.toPath(), java.util.Arrays.copyOf(all, all.length - 2));
        try {
            Guide.readSchedule(f, FILE, DAY, null, false);
            fail("a file cut short was read");
        } catch (IOException expected) {
            // downloaded again
        }
    }

    /**
     * Once an index is read, the programs kept of guide files it no longer names are deleted; those of the files it
     * names stay however old (they are shown while a download fails), and nothing else in the folder is touched.
     */
    @Test
    public void programsKeptOfGuidesTheIndexNoLongerNamesAreDeleted() throws Exception {
        File dir = Fakes.tempDir();
        String a = "https://example.org/a.xml", b = "https://example.org/b.xml.gz", dropped = "https://example.org/gone.xml";
        Files.write(new File(dir, "guides.txt").toPath(), ("Alpha.us\tSD\t" + a + "\tA1\n" + "Bravo.us\t\t" + b + "\tB1\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Guide g = new Guide(dir);
        try {
            Map<String, Guide.Program[]> s = new HashMap<>();
            s.put("A1", new Guide.Program[]{new Guide.Program(1000, 2000, "News")});
            for (String file : new String[]{a, b, dropped}) Guide.writeSchedule(s, g.cacheFile(file), file, DAY, null);
            assertTrue("a month old, still in the index", g.cacheFile(b).setLastModified(System.currentTimeMillis() - 30 * DAY));
            // Not programs kept: a download still being written, files of other names.
            String[] others = {"guides.txt", g.cacheFile(dropped).getName() + ".4711.part", "gzz.bin", "notes.bin", "g12.bin.old"};
            for (int i = 1; i < others.length; i++) Files.write(new File(dir, others[i]).toPath(), new byte[]{1});

            // Read from disk; a refresh, if one is due, can't be had here: the index on disk is used all the same.
            g.loadIndex("http://127.0.0.1:9/guides.json", true);

            assertTrue(g.hasIndex());
            assertFalse("no longer in the index", g.cacheFile(dropped).exists());
            assertTrue("in the index", g.cacheFile(a).exists());
            assertTrue("in the index, however old", g.cacheFile(b).exists());
            for (String other : others) assertTrue(other, new File(dir, other).exists());
        } finally {
            g.shutdown();
        }
    }

    private static void assertOutdated(File f, String file, long ahead) {
        try {
            Guide.readSchedule(f, file, ahead, null, false);
            fail("read for " + file + " " + ahead);
        } catch (IOException e) {
            assertEquals("Outdated", e.getMessage());
        }
    }
}
