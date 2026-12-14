package com.malbers.fixmyrips.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** F5 (titles from MusicBrainz) and F6 (file names from titles), planned and then applied and undone. */
public class TitlesAndNamesTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final List<String> BREAD = Arrays.asList("Make It With You", "AC/DC: Live?", "If");

    private Album rip(File dir, String... titles) throws IOException {
        File first = null;
        for (int i = 0; i < titles.length; i++) {
            File f = TestFlac.write(new File(dir, String.format("Track-%02d.flac", i + 1)), 1024,
                    "ARTIST=Bread", "TRACKNUMBER=" + (i + 1), "TITLE=" + titles[i]);
            if (first == null) first = f;
        }
        return new Album(dir, titles.length, first, null, false);
    }

    private static TitleLookup.Found found(List<String> titles) {
        return new TitleLookup.Found(titles, "r1", null);
    }

    private static List<String> keys(FixPlanner.Plan p, String key) {
        List<String> out = new ArrayList<>();
        for (FixPlanner.Change c : p.changes) if (c.key.equals(key)) out.add(c.from + ">" + c.to);
        return out;
    }

    private static List<String> renames(FixPlanner.Plan p) {
        List<String> out = new ArrayList<>();
        for (FixPlanner.Rename r : p.renames) out.add(r.from.getName() + ">" + r.to.getName());
        return out;
    }

    @Test
    public void titlesFillOnlyPlaceholders() throws IOException {
        Album a = rip(tmp.newFolder("A"), "Track 01", "Kept Title", "");
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, found(BREAD));
        assertEquals(Arrays.asList("Track 01>Make It With You", ">If"), keys(p, "TITLE"));
    }

    @Test
    public void noTitlesFoundMeansNoTitleChangesAndTheReasonIsShown() throws IOException {
        Album a = rip(tmp.newFolder("B"), "Track 01", "Track 02", "Track 03");
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, new TitleLookup.Found(null, null, "titles left out: no reason"));
        assertTrue(keys(p, "TITLE").isEmpty());
        assertTrue(p.renames.isEmpty());
        assertTrue(p.notes.contains("titles left out: no reason"));
    }

    @Test
    public void placeholderFileNamesGetNumberAndTitleWithUnsafeCharactersReplaced() throws IOException {
        Album a = rip(tmp.newFolder("C"), "Track 01", "Track 02", "Track 03");
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, found(BREAD));
        assertEquals(Arrays.asList("Track-01.flac>01 Make It With You.flac", "Track-02.flac>02 AC-DC - Live.flac",
                "Track-03.flac>03 If.flac"), renames(p));
        assertTrue(p.fixable());
    }

    @Test
    public void realFileNamesAreNeverRenamed() throws IOException {
        Album a = TestFlac.album(tmp.newFolder("D"), 3, 1); // "01.Song 1.flac", titled "Song 1"
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, null);
        assertTrue(p.renames.isEmpty());
    }

    @Test
    public void placeholderNamesWithRealTitlesAreRenamedWithoutALookup() throws IOException {
        Album a = rip(tmp.newFolder("E"), "Make It With You", "If", "Baby I'm-A Want You");
        assertEquals(Arrays.asList("Track-01.flac>01 Make It With You.flac", "Track-02.flac>02 If.flac",
                "Track-03.flac>03 Baby I'm-A Want You.flac"), renames(FixPlanner.plan(a, null, null, null)));
    }

    @Test
    public void namesThatWouldCollideMeanNoRenames() throws IOException {
        Album a = rip(tmp.newFolder("F"), "Track 01", "Track 02", "Track 03");
        // Something already has the name (a folder, so it isn't taken for a track).
        assertTrue(new File(a.dir, "01 Make It With You.flac").mkdir());
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, found(BREAD));
        assertTrue(p.renames.isEmpty());
        assertTrue(p.notes.toString(), p.notes.stream().anyMatch(n -> n.contains("file names")));
        assertEquals(3, keys(p, "TITLE").size()); // the titles still go in
    }

    @Test
    public void cueSheetThatNamesTheFilesIsUpdatedToo() throws IOException {
        Album a = rip(tmp.newFolder("G"), "Track 01", "Track 02", "Track 03");
        File cue = new File(a.dir, "Bread.cue");
        Files.write(cue.toPath(), ("FILE \"Track-01.flac\" WAVE\r\n  TRACK 01 AUDIO\r\nFILE \"Track-02.flac\" WAVE\r\n").getBytes(StandardCharsets.UTF_8));
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, found(BREAD));
        assertEquals(1, p.lists.size());
        assertEquals("FILE \"01 Make It With You.flac\" WAVE\r\n  TRACK 01 AUDIO\r\nFILE \"02 AC-DC - Live.flac\" WAVE\r\n",
                FixPlanner.rewriteList(new String(Files.readAllBytes(cue.toPath()), StandardCharsets.UTF_8), p.renames));
    }

    @Test
    public void cueSheetThatIsNotUtf8MeansNoRenames() throws IOException {
        Album a = rip(tmp.newFolder("H"), "Track 01", "Track 02", "Track 03");
        File cue = new File(a.dir, "Bread.cue");
        Files.write(cue.toPath(), new byte[] {'F', 'I', 'L', 'E', ' ', '"', (byte) 0xE9, '"'}); // Latin-1 é
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, found(BREAD));
        assertTrue(p.renames.isEmpty());
        assertTrue(p.notes.toString(), p.notes.stream().anyMatch(n -> n.contains("Bread.cue")));
    }

    @Test
    public void withoutRenamesKeepsTheTagChanges() throws IOException {
        Album a = rip(tmp.newFolder("I"), "Track 01", "Track 02", "Track 03");
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, found(BREAD)).withoutRenames();
        assertTrue(p.renames.isEmpty());
        assertTrue(p.lists.isEmpty());
        assertEquals(3, keys(p, "TITLE").size());
    }

    @Test
    public void fixRenamesUpdatesTheCueAndUndoPutsEverythingBack() throws IOException {
        File dir = tmp.newFolder("J");
        Album a = rip(dir, "Track 01", "Track 02", "Track 03");
        File cue = new File(dir, "Bread.cue");
        byte[] cueBefore = "FILE \"Track-01.flac\" WAVE\n".getBytes(StandardCharsets.UTF_8);
        Files.write(cue.toPath(), cueBefore);
        String audio1 = FlacTags.snapshot(new File(dir, "Track-01.flac")).audioSha256;
        String[] before = dir.list();
        Arrays.sort(before);

        File rec = Fixer.fix(FixPlanner.plan(a, null, null, found(BREAD)), tmp.newFolder("undo"), 1L);
        File renamed = new File(dir, "01 Make It With You.flac");
        assertTrue(renamed.exists());
        assertFalse(new File(dir, "Track-01.flac").exists());
        assertEquals("Make It With You", FlacTags.get(FlacTags.read(renamed).comments, "TITLE"));
        assertEquals(audio1, FlacTags.snapshot(renamed).audioSha256);
        assertEquals("FILE \"01 Make It With You.flac\" WAVE\n", new String(Files.readAllBytes(cue.toPath()), StandardCharsets.UTF_8));

        Fixer.undo(rec);
        String[] after = dir.list();
        Arrays.sort(after);
        assertArrayEquals(before, after);
        assertEquals("Track 01", FlacTags.get(FlacTags.read(new File(dir, "Track-01.flac")).comments, "TITLE"));
        assertArrayEquals(cueBefore, Files.readAllBytes(cue.toPath()));
        assertFalse(rec.exists());
    }

    @Test
    public void renameOnlyPlanIsFixedAndUndone() throws IOException {
        File dir = tmp.newFolder("K");
        Album a = rip(dir, "Make It With You", "If", "Diary");
        FixPlanner.Plan p = FixPlanner.plan(a, null, null, null);
        assertTrue(p.changes.isEmpty());
        assertTrue(p.fixable());
        File rec = Fixer.fix(p, tmp.newFolder("undo"), 1L);
        assertTrue(new File(dir, "03 Diary.flac").exists());
        Fixer.undo(rec);
        assertTrue(new File(dir, "Track-03.flac").exists());
    }
}
