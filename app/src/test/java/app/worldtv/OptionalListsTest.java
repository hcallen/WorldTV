package app.worldtv;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/** The lists the TV catalog can do without: one that can't be read is left out, and the channel list is still made. */
public class OptionalListsTest {

    @Test
    public void anUnreadableFeedsListLeavesLanguagesOutInsteadOfFailingTheCatalog() throws Exception {
        File dir = Fakes.tempDir();
        File feeds = new File(dir, "feeds.json");
        // Cut short after its first feed, as a download that broke off leaves it.
        Files.write(feeds.toPath(), "[{\"channel\":\"One.uk\",\"languages\":[\"eng\"]},{\"channel\":\"Two."
                .getBytes(StandardCharsets.UTF_8));
        Map<String, Set<String>> languages = new HashMap<>();
        // What the merge runs for feeds.json: it must end normally, or the whole catalog fails with it.
        TvRepository.languages(feeds, languages).call();
        assertTrue("languages of a list read only in part: " + languages, languages.isEmpty());
        assertTrue("an optional list is kept as it came, not thrown away", feeds.exists());
    }

    @Test
    public void whatAnOptionalListHadReadBeforeItFailedIsForgotten() throws Exception {
        List<String> read = new ArrayList<>();
        // Two entries read, then the file turns out damaged.
        TvRepository.readOptional("a list", () -> {
            read.addAll(Arrays.asList("a", "b"));
            throw new IOException("cut short");
        }, read::clear).call();
        assertEquals(new ArrayList<String>(), read);

        // A list written in a way its reader doesn't expect fails with a RuntimeException: left out the same way.
        read.add("c");
        TvRepository.readOptional("a list", () -> {
            throw new IllegalStateException("Expected BEGIN_ARRAY");
        }, read::clear).call();
        assertEquals(new ArrayList<String>(), read);
    }

    @Test
    public void anOptionalListReadWholeIsKept() throws Exception {
        List<String> read = new ArrayList<>();
        TvRepository.readOptional("a list", () -> read.addAll(Arrays.asList("a", "b")), read::clear).call();
        assertEquals(Arrays.asList("a", "b"), read);
    }
}
