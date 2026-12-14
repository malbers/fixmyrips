package com.malbers.fixmyrips.core;

import static org.junit.Assume.assumeTrue;

import java.io.File;

import org.junit.Test;

/**
 * Read-only dry run of F5/F6 on a real album folder with real MusicBrainz: checks, looks up and plans, then
 * prints the plan. Nothing is written. Skipped unless AMCA_LIVE=1 and FMR_ALBUM_DIR names a folder.
 * Run: AMCA_LIVE=1 FMR_ALBUM_DIR=/path/to/album gradlew testDebugUnitTest --tests '*LiveTitlesDryRunTest*' -i
 */
public class LiveTitlesDryRunTest {
    @Test
    public void planForARealFolder() {
        assumeTrue("1".equals(System.getenv("AMCA_LIVE")));
        String path = System.getenv("FMR_ALBUM_DIR");
        assumeTrue(path != null && new File(path).isDirectory());
        File dir = new File(path);
        File[] audio = dir.listFiles(f -> f.isFile() && AlbumScanner.isAudioName(f.getName()));
        assumeTrue(audio != null && audio.length > 0);
        java.util.Arrays.sort(audio);
        Album a = new Album(dir, audio.length, audio[0], null, false);

        UrlHttp http = new UrlHttp("FixMyRips/test ( https://youtube.com/@malbers )");
        RipCheck.Result r = new RipCheck(http).check(a);
        System.out.println("RIPCHECK basis=" + r.basis + " skipped=" + r.skipped + " problems=" + r.problems);
        TitleLookup.Found found = new TitleLookup(http).find(a, r);
        System.out.println("LOOKUP " + (found == null ? "nothing to look up"
                : found.titles == null ? "no titles: " + found.note : "release " + found.releaseId));
        for (int i = 0; i < audio.length; i++) {
            TrackInfo t = TagReader.readTrack(audio[i]);
            System.out.println(String.format("  %s  %s  %s", audio[i].getName(), RipCheck.clock(t.durationMs == null ? 0 : t.durationMs),
                    found == null || found.titles == null ? "" : found.titles.get(i)));
        }
        FixPlanner.Plan p = FixPlanner.plan(a, r, null, found);
        System.out.println("PLAN " + p.changes.size() + " tag changes, " + p.renames.size() + " renames, lists " + p.lists);
        for (FixPlanner.Change c : p.changes) System.out.println("  " + c);
        for (FixPlanner.Rename n : p.renames) System.out.println("  " + n);
        for (String n : p.notes) System.out.println("  NOTE " + n);
    }
}
