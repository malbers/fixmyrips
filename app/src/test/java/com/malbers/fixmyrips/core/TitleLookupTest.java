package com.malbers.fixmyrips.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class TitleLookupTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final long[] LENGTHS = {180_000, 200_000, 240_000};

    /** Three FLACs the way the Eversolo ripper leaves an album it couldn't name the tracks of. */
    private Album rip(String name, String... titles) throws IOException {
        File dir = tmp.newFolder(name);
        File first = null;
        for (int i = 0; i < 3; i++) {
            File f = TestFlac.write(new File(dir, String.format("Track-%02d.flac", i + 1)), LENGTHS[i], 1024,
                    "ARTIST=Bread", "ALBUM=Anthology of Bread", "TRACKNUMBER=" + (i + 1), "TITLE=" + titles[i]);
            if (first == null) first = f;
        }
        return new Album(dir, 3, first, null, false);
    }

    private Album placeholderRip() throws IOException {
        return rip("Anthology", "Track 01", "Track 02", "Track 03");
    }

    private static RipCheck.Result matched(Album a) {
        return new RipCheck.Result(a, "Bread", new ArrayList<>(), null, RipCheck.BY_SEARCH);
    }

    private static String search(String... ids) {
        StringBuilder b = new StringBuilder("{\"releases\":[");
        for (int i = 0; i < ids.length; i++) {
            if (i > 0) b.append(',');
            b.append("{\"id\":\"").append(ids[i]).append("\",\"score\":100,\"title\":\"Anthology of Bread\",")
                    .append("\"artist-credit\":[{\"name\":\"Bread\"}],\"media\":[{\"format\":\"CD\",\"track-count\":3}]}");
        }
        return b.append("]}").toString();
    }

    /** A full release: one CD, these titles, these lengths in ms. */
    private static String release(String id, String[] titles, long[] lengths) {
        StringBuilder b = new StringBuilder("{\"id\":\"" + id + "\",\"media\":[{\"position\":1,\"format\":\"CD\",\"track-count\":"
                + titles.length + ",\"tracks\":[");
        for (int i = 0; i < titles.length; i++) {
            if (i > 0) b.append(',');
            b.append("{\"position\":").append(i + 1).append(",\"title\":\"").append(titles[i]).append("\",\"length\":").append(lengths[i]).append('}');
        }
        return b.append("]}]}").toString();
    }

    private static final String[] BREAD = {"Make It With You", "It Don't Matter to Me", "If"};

    @Test
    public void placeholderTitles() {
        assertTrue(TitleLookup.placeholder(null, 1));
        assertTrue(TitleLookup.placeholder("", 1));
        assertTrue(TitleLookup.placeholder("Track 01", 1));
        assertTrue(TitleLookup.placeholder("Track-01", 1));
        assertTrue(TitleLookup.placeholder("track01", 1));
        assertTrue(TitleLookup.placeholder("01 - Track 01", 1));
        assertTrue(TitleLookup.placeholder("Unknown", 1));
        assertTrue(TitleLookup.placeholder("Untitled", 1));
        assertTrue(TitleLookup.placeholder("01", 1));
        // A bare number is a placeholder only when it is the track's own number: Toto's "99" is a song.
        assertFalse(TitleLookup.placeholder("99", 4));
        assertFalse(TitleLookup.placeholder("1999", 1));
        assertFalse(TitleLookup.placeholder("Make It With You", 1));
        assertFalse(TitleLookup.placeholder("Track 01 (Live)", 1));
    }

    @Test
    public void titlesFromTheEditionWhoseLengthsAllMatch() throws IOException {
        Album a = placeholderRip();
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp()
                .on("release/?query=", search("r1"))
                .on("release/r1?", release("r1", BREAD, new long[] {181_000, 199_000, 242_500}));
        TitleLookup.Found f = new TitleLookup(http).find(a, matched(a));
        assertNotNull(f);
        assertEquals(Arrays.asList(BREAD), f.titles);
        assertEquals("r1", f.releaseId);
    }

    @Test
    public void oneTrackTooFarOffMeansNoTitles() throws IOException {
        Album a = placeholderRip();
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp()
                .on("release/?query=", search("r1"))
                .on("release/r1?", release("r1", BREAD, new long[] {180_000, 200_000, 236_000}));
        TitleLookup.Found f = new TitleLookup(http).find(a, matched(a));
        assertNull(f.titles);
        assertTrue(f.note, f.note.contains("lengths"));
    }

    @Test
    public void editionsThatDisagreeOnTitlesMeanNoTitles() throws IOException {
        Album a = placeholderRip();
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp()
                .on("release/?query=", search("r1", "r2"))
                .on("release/r1?", release("r1", BREAD, LENGTHS))
                .on("release/r2?", release("r2", new String[] {"Other", "Songs", "Entirely"}, LENGTHS));
        TitleLookup.Found f = new TitleLookup(http).find(a, matched(a));
        assertNull(f.titles);
        assertTrue(f.note, f.note.contains("different titles"));
    }

    @Test
    public void editionsThatDifferOnlyInCaseAgree() throws IOException {
        Album a = placeholderRip();
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp()
                .on("release/?query=", search("r1", "r2"))
                .on("release/r1?", release("r1", BREAD, LENGTHS))
                .on("release/r2?", release("r2", new String[] {"Make it with you", "It don't matter to me", "If"}, LENGTHS));
        assertEquals(Arrays.asList(BREAD), new TitleLookup(http).find(a, matched(a)).titles);
    }

    @Test
    public void editionWithADifferentTrackCountIsNotFetched() throws IOException {
        Album a = placeholderRip();
        String fourTracks = search("r4").replace("\"track-count\":3", "\"track-count\":4");
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp().on("release/?query=", fourTracks);
        TitleLookup.Found f = new TitleLookup(http).find(a, matched(a));
        assertNull(f.titles);
        assertFalse(http.asked.toString(), http.asked.stream().anyMatch(u -> u.contains("release/r4?")));
    }

    @Test
    public void albumWithRealTitlesAsksNothing() throws IOException {
        Album a = rip("Named", BREAD);
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp();
        assertNull(new TitleLookup(http).find(a, matched(a)));
        assertTrue(http.asked.isEmpty());
    }

    @Test
    public void albumNotOnMusicBrainzIsOnlyNoted() throws IOException {
        Album a = placeholderRip();
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp().on("release/?query=", "{\"releases\":[]}");
        RipCheck.Result skipped = new RipCheck.Result(a, "Bread", new ArrayList<>(), RipCheck.NO_INFO, null);
        TitleLookup.Found f = new TitleLookup(http).find(a, skipped);
        assertNull(f.titles);
        assertNotNull(f.note);
    }

    /** The real Bread rip: the track total is in the tags, so the rip check never asked MusicBrainz. */
    @Test
    public void albumCheckedByItsTagsStillGetsTitles() throws IOException {
        Album a = placeholderRip();
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp()
                .on("release/?query=", search("r1"))
                .on("release/r1?", release("r1", BREAD, LENGTHS));
        RipCheck.Result byTags = new RipCheck.Result(a, "Bread", new ArrayList<>(), null, RipCheck.BY_TAGS);
        assertEquals(Arrays.asList(BREAD), new TitleLookup(http).find(a, byTags).titles);
    }

    @Test
    public void rippedWithMissingTracksGetsNoTitles() throws IOException {
        Album a = placeholderRip();
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp();
        RipCheck.Result bad = new RipCheck.Result(a, "Bread", new ArrayList<>(Arrays.asList("3 of 4 tracks, missing 4")), null, RipCheck.BY_SEARCH);
        assertNull(new TitleLookup(http).find(a, bad).titles);
        assertTrue(http.asked.isEmpty());
    }

    @Test
    public void releaseIdInTheTagsIsUsedDirectly() throws IOException {
        File dir = tmp.newFolder("WithId");
        File first = null;
        for (int i = 0; i < 3; i++) {
            File f = TestFlac.write(new File(dir, String.format("Track-%02d.flac", i + 1)), LENGTHS[i], 1024,
                    "TRACKNUMBER=" + (i + 1), "TITLE=Track " + (i + 1), "MUSICBRAINZ_ALBUMID=abc");
            if (first == null) first = f;
        }
        Album a = new Album(dir, 3, first, null, false);
        ArtLookupTest.FakeHttp http = new ArtLookupTest.FakeHttp().on("release/abc?", release("abc", BREAD, LENGTHS));
        RipCheck.Result byId = new RipCheck.Result(a, "Bread", new ArrayList<>(), null, RipCheck.BY_ID);
        assertEquals(Arrays.asList(BREAD), new TitleLookup(http).find(a, byId).titles);
        assertFalse(http.asked.stream().anyMatch(u -> u.contains("query=")));
    }
}
