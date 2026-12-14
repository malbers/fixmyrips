package com.malbers.fixmyrips.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Finds the real song titles for an album whose tracks are labelled "Track 01", "Track 02"… (what the Eversolo
 * ripper writes when it can't find the disc). Report only: it never touches a file; {@link FixPlanner} turns
 * what it finds into F5 (titles) and F6 (file names).
 *
 * <p>Stricter than the rip check on purpose: a wrong title is worse than "Track 01". Titles are taken only
 * from a MusicBrainz edition with exactly as many tracks as the folder, whose every track is within
 * {@link #TOLERANCE_MS} of the file's playing time. When several editions pass and list different titles,
 * none are used.
 */
public final class TitleLookup {
    /** Each track's length may differ from the edition's by at most this much. */
    public static final long TOLERANCE_MS = 3000;
    /** Editions fetched in full at most, per album (MusicBrainz allows one request a second). */
    static final int MAX_FETCH = 5;

    /**
     * "Track 01", "Track-01", "track01", "01 - Track 01", "Piste 3", "Titel 3": a word for track and a number.
     * A bare number is handled separately, since a song can be called "99".
     */
    private static final Pattern WORD_AND_NUMBER = Pattern.compile(
            "(?i)^(?:\\d{1,3}[\\s._-]*)?(?:audio\\s*)?(?:track|trk|piste|titel|title|pista|traccia)[\\s._#-]*\\d{1,3}$");
    private static final Pattern UNKNOWN = Pattern.compile("(?i)^(?:unknown|untitled)(?:[\\s._-]*(?:title|track|song))?(?:[\\s._-]*\\d{1,3})?$");
    private static final Pattern DIGITS = Pattern.compile("^\\d{1,3}$");

    /** What was found for one album: titles in file-name order, or none and the reason. */
    public static final class Found {
        /** One per track, in file-name order; null when none could be trusted. */
        public final List<String> titles;
        public final String releaseId;
        /** Why no titles, for "Left alone, on purpose"; null when titles were found. */
        public final String note;

        public Found(List<String> titles, String releaseId, String note) {
            this.titles = titles;
            this.releaseId = releaseId;
            this.note = note;
        }
    }

    private final Http http;

    public TitleLookup(Http http) {
        this.http = http;
    }

    /** True for a title (or file name without extension) that only stands in for the real one. */
    public static boolean placeholder(String s, Integer number) {
        if (s == null) return true;
        String t = s.trim();
        if (t.isEmpty()) return true;
        if (DIGITS.matcher(t).matches()) return number != null && Integer.parseInt(t) == number;
        return WORD_AND_NUMBER.matcher(t).matches() || UNKNOWN.matcher(t).matches();
    }

    /**
     * Null when the album has no placeholder titles, so there is nothing to look up (and nothing is asked
     * of the network). Otherwise titles, or the reason there are none.
     */
    public Found find(Album a, RipCheck.Result check) {
        File[] audio = a.dir.listFiles(f -> f.isFile() && AlbumScanner.isAudioName(f.getName()));
        if (audio == null || audio.length == 0) return null;
        Arrays.sort(audio, Comparator.comparing(f -> f.getName().toLowerCase(Locale.ROOT)));

        List<TrackInfo> info = new ArrayList<>();
        boolean anyPlaceholder = false;
        boolean allFlac = true;
        for (int i = 0; i < audio.length; i++) {
            TrackInfo t = TagReader.readTrack(audio[i]).withFile(audio[i]);
            info.add(t);
            if (!TagFiles.FLAC.equals(TagFiles.format(audio[i]))) {
                allFlac = false;
                continue;
            }
            try {
                if (placeholder(FlacTags.get(TagFiles.comments(audio[i]), "TITLE"), i + 1)) anyPlaceholder = true;
            } catch (IOException e) {
                return null; // the planner reports unreadable files
            }
        }
        if (!anyPlaceholder) return null;
        if (!allFlac) return none("titles left out: only FLAC albums get titles for now");

        // The rip check's own basis doesn't matter (a track total in the tags settles it without MusicBrainz);
        // the match below is stricter than any of them. Only a rip with missing or damaged tracks is out.
        if (!FixPlanner.reRipProblems(check).isEmpty()) return none("titles left out: tracks are missing or damaged");
        for (int i = 0; i < info.size(); i++) {
            TrackInfo t = info.get(i);
            Integer n = t.fileNumber != null ? t.fileNumber : t.track;
            if (n == null || n != i + 1) return none("titles left out: the files aren't numbered 1 to " + info.size() + " in order");
            if (t.durationMs == null) return none("titles left out: a track's playing time can't be read");
        }

        Integer disc = null;
        String mbid = null;
        for (TrackInfo t : info) {
            if (disc == null) disc = t.disc;
            if (mbid == null) mbid = t.mbAlbumId;
        }
        if (disc == null) disc = RipCheck.discFromName(a.dir.getName());

        try {
            List<String> ids = new ArrayList<>();
            if (mbid != null) {
                ids.add(mbid);
            } else {
                Tags tags = TagReader.read(audio[0]);
                String artist = tags.bestArtist();
                String album = tags.album;
                if (artist == null || album == null) {
                    String[] g = FolderNameParser.guess(a.dir);
                    if (artist == null) artist = g[0];
                    if (album == null) album = g[1];
                }
                if (artist == null || album == null) return none("titles left out: no artist or album name to look up");
                String q = "release:\"" + RipCheck.clean(ArtLookup.searchTitle(album)) + "\" AND artist:\"" + RipCheck.clean(artist) + "\"";
                Http.Response res = http.get(ArtLookup.MB + "release/?query=" + RipCheck.enc(q) + "&fmt=json&limit=25");
                if (res.code != 200) return none("titles left out: MusicBrainz didn't answer");
                JSONArray releases = new JSONObject(new String(res.body, StandardCharsets.UTF_8)).optJSONArray("releases");
                for (JSONObject r : RipCheck.candidates(releases, artist, album)) {
                    JSONArray media = r.optJSONArray("media");
                    JSONObject m = media == null ? null : RipCheck.pickMedium(media, disc);
                    if (m == null || m.optInt("track-count") != info.size() || r.optString("id").isEmpty()) continue;
                    ids.add(r.optString("id"));
                }
            }

            List<String> agreed = null;
            String agreedId = null;
            int fetched = 0;
            for (String id : ids) {
                if (fetched++ >= MAX_FETCH) break;
                Http.Response res = http.get(ArtLookup.MB + "release/" + RipCheck.enc(id) + "?inc=recordings&fmt=json");
                if (res.code != 200) continue;
                JSONArray media = new JSONObject(new String(res.body, StandardCharsets.UTF_8)).optJSONArray("media");
                JSONObject m = media == null ? null : RipCheck.pickMedium(media, disc);
                List<String> titles = m == null ? null : titlesIfLengthsMatch(m, info);
                if (titles == null) continue;
                if (agreed == null) {
                    agreed = titles;
                    agreedId = id;
                } else if (!sameTitles(agreed, titles)) {
                    return none("titles left out: editions with these exact track lengths list different titles");
                }
            }
            if (agreed == null) {
                return none("titles left out: no MusicBrainz edition has tracks of these exact lengths");
            }
            return new Found(agreed, agreedId, null);
        } catch (IOException e) {
            return none("titles left out: network error");
        } catch (JSONException e) {
            return none("titles left out: MusicBrainz gave an answer that couldn't be read");
        }
    }

    /** The medium's titles when it has exactly these tracks and every length is within the tolerance; else null. */
    static List<String> titlesIfLengthsMatch(JSONObject medium, List<TrackInfo> files) {
        JSONArray tracks = medium.optJSONArray("tracks");
        if (tracks == null || tracks.length() != files.size()) return null;
        List<String> out = new ArrayList<>();
        for (int i = 0; i < tracks.length(); i++) {
            JSONObject t = tracks.optJSONObject(i);
            if (t == null || t.isNull("length")) return null;
            String title = t.optString("title").trim();
            if (title.isEmpty()) return null;
            if (Math.abs(t.optLong("length") - files.get(i).durationMs) > TOLERANCE_MS) return null;
            out.add(title);
        }
        return out;
    }

    /** Same titles, ignoring case, accents and punctuation (one edition writes "It Don't", another "It don't"). */
    static boolean sameTitles(List<String> a, List<String> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!Text.searchKey(a.get(i)).equals(Text.searchKey(b.get(i)))) return false;
        return true;
    }

    private static Found none(String why) {
        return new Found(null, null, why);
    }
}
