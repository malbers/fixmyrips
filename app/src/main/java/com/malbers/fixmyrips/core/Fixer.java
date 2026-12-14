package com.malbers.fixmyrips.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * Applies a {@link FixPlanner.Plan} and undoes it. Before any file is touched, an undo record holding every
 * file's original header and audio hash is saved; it is the only way back, so it is written first (temp file +
 * rename) and deleted only after a successful undo. Headers are stored block by block: small blocks (the tags)
 * in full, padding by length, and large blocks (embedded covers) by fingerprint, since a fix never touches them.
 */
public final class Fixer {
    private Fixer() {}

    /** Fixes the album and returns its undo record. On any failure, files already changed are put back. */
    public static File fix(FixPlanner.Plan plan, File undoDir, long now) throws IOException {
        return fix(plan, undoDir, now, now);
    }

    /** As {@link #fix(FixPlanner.Plan, File, long)}; {@code run} ties together every album fixed in one go, for "Undo all". */
    public static File fix(FixPlanner.Plan plan, File undoDir, long now, long run) throws IOException {
        List<File> files = plan.files();
        JSONObject rec = new JSONObject();
        JSONArray entries = new JSONArray();
        List<FlacTags.Written> before = new ArrayList<>();
        List<byte[]> listsBefore = new ArrayList<>();
        try {
            rec.put("album", plan.album.dir.getPath());
            rec.put("time", now);
            rec.put("run", run);
            JSONArray changes = new JSONArray();
            for (FixPlanner.Change c : plan.changes) changes.put(c.toString());
            rec.put("changes", changes);
            for (File f : files) {
                FlacTags.Written s = TagFiles.snapshot(f);
                before.add(s);
                JSONObject entry = new JSONObject().put("path", f.getPath()).put("audio", s.audioSha256);
                if (TagFiles.ID3.equals(TagFiles.format(f))) entry.put("id3", compactId3(s.originalHeader));
                else entry.put("blocks", compact(s.originalHeader));
                entries.put(entry);
            }
            rec.put("files", entries);
            // F6: renames and the cue sheets/playlists they touch, so Undo can put the names back.
            JSONArray renames = new JSONArray();
            for (FixPlanner.Rename r : plan.renames) {
                changes.put(r.toString());
                renames.put(new JSONObject().put("from", r.from.getPath()).put("to", r.to.getPath()));
            }
            rec.put("renames", renames);
            JSONArray lists = new JSONArray();
            for (File l : plan.lists) {
                byte[] b = Files.readAllBytes(l.toPath());
                listsBefore.add(b);
                lists.put(new JSONObject().put("path", l.getPath()).put("data", Base64.getEncoder().encodeToString(b)));
            }
            rec.put("lists", lists);
        } catch (JSONException e) {
            throw new IOException(e);
        }

        if (!undoDir.isDirectory() && !undoDir.mkdirs()) throw new IOException("can't create " + undoDir);
        File out = new File(undoDir, now + "-" + Integer.toHexString(plan.album.dir.getPath().hashCode()) + ".json");
        writeAtomically(out, rec.toString());

        int done = 0;
        List<FixPlanner.Rename> moved = new ArrayList<>();
        int listsDone = 0;
        try {
            for (File f : files) {
                List<String> tags = FixPlanner.apply(TagFiles.comments(f), plan.changes, f);
                TagFiles.write(f, tags);
                done++;
            }
            for (FixPlanner.Rename r : plan.renames) {
                if (r.to.exists()) throw new IOException(r.to.getName() + " already exists");
                Files.move(r.from.toPath(), r.to.toPath());
                moved.add(r);
            }
            for (int i = 0; i < plan.lists.size(); i++) {
                String text = FixPlanner.strictUtf8(listsBefore.get(i));
                if (text == null) throw new IOException(plan.lists.get(i).getName() + " can't be updated safely");
                writeAtomically(plan.lists.get(i), FixPlanner.rewriteList(text, plan.renames));
                listsDone++;
            }
        } catch (IOException e) {
            for (int i = 0; i < listsDone; i++) {
                try {
                    writeBytesAtomically(plan.lists.get(i), listsBefore.get(i));
                } catch (IOException ignored) {
                    // The record stays, so Undo can still be tried from the app.
                }
            }
            for (int i = moved.size() - 1; i >= 0; i--) {
                try {
                    Files.move(moved.get(i).to.toPath(), moved.get(i).from.toPath());
                } catch (IOException ignored) {
                    // As above.
                }
            }
            for (int i = 0; i < done; i++) {
                try {
                    TagFiles.undo(files.get(i), before.get(i).originalHeader, before.get(i).audioSha256);
                } catch (IOException ignored) {
                    // The record stays, so Undo can still be tried from the app.
                }
            }
            if (done > 0 || !moved.isEmpty()) throw new IOException(e.getMessage() + "; the files already changed were put back", e);
            //noinspection ResultOfMethodCallIgnored
            out.delete();
            throw e;
        }
        return out;
    }

    /** Restores every file in the record. The record is deleted only when all of them came back. */
    public static void undo(File record) throws IOException {
        JSONObject rec;
        try {
            rec = new JSONObject(new String(Files.readAllBytes(record.toPath()), StandardCharsets.UTF_8));
            JSONArray files = rec.getJSONArray("files");
            List<String> failed = new ArrayList<>();
            // Names first, so every file is back at the path its tags were saved under.
            JSONArray renames = rec.optJSONArray("renames");
            if (renames != null) {
                for (int i = renames.length() - 1; i >= 0; i--) {
                    File from = new File(renames.getJSONObject(i).getString("from"));
                    File to = new File(renames.getJSONObject(i).getString("to"));
                    if (from.exists()) continue; // already back
                    try {
                        if (!to.exists()) throw new IOException("not found");
                        Files.move(to.toPath(), from.toPath());
                    } catch (IOException ex) {
                        failed.add(to.getName() + " (couldn't rename back: " + ex.getMessage() + ")");
                    }
                }
            }
            for (int i = 0; i < files.length(); i++) {
                JSONObject e = files.getJSONObject(i);
                File f = new File(e.getString("path"));
                try {
                    byte[] header = e.has("blocks") ? expand(e.getJSONArray("blocks"), f)
                            : e.has("id3") ? expandId3(e.getJSONObject("id3"), f)
                            : Base64.getDecoder().decode(e.getString("header"));
                    TagFiles.undo(f, header, e.getString("audio"));
                } catch (IOException ex) {
                    failed.add(f.getName() + " (" + ex.getMessage() + ")");
                }
            }
            JSONArray lists = rec.optJSONArray("lists");
            if (lists != null) {
                for (int i = 0; i < lists.length(); i++) {
                    File l = new File(lists.getJSONObject(i).getString("path"));
                    try {
                        writeBytesAtomically(l, Base64.getDecoder().decode(lists.getJSONObject(i).getString("data")));
                    } catch (IOException ex) {
                        failed.add(l.getName() + " (" + ex.getMessage() + ")");
                    }
                }
            }
            if (!failed.isEmpty()) throw new IOException("not undone: " + String.join(", ", failed));
        } catch (JSONException e) {
            throw new IOException("damaged undo record", e);
        }
        //noinspection ResultOfMethodCallIgnored
        record.delete();
    }

    /**
     * Album folder, time, number of changes and run of an undo record, for the list in the app. Records
     * written before runs existed get their own time as their run, so each stays on its own.
     */
    public static String[] describe(File record) {
        try {
            JSONObject rec = new JSONObject(new String(Files.readAllBytes(record.toPath()), StandardCharsets.UTF_8));
            long time = rec.getLong("time");
            return new String[] {rec.getString("album"), String.valueOf(time), String.valueOf(rec.getJSONArray("changes").length()),
                    String.valueOf(rec.optLong("run", time))};
        } catch (IOException | JSONException e) {
            return null;
        }
    }

    /** Blocks this big or bigger are kept by fingerprint (embedded covers run 50-500 KB per track). */
    static final int BY_FINGERPRINT = 4096;

    static JSONArray compact(byte[] header) throws JSONException, IOException {
        JSONArray out = new JSONArray();
        int p = 4;
        boolean last = false;
        while (!last) {
            last = (header[p] & 0x80) != 0;
            int type = header[p] & 0x7f;
            int len = (header[p + 1] & 0xff) << 16 | (header[p + 2] & 0xff) << 8 | (header[p + 3] & 0xff);
            p += 4;
            JSONObject b = new JSONObject().put("type", type).put("len", len);
            byte[] data = Arrays.copyOfRange(header, p, p + len);
            if (type == FlacTags.PADDING && allZero(data)) {
                // length is enough
            } else if (len >= BY_FINGERPRINT) {
                b.put("sha", sha(data));
            } else {
                b.put("data", Base64.getEncoder().encodeToString(data));
            }
            out.put(b);
            p += len;
        }
        return out;
    }

    /** Rebuilds the original header, taking fingerprinted blocks from the file as it is now. */
    static byte[] expand(JSONArray blocks, File f) throws IOException, JSONException {
        FlacTags.Header now = FlacTags.read(f);
        List<Integer> types = new ArrayList<>();
        List<byte[]> data = new ArrayList<>();
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject b = blocks.getJSONObject(i);
            int type = b.getInt("type");
            types.add(type);
            if (b.has("data")) {
                data.add(Base64.getDecoder().decode(b.getString("data")));
            } else if (b.has("sha")) {
                byte[] found = null;
                for (byte[] cur : now.blocks) if (cur.length == b.getInt("len") && sha(cur).equals(b.getString("sha"))) { found = cur; break; }
                if (found == null) throw new FlacTags.NotEditable("an embedded picture has changed since the fix");
                data.add(found);
            } else {
                data.add(new byte[b.getInt("len")]);
            }
        }
        return FlacTags.serialize(types, data);
    }

    /** An MP3's ID3 tag: its 10-byte header, each frame (big ones, i.e. covers, by fingerprint) and the padding length. */
    static JSONObject compactId3(byte[] tag) throws JSONException, IOException {
        JSONObject o = new JSONObject();
        JSONArray frames = new JSONArray();
        int padding = 0;
        if (tag.length >= 10) {
            o.put("head", Base64.getEncoder().encodeToString(Arrays.copyOfRange(tag, 0, 10)));
            for (byte[] raw : Id3Tags.rawFrames(tag)) {
                frames.put(raw.length >= BY_FINGERPRINT ? new JSONObject().put("len", raw.length).put("sha", sha(raw))
                        : new JSONObject().put("data", Base64.getEncoder().encodeToString(raw)));
                padding -= raw.length;
            }
            padding += tag.length - 10;
        } else {
            o.put("head", "");
        }
        return o.put("frames", frames).put("padding", padding);
    }

    static byte[] expandId3(JSONObject o, File f) throws IOException, JSONException {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] head = Base64.getDecoder().decode(o.getString("head"));
        b.write(head, 0, head.length);
        Id3Tags.Tag now = Id3Tags.parse(f);
        JSONArray frames = o.getJSONArray("frames");
        for (int i = 0; i < frames.length(); i++) {
            JSONObject fr = frames.getJSONObject(i);
            byte[] raw = null;
            if (fr.has("data")) {
                raw = Base64.getDecoder().decode(fr.getString("data"));
            } else {
                for (Id3Tags.Frame cur : now.frames) if (cur.raw.length == fr.getInt("len") && sha(cur.raw).equals(fr.getString("sha"))) { raw = cur.raw; break; }
                if (raw == null) throw new FlacTags.NotEditable("an embedded picture has changed since the fix");
            }
            b.write(raw, 0, raw.length);
        }
        for (int i = 0; i < o.getInt("padding"); i++) b.write(0);
        return b.toByteArray();
    }

    private static boolean allZero(byte[] d) {
        for (byte x : d) if (x != 0) return false;
        return true;
    }

    private static String sha(byte[] d) throws IOException {
        try {
            StringBuilder s = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(d)) s.append(String.format(Locale.ROOT, "%02x", x));
            return s.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static void writeAtomically(File f, String text) throws IOException {
        writeBytesAtomically(f, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeBytesAtomically(File f, byte[] bytes) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(bytes);
            out.getFD().sync();
        }
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
    }
}
