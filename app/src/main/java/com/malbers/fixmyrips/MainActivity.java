package com.malbers.fixmyrips;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.malbers.fixmyrips.core.Album;
import com.malbers.fixmyrips.core.TagReader;
import com.malbers.fixmyrips.core.ArtistNames;
import com.malbers.fixmyrips.core.FixPlanner;
import com.malbers.fixmyrips.core.Fixer;
import com.malbers.fixmyrips.core.InventoryServer;
import com.malbers.fixmyrips.core.LibraryIndex;
import com.malbers.fixmyrips.core.AlbumScanner;
import com.malbers.fixmyrips.core.RipCheck;
import com.malbers.fixmyrips.core.Text;
import com.malbers.fixmyrips.core.TimestampDiscs;
import com.malbers.fixmyrips.core.TitleLookup;
import com.malbers.fixmyrips.core.UpdateCheck;
import com.malbers.fixmyrips.core.UrlHttp;
import com.malbers.fixmyrips.ui.ItemAdapter;
import com.malbers.fixmyrips.ui.Ui;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Screens, each built fresh so nothing carries over: access, browse, checking, results, one album,
 * confirm, fixing, report, undo history.
 */
public class MainActivity extends Activity {
    private enum Screen { ACCESS, BROWSE, CHECKING, RESULTS, ALBUM, CONFIRM, FIXING, REPORT, UNDO, INVENTORY }

    private static final int REQ_LEGACY = 1;
    private static final String CHANNEL = "https://www.youtube.com/@malbers";

    private LinearLayout root;
    private Screen screen;
    private File browseDir; // null = list of storage volumes
    private File scanRoot;
    private SharedPreferences prefs;
    private boolean sentToSettings;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        prefs = getSharedPreferences("fmr", MODE_PRIVATE);
        root = Ui.column(this);
        root.setBackgroundColor(Ui.BG);
        int pad = Ui.dp(this, 20);
        root.setPadding(pad, Ui.dp(this, 14), pad, Ui.dp(this, 14));
        setContentView(root);
        start();
        checkForUpdate();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (screen != Screen.ACCESS) return;
        if (hasAccess()) start();
        // Back from the All files screen: go straight on to the second prompt, once (a Deny must not loop).
        else if (sentToSettings && hasManager()) {
            sentToSettings = false;
            requestAccess();
        }
    }

    private void start() {
        if (!hasAccess()) { showAccess(); return; }
        String last = prefs.getString("last", null);
        File f = last == null ? null : new File(last);
        showBrowse(f != null && f.isDirectory() && f.canRead() ? f : null);
    }

    // ---------- frame ----------

    /** Clears everything and lays out header, body and bottom buttons. */
    private void frame(Screen s, String subtitle, View body, View... buttons) {
        frameWithLeft(s, subtitle, body, null, buttons);
    }

    /** As {@link #frame}, with an optional view at the bottom left, opposite the buttons. */
    private void frameWithLeft(Screen s, String subtitle, View body, View left, View... buttons) {
        if (s != Screen.INVENTORY) stopServer(); // the phone page only runs while its screen is showing
        screen = s;
        root.removeAllViews();
        LinearLayout header = Ui.row(this);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        int iz = Ui.dp(this, 36);
        header.addView(icon, new LinearLayout.LayoutParams(iz, iz));
        LinearLayout titles = Ui.column(this);
        titles.setPadding(Ui.dp(this, 12), 0, 0, 0);
        titles.addView(Ui.oneLine(this, "FixMyRips", 20, Ui.TEXT, true));
        if (subtitle != null) titles.addView(Ui.oneLine(this, subtitle, 13, Ui.SUB, false));
        header.addView(titles, Ui.weight(1));
        TextView credit = Ui.oneLine(this, "by @malbers", 13, Ui.SUB, false);
        credit.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), 0, Ui.dp(this, 8));
        credit.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL)));
            } catch (Exception ignored) {
                // No browser on this device; the credit stays as text.
            }
        });
        header.addView(credit, Ui.wrap(Ui.dp(this, 12)));
        root.addView(header);

        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        bp.topMargin = Ui.dp(this, 12);
        bp.bottomMargin = Ui.dp(this, 12);
        root.addView(body, bp);

        if (buttons.length > 0 || left != null) {
            LinearLayout bar = Ui.row(this);
            if (left != null) bar.addView(left);
            // Zero height: a bare View sized wrap_content grows to fill the screen and squeezes the list out.
            bar.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
            for (View b : buttons) bar.addView(b, Ui.wrap(Ui.dp(this, 10)));
            root.addView(bar);
        }
    }

    // ---------- update check ----------

    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    /** At most once a day, ask GitHub for the latest release; the answer is kept for the pill below. */
    private void checkForUpdate() {
        long now = System.currentTimeMillis();
        if (now - prefs.getLong("upd_checked", 0) < DAY_MS) return;
        prefs.edit().putLong("upd_checked", now).apply();
        new Thread(() -> {
            UpdateCheck.Release r = UpdateCheck.latest(new UrlHttp(BuildConfig.USER_AGENT));
            if (r == null) return;
            prefs.edit().putString("upd_version", r.version).putString("upd_url", r.url).apply();
            runOnUiThread(() -> {
                if (screen == Screen.BROWSE) showBrowse(browseDir);
            });
        }, "update-check").start();
    }

    /** "Update available" pill that opens the download in the browser, or null when up to date. */
    private View updatePill() {
        String v = prefs.getString("upd_version", null);
        String url = prefs.getString("upd_url", null);
        if (v == null || url == null || !UpdateCheck.isNewer(v, BuildConfig.VERSION_NAME)) return null;
        updateText = Ui.text(this, "", 15, Ui.GOOD, true);
        updateText.setBackground(Ui.rounded(this, Ui.CARD, 24));
        int h = Ui.dp(this, 18);
        updateText.setPadding(h, Ui.dp(this, 12), h, Ui.dp(this, 12));
        showUpdateState(v);
        updateText.setOnClickListener(x -> {
            if (downloadId < 0 || "failed".equals(downloadState)) downloadUpdate(v, url);
        });
        return updateText;
    }

    private TextView updateText;
    private long downloadId = -1;
    private String downloadState; // null, "running", "done", "failed"

    private void showUpdateState(String v) {
        if (updateText == null) return;
        if ("running".equals(downloadState)) {
            updateText.setTextColor(Ui.ACCENT);
            updateText.setText("Downloading " + v + "…");
        } else if ("done".equals(downloadState)) {
            updateText.setTextColor(Ui.GOOD);
            updateText.setText("Saved. Open Files › Storage › Download and tap it to install");
        } else if ("failed".equals(downloadState)) {
            updateText.setTextColor(Ui.BAD);
            updateText.setText("Download failed · tap to try again");
        } else {
            updateText.setTextColor(Ui.GOOD);
            updateText.setText("Update available: " + v + " · Download");
        }
    }

    /**
     * Saves the APK to the shared Download folder with Android's own download service, so no browser
     * is needed (most Eversolos have none). Falls back to a browser only if that service is missing.
     */
    private void downloadUpdate(String v, String url) {
        DownloadManager dm = getSystemService(DownloadManager.class);
        try {
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url))
                    .setTitle("FixMyRips " + v)
                    .setMimeType("application/vnd.android.package-archive")
                    .addRequestHeader("User-Agent", BuildConfig.USER_AGENT)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "FixMyRips-" + v + ".apk");
            downloadId = dm.enqueue(req);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {
                downloadState = "failed";
                showUpdateState(v);
            }
            return;
        }
        downloadState = "running";
        showUpdateState(v);
        pollDownload(dm, v);
    }

    private void pollDownload(DownloadManager dm, String v) {
        root.postDelayed(() -> {
            int status = -1;
            try (Cursor c = dm.query(new DownloadManager.Query().setFilterById(downloadId))) {
                if (c != null && c.moveToFirst()) status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            } catch (Exception ignored) {
                // treated as failed below
            }
            if (status == DownloadManager.STATUS_SUCCESSFUL) downloadState = "done";
            else if (status == DownloadManager.STATUS_FAILED || status == -1) downloadState = "failed";
            else {
                pollDownload(dm, v);
                return;
            }
            showUpdateState(v);
        }, 500);
    }

    private LinearLayout card() {
        LinearLayout c = Ui.column(this);
        c.setBackground(Ui.rounded(this, Ui.CARD, 16));
        int p = Ui.dp(this, 6);
        c.setPadding(p, p, p, p);
        return c;
    }

    private ListView list(ItemAdapter adapter) {
        ListView l = new ListView(this);
        l.setAdapter(adapter);
        l.setDivider(null);
        l.setSelector(Ui.rounded(this, Ui.CARD_HI, 10));
        l.setCacheColorHint(0);
        return l;
    }

    private TextView chip(String s, int color) {
        TextView t = Ui.text(this, s, 15, color, true);
        t.setBackground(Ui.rounded(this, Ui.CARD, 18));
        int h = Ui.dp(this, 14);
        t.setPadding(h, Ui.dp(this, 7), h, Ui.dp(this, 7));
        return t;
    }

    // ---------- access ----------

    private boolean hasManager() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
    }

    private boolean hasLegacy() {
        return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    // Both are needed on Android 11 with targetSdk 29: All files access alone leaves attached drives looking empty.
    private boolean hasAccess() {
        return hasManager() && hasLegacy();
    }

    private void showAccess() {
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        body.addView(Ui.text(this, "One permission first", 18, Ui.TEXT, true));
        TextView t = Ui.text(this, "FixMyRips needs access to your music folders to check them and, only when you tap Fix, correct their tags. "
                + "It never changes the audio, and never moves, renames or deletes a file. Every fix can be undone.\n\n"
                + "Two quick steps: turn on \"Allow access to manage all files\" and come back, then tap Allow on the pop-up.", 15, Ui.SUB, false);
        t.setPadding(0, Ui.dp(this, 8), 0, 0);
        body.addView(t);
        frame(Screen.ACCESS, null, body, Ui.button(this, "Grant access", true, v -> requestAccess()));
    }

    private void requestAccess() {
        if (hasManager()) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_LEGACY);
            return;
        }
        sentToSettings = true;
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        if (req == REQ_LEGACY && hasAccess()) start();
    }

    // ---------- browse ----------

    private void showBrowse(File dir) {
        browseDir = dir;
        ItemAdapter adapter = new ItemAdapter(this);
        if (dir == null) {
            for (File[] v : volumes()) {
                adapter.add(new ItemAdapter.Item(v[1].getName(), v[0].getPath(), "›", Ui.SUB, null, false, v[0]).withIcon(R.drawable.ic_drive));
            }
        } else {
            File[] kids = dir.listFiles(f -> f.isDirectory() && !f.getName().startsWith("."));
            if (kids != null) {
                Arrays.sort(kids, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
                // The folder's date tells two copies of one album apart (ripped vs copied in later).
                java.text.DateFormat df = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM);
                for (File k : kids) {
                    long t = k.lastModified();
                    String status = t > 0 ? df.format(new java.util.Date(t)) + "  ›" : "›";
                    adapter.add(new ItemAdapter.Item("/" + k.getName(), null, status, Ui.SUB, null, false, k).withIcon(R.drawable.ic_folder));
                }
            }
            if (adapter.getCount() == 0) adapter.add(new ItemAdapter.Item("No folders in here", "Scan it, or go up", null, Ui.SUB, null, false, null));
        }
        LinearLayout body = card();
        ListView l = list(adapter);
        l.setOnItemClickListener((p, v, pos, id) -> {
            Object tag = adapter.getItem(pos).tag;
            if (tag instanceof File) showBrowse((File) tag);
        });
        body.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        String sub = dir == null ? "Choose where your music is" : dir.getPath();
        // Rip Inventory sits bottom left, away from the device nav rail on the right; the update pill follows it.
        LinearLayout left = Ui.row(this);
        left.addView(Ui.button(this, "Rip Inventory", v -> showInventory(() -> showBrowse(dir))));
        View update = updatePill();
        if (update != null) left.addView(update, Ui.wrap(Ui.dp(this, 10)));
        if (dir == null) {
            frameWithLeft(Screen.BROWSE, sub, body, left);
        } else {
            frameWithLeft(Screen.BROWSE, sub, body, left,
                    Ui.button(this, "Up", v -> goUp()),
                    Ui.button(this, "Scan this folder", true, v -> startScan(dir)));
        }
    }

    /** {dir, label-as-File-name} pairs for mounted storage. */
    private List<File[]> volumes() {
        List<File[]> out = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 30) {
            for (StorageVolume v : getSystemService(StorageManager.class).getStorageVolumes()) {
                if (!Environment.MEDIA_MOUNTED.equals(v.getState()) || v.getDirectory() == null) continue;
                out.add(new File[]{v.getDirectory(), new File(v.getDescription(this))});
            }
        } else {
            out.add(new File[]{Environment.getExternalStorageDirectory(), new File("Internal storage")});
            File[] others = new File("/storage").listFiles();
            if (others != null) for (File f : others) {
                if (f.getName().equals("emulated") || f.getName().equals("self") || !f.canRead()) continue;
                out.add(new File[]{f, new File(f.getName())});
            }
        }
        return out;
    }

    private boolean isVolumeRoot(File f) {
        for (File[] v : volumes()) if (v[0].equals(f)) return true;
        return false;
    }

    private void goUp() {
        if (browseDir == null) return;
        showBrowse(isVolumeRoot(browseDir) ? null : browseDir.getParentFile());
    }

    // ---------- check: find the albums, rip-check each, plan its fixes (nothing is written) ----------

    /** One album's check result and planned fixes. */
    private static final class Row {
        final Album album;
        final RipCheck.Result check;
        /** What the dated-folder check found for this album, or null. Kept so every re-plan uses it. */
        TimestampDiscs.Hint hint;
        /** What the title lookup found for a "Track 01" album, or null. Kept so every re-plan uses it. */
        TitleLookup.Found titles;
        FixPlanner.Plan plan;

        Row(Album album, RipCheck.Result check, FixPlanner.Plan plan) {
            this.album = album;
            this.check = check;
            this.plan = plan;
        }

        FixPlanner.Plan replan() {
            return FixPlanner.plan(album, check, hint, titles);
        }

        String artist() {
            if (check != null && check.artist != null) return check.artist;
            File p = album.dir.getParentFile();
            return p == null ? null : p.getName();
        }
    }

    private final List<Row> rows = new ArrayList<>();
    /** Artists spelled two ways in the last scan ("Beatles" / "The Beatles"), for the owner to choose. */
    private List<ArtistNames.Group> artistGroups = new ArrayList<>();
    private static final Object ARTISTS_ROW = new Object();
    private volatile boolean cancelled;
    private int planned;

    private void startScan(File dir) {
        prefs.edit().putString("last", dir.getPath()).apply();
        scanRoot = dir;
        rows.clear();
        artistGroups = new ArrayList<>();
        cancelled = false;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout body = Ui.column(this);
        TextView count = Ui.oneLine(this, "Looking for albums…", 13, Ui.SUB, true);
        body.addView(count);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.CARD_HI));
        body.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 10)));
        TextView nowBy = Ui.oneLine(this, "", 14, Ui.SUB, false);
        nowBy.setPadding(0, Ui.dp(this, 10), 0, 0);
        body.addView(nowBy);
        TextView now = Ui.oneLine(this, "", 18, Ui.TEXT, true);
        now.setPadding(0, 0, 0, Ui.dp(this, 10));
        body.addView(now);
        ItemAdapter found = new ItemAdapter(this);
        LinearLayout box = card();
        ListView l = list(found);
        l.setTranscriptMode(AbsListView.TRANSCRIPT_MODE_ALWAYS_SCROLL);
        box.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        body.addView(box, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        Button stop = Ui.button(this, "Stop", null);
        stop.setOnClickListener(v -> {
            cancelled = true;
            stop.setEnabled(false);
            stop.setText("Stopping after this album…");
        });
        frame(Screen.CHECKING, "Checking " + dir.getName() + " · nothing is changed", body, stop);

        new Thread(() -> {
            com.malbers.fixmyrips.core.ScanResult found0 = AlbumScanner.scan(dir);
            List<Album> all = new ArrayList<>(found0.missing);
            all.addAll(found0.withArt);
            all.sort(Comparator.comparing(a -> a.dir.getPath().toLowerCase(Locale.ROOT)));
            planned = all.size();
            runOnUiThread(() -> bar.setMax(Math.max(1, all.size())));
            // One client for both, so MusicBrainz's one-request-a-second limit holds across them.
            UrlHttp http = new UrlHttp(BuildConfig.USER_AGENT);
            RipCheck check = new RipCheck(http);
            TitleLookup titleLookup = new TitleLookup(http);
            List<LibraryIndex.Entry> listed = new ArrayList<>();
            List<Row> made = new ArrayList<>();
            for (int i = 0; i < all.size() && !cancelled; i++) {
                Album a = all.get(i);
                int n = i;
                runOnUiThread(() -> {
                    count.setText((n + 1) + " of " + all.size());
                    nowBy.setText(parentName(a));
                    now.setText(a.dir.getName());
                });
                RipCheck.Result r = check.check(a);
                // Asks MusicBrainz only for albums labelled "Track 01"...; null for every other album.
                TitleLookup.Found t = titleLookup.find(a, r);
                Row row = new Row(a, r, FixPlanner.plan(a, r, null, t));
                row.titles = t;
                listed.add(LibraryIndex.entry(a, r, row.plan));
                made.add(row);
                runOnUiThread(() -> {
                    rows.add(row);
                    bar.setProgress(rows.size());
                    if (row.plan.fixable() || !row.plan.reRip.isEmpty()) found.add(rowItem(row));
                });
            }
            // Discs the ripper put in a dated folder ("Album-20250824181140") need every album of the set, so
            // they are worked out once the whole folder is checked. Without dated folders this asks nothing.
            if (!cancelled) {
                runOnUiThread(() -> {
                    nowBy.setText("");
                    now.setText("Matching dated disc folders on MusicBrainz…");
                });
                Map<File, TimestampDiscs.Hint> hints = new TimestampDiscs(new UrlHttp(BuildConfig.USER_AGENT)).find(all);
                for (int i = 0; i < made.size(); i++) {
                    Row row = made.get(i);
                    TimestampDiscs.Hint h = hints.get(row.album.dir);
                    if (h == null) continue;
                    row.hint = h;
                    row.plan = row.replan();
                    listed.set(i, LibraryIndex.entry(row.album, row.check, row.plan));
                }
            }
            // Artists spelled two ways across the folder: found here, chosen by the owner on their own screen.
            if (!cancelled) {
                Map<Album, String> artistOf = new java.util.LinkedHashMap<>();
                for (Row row : made) artistOf.put(row.album, TagReader.read(row.album.firstAudio).bestArtist());
                List<ArtistNames.Group> groups = ArtistNames.find(artistOf);
                runOnUiThread(() -> artistGroups = groups);
            }
            // A finished scan replaces this folder's part of the library list; a stopped one is not saved,
            // since it would drop the albums it never reached.
            if (!cancelled) {
                try {
                    LibraryIndex.load(indexFile()).merge(dir, listed, System.currentTimeMillis()).save(indexFile());
                } catch (Exception ignored) {
                    // Rip Inventory says when there is no list; the check results stand on their own.
                }
            }
            runOnUiThread(() -> {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (screen == Screen.CHECKING) showResults();
            });
        }, "check").start();
    }

    private List<Row> fixable() {
        List<Row> out = new ArrayList<>();
        for (Row r : rows) if (r.plan.fixable()) out.add(r);
        return out;
    }

    private ItemAdapter.Item rowItem(Row r) {
        String artist = r.artist();
        List<String> parts = new ArrayList<>();
        if (r.plan.fixable()) parts.add(describeChanges(r.plan));
        if (!r.plan.reRip.isEmpty()) parts.add("re-rip: " + String.join(" · ", r.plan.reRip));
        boolean copy = r.hint != null && r.hint.secondCopy;
        String status;
        int color;
        if (copy && !r.plan.fixable() && r.plan.reRip.isEmpty()) {
            // Two rips of one disc: say so on the row, the album screen explains which other folder.
            status = "2nd copy";
            color = Ui.ACCENT;
        } else if (r.plan.fixable()) {
            status = "Fixable";
            color = Ui.ACCENT;
        } else if (!r.plan.reRip.isEmpty()) {
            status = "Re-rip";
            color = Ui.BAD;
        } else if (r.check != null && r.check.skipped != null) {
            status = "Not checked";
            color = Ui.SUB;
        } else {
            status = "OK";
            color = Ui.GOOD;
        }
        if (copy && !status.equals("2nd copy")) parts.add("2nd copy of this album");
        String sub = (artist != null ? artist + " · " : "") + (parts.isEmpty() ? "" : String.join(" · ", parts));
        return new ItemAdapter.Item(r.album.dir.getName(), sub, status, color, null, false, r);
    }

    /** "track numbers from 0 · track total · disc number" for the tags a plan touches. */
    private static String describeChanges(FixPlanner.Plan p) {
        List<String> what = new ArrayList<>();
        for (FixPlanner.Change c : p.changes) {
            String w;
            switch (c.key) {
                case "TRACKNUMBER": w = "track numbers from 0"; break;
                case "TRACKTOTAL": w = "track total"; break;
                case "DISCNUMBER": w = "disc number"; break;
                case "DISCTOTAL": w = "disc total"; break;
                case "ARTIST": case "ALBUMARTIST": case "ALBUM ARTIST": w = "artist name"; break;
                case "TITLE": w = "track titles"; break;
                default: w = c.key.toLowerCase(Locale.ROOT);
            }
            if (!what.contains(w)) what.add(w);
        }
        if (!p.renames.isEmpty()) what.add("file names (optional)");
        return String.join(", ", what);
    }

    private void showResults() {
        int fix = 0, rerip = 0, ok = 0, skipped = 0;
        List<ItemAdapter.Item> shown = new ArrayList<>();
        List<ItemAdapter.Item> rerips = new ArrayList<>();
        List<ItemAdapter.Item> copies = new ArrayList<>(); // fine on their own, but worth seeing: two rips of one disc
        for (Row r : rows) {
            if (r.plan.fixable()) {
                fix++;
                shown.add(rowItem(r));
            } else if (!r.plan.reRip.isEmpty()) {
                rerip++;
                rerips.add(rowItem(r));
            } else if (r.check != null && r.check.skipped != null) {
                skipped++;
            } else {
                ok++;
                if (r.hint != null && r.hint.secondCopy) copies.add(rowItem(r));
            }
        }
        // Re-rip albums that are also fixable already show above; the rest follow.
        for (Row r : rows) if (r.plan.fixable() && !r.plan.reRip.isEmpty()) rerip++;
        boolean onlyCopies = shown.isEmpty() && rerips.isEmpty() && !copies.isEmpty();
        shown.addAll(rerips);
        shown.addAll(copies);
        if (!artistGroups.isEmpty()) {
            ArtistNames.Group g0 = artistGroups.get(0);
            shown.add(0, new ItemAdapter.Item("Artist names: " + artistGroups.size() + (artistGroups.size() == 1 ? " artist" : " artists") + " spelled two ways",
                    "e.g. " + g0.majority().name + " / " + g0.spellings.get(1).name + " · you choose which spelling to keep",
                    "Choose", Ui.ACCENT, null, false, ARTISTS_ROW));
        }

        LinearLayout body = Ui.column(this);
        LinearLayout chips = Ui.row(this);
        chips.addView(chip(fix + " fixable", fix == 0 ? Ui.SUB : Ui.ACCENT));
        chips.addView(chip(rerip + " re-rip", rerip == 0 ? Ui.SUB : Ui.BAD), Ui.wrap(Ui.dp(this, 8)));
        chips.addView(chip(ok + " OK", Ui.GOOD), Ui.wrap(Ui.dp(this, 8)));
        chips.addView(chip(skipped + " not checked", Ui.SUB), Ui.wrap(Ui.dp(this, 8)));
        body.addView(chips);

        String note = (cancelled ? "Stopped after " + rows.size() + " of " + planned + " albums. " : "")
                + (shown.isEmpty() ? "Nothing to fix and nothing to re-rip in the albums checked."
                    : onlyCopies ? "Nothing to fix and nothing to re-rip. These look like two rips of the same disc: tap one to see which folders."
                    : "Tap an album to see exactly what would change. Nothing changes until you tap Fix.");
        TextView n = Ui.text(this, note, 15, Ui.TEXT, false);
        n.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), 0, Ui.dp(this, 8));
        body.addView(n);

        ItemAdapter adapter = new ItemAdapter(this);
        adapter.addAll(shown);
        LinearLayout box = card();
        ListView l = list(adapter);
        l.setOnItemClickListener((p, v, pos, id) -> {
            Object tag = adapter.getItem(pos).tag;
            if (tag == ARTISTS_ROW) showArtists();
            else if (tag instanceof Row) showAlbum((Row) tag);
        });
        box.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        body.addView(box, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        Button save = Ui.button(this, "Save report", null);
        save.setOnClickListener(v -> {
            File f = saveReport();
            save.setText(f != null ? "Saved: Download/" + f.getName() : "Couldn't save the report");
            save.setEnabled(f == null);
        });
        // Undo history and Save report sit bottom left, clear of the device nav rail on the right.
        LinearLayout left = Ui.row(this);
        left.addView(Ui.button(this, "Undo history", v -> showUndo()));
        left.addView(save, Ui.wrap(Ui.dp(this, 10)));
        List<View> buttons = new ArrayList<>();
        buttons.add(Ui.button(this, "Choose another folder", v -> showBrowse(scanRoot)));
        List<Row> todo = fixable();
        if (!todo.isEmpty()) buttons.add(Ui.button(this, "Fix all (" + todo.size() + ")", true, v -> confirmFix(todo)));
        frameWithLeft(Screen.RESULTS, scanRoot.getPath(), body, left, buttons.toArray(new View[0]));
    }

    // ---------- one album: the before → after preview ----------

    /**
     * Two layers: a plain-English card per kind of fix (what's wrong, why it matters, what the fix does),
     * then every file's change with the exact tag name in brackets for anyone who wants it.
     */
    private void showAlbum(Row r) {
        ItemAdapter adapter = new ItemAdapter(this);
        List<String> kinds = new ArrayList<>();
        for (FixPlanner.Change c : r.plan.changes) if (!kinds.contains(c.key)) kinds.add(c.key);
        for (String k : kinds) {
            String[] e = explain(k, r);
            adapter.add(new ItemAdapter.Item(e[0], e[1], "why", Ui.ACCENT, null, false, null).withWrap());
        }
        for (String p : r.plan.reRip) {
            adapter.add(new ItemAdapter.Item("Some tracks need ripping again", p
                    + ". Changing tags can't bring back missing or damaged audio; rip those tracks from the CD again.", "can't fix", Ui.BAD, null, false, null).withWrap());
        }
        for (FixPlanner.Change c : r.plan.changes) {
            adapter.add(new ItemAdapter.Item(c.file.getName(), plainKey(c.key) + ":  " + (c.from == null || c.from.isEmpty() ? "none" : c.from) + "  →  " + c.to
                    + "     (" + c.key + ")", "change", Ui.SUB, null, false, null));
        }
        if (!r.plan.renames.isEmpty()) {
            adapter.add(new ItemAdapter.Item("The file names are placeholders (optional fix)",
                    "The files are named " + r.plan.renames.get(0).from.getName() + " and so on instead of the song. File browsers, "
                    + "computers and backups show the file name, not the tags. This renames each file to its track number and title. "
                    + "It is a separate choice: you tick it on the next screen, and Undo renames the files back.", "optional", Ui.ACCENT, null, false, null).withWrap());
            for (FixPlanner.Rename n : r.plan.renames) {
                adapter.add(new ItemAdapter.Item(n.from.getName(), "File name:  →  " + n.to.getName(), "rename", Ui.SUB, null, false, null));
            }
            for (File l : r.plan.lists) {
                adapter.add(new ItemAdapter.Item(l.getName(), "Also updated: it lists the tracks by file name, so the new names go in too.",
                        "rename", Ui.SUB, null, false, null).withWrap());
            }
        }
        for (String p : r.plan.notes) adapter.add(new ItemAdapter.Item("Left alone, on purpose", p, null, Ui.SUB, null, false, null).withWrap());

        LinearLayout body = Ui.column(this);
        String by = basisPlain(r.check);
        TextView n = Ui.text(this, (r.plan.fixable()
                ? "Only the labels stored inside the files (their tags) change, never the music: each file's audio is "
                    + "fingerprinted before and after. " + Math.max(r.plan.files().size(), r.plan.renames.size()) + " files. You can undo this later."
                : "Nothing here can be fixed by changing tags.") + (by.isEmpty() ? "" : "\n" + by), 15, Ui.TEXT, false);
        n.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 8));
        body.addView(n);
        LinearLayout box = card();
        box.addView(list(adapter), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        body.addView(box, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        String title = (r.artist() != null ? r.artist() + " · " : "") + r.album.dir.getName();
        if (r.plan.fixable()) {
            List<Row> one = new ArrayList<>();
            one.add(r);
            frame(Screen.ALBUM, title, body, Ui.button(this, "Back", v -> showResults()),
                    Ui.button(this, "Fix this album", true, v -> confirmFix(one)));
        } else {
            frame(Screen.ALBUM, title, body, Ui.button(this, "Back", true, v -> showResults()));
        }
    }

    /** {headline, explanation} in plain words for one kind of change. */
    private static String[] explain(String key, Row r) {
        int files = r.plan.files().size();
        String to = null;
        for (FixPlanner.Change c : r.plan.changes) if (c.key.equals(key)) { to = c.to; break; }
        switch (key) {
            case "TRACKNUMBER":
                return new String[] {"Track numbers are off by one",
                        "The CD ripper numbered these tracks from 0 instead of 1, so track 1 is labelled 0, track 2 is labelled 1, and so on. "
                        + "Players and apps can show the wrong numbers or sort the album oddly. The fix renumbers them to match the file names."};
            case "TRACKTOTAL":
                return new String[] {"The album's track count is missing",
                        "The files don't say how many tracks the album has. Players and apps use it to show \"track 3 of " + to + "\" "
                        + "and to notice when a track is missing. The online check confirmed " + to + " tracks and all " + files
                        + " are here, so the fix adds " + to + "."};
            case "DISCNUMBER":
                if (r.hint != null && r.hint.disc != null) {
                    return new String[] {"Which disc this is isn't recorded",
                            "This folder is disc " + to + " of a " + r.hint.total + "-disc set. The CD ripper gave the folder a date and time "
                            + "instead of a disc number, and the files don't say which disc it is either. MusicBrainz lists these exact "
                            + "tracks, in this order, as disc " + to + ", so the fix adds " + to + ". The folder name stays as it is."};
                }
                return new String[] {"Which disc this is isn't recorded",
                        "This folder is disc " + to + " of a set, but the files don't say so. Without it, players can mix the discs "
                        + "together or put them in the wrong order. The fix takes the disc number from the folder name."};
            case "DISCTOTAL":
                if (r.hint != null && r.hint.disc != null) {
                    return new String[] {"The number of discs in the set is missing",
                            "The files don't say how many discs the set has. MusicBrainz lists it as " + to + " discs, so the fix adds " + to + "."};
                }
                return new String[] {"The number of discs in the set is missing",
                        "The files don't say how many discs the set has. The other disc folders are all here (" + to
                        + " in total), so the fix adds " + to + "."};
            case "TITLE": {
                int n = 0;
                for (FixPlanner.Change c : r.plan.changes) if (c.key.equals("TITLE")) n++;
                return new String[] {"The song titles are missing",
                        "The files are labelled \"Track 01\", \"Track 02\" and so on instead of the song names, which is what the CD ripper "
                        + "writes when it can't find the disc online. MusicBrainz lists an edition of this album with exactly these "
                        + files + " tracks, each within " + (TitleLookup.TOLERANCE_MS / 1000) + " seconds of your file's length, so the fix adds "
                        + (n == 1 ? "the title" : "the " + n + " titles") + " it lists. Tracks that already have a real title keep it."};
            }
            default:
                return new String[] {plainKey(key), "This tag is set or corrected."};
        }
    }

    private static String plainKey(String key) {
        switch (key) {
            case "TRACKNUMBER": return "Track number";
            case "TRACKTOTAL": return "Tracks on album";
            case "DISCNUMBER": return "Disc number";
            case "DISCTOTAL": return "Discs in set";
            case "ARTIST": return "Artist";
            case "TITLE": return "Title";
            case "ALBUMARTIST": case "ALBUM ARTIST": return "Album artist";
            default: return key;
        }
    }

    /** Where the album was checked, in plain words; empty when it wasn't. */
    private static String basisPlain(RipCheck.Result check) {
        if (check == null || check.basis == null) return "";
        if (RipCheck.BY_ID.equals(check.basis)) return "Checked against MusicBrainz, the free online music database, using the album ID already in your files.";
        if (RipCheck.BY_SEARCH.equals(check.basis)) return "Checked against MusicBrainz, the free online music database, found by artist and album name.";
        return "Checked using the track numbers in your files (no online match).";
    }

    // ---------- confirm, fix, report ----------

    private void confirmFix(List<Row> todo) {
        int changes = 0, files = 0, renames = 0;
        FixPlanner.Rename example = null;
        for (Row r : todo) {
            changes += r.plan.changes.size();
            files += r.plan.files().size();
            renames += r.plan.renames.size();
            if (example == null && !r.plan.renames.isEmpty()) example = r.plan.renames.get(0);
        }
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        body.addView(Ui.text(this, todo.size() == 1 ? "Fix " + label(todo.get(0)) + "?" : "Fix " + todo.size() + " albums?", 20, Ui.TEXT, true));
        TextView t = Ui.text(this, (todo.size() == 1 ? "" : names(todo) + "\n\n")
                + (changes > 0 ? changes + " tag changes in " + files + " files.\n\n" : "No tag changes.\n\n")
                + "Only the tags change. Each file's music is fingerprinted before and after; if anything else changed, "
                + "the file is put back straight away.\n\n"
                + "Every fix is saved in Undo history, so you can put the old tags back later. "
                + "(Undo records are kept in Download/FixMyRips/undo, so they survive reinstalling the app.)", 15, Ui.SUB, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        // A long album list pushes the explanation below the card's edge; scrolling keeps all of it readable.
        ScrollView scroll = new ScrollView(this);
        scroll.addView(t);
        body.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        // Renaming files is its own permission: off until the owner ticks it.
        CheckBox rename = new CheckBox(this);
        Button fix = Ui.button(this, "Fix", true, null);
        if (renames > 0) {
            rename.setText("Also rename " + renames + (renames == 1 ? " file" : " files") + " to track number and title (e.g. "
                    + example.from.getName() + " → " + example.to.getName() + "). Undo renames them back.");
            rename.setTextSize(15);
            rename.setTextColor(Ui.TEXT);
            rename.setButtonTintList(ColorStateList.valueOf(Ui.ACCENT));
            rename.setPadding(Ui.dp(this, 6), Ui.dp(this, 8), 0, Ui.dp(this, 8));
            rename.setOnCheckedChangeListener((b, on) -> fix.setEnabled(on || todoHasTagChanges(todo)));
            body.addView(rename);
        }
        fix.setEnabled(todoHasTagChanges(todo));
        fix.setOnClickListener(v -> {
            // Without the renames, albums that only had renames on offer have nothing to do.
            List<Row> go = new ArrayList<>();
            for (Row r : todo) if (rename.isChecked() || !r.plan.changes.isEmpty()) go.add(r);
            startFix(go, rename.isChecked());
        });
        frame(Screen.CONFIRM, scanRoot.getPath(), body,
                Ui.button(this, "Cancel", v -> showResults()), fix);
    }

    private static boolean todoHasTagChanges(List<Row> todo) {
        for (Row r : todo) if (!r.plan.changes.isEmpty()) return true;
        return false;
    }

    private void startFix(List<Row> todo, boolean rename) {
        cancelled = false;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout body = Ui.column(this);
        TextView count = Ui.oneLine(this, "", 13, Ui.SUB, true);
        body.addView(count);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(todo.size());
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.CARD_HI));
        body.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 10)));
        ItemAdapter log = new ItemAdapter(this);
        LinearLayout box = card();
        ListView l = list(log);
        l.setTranscriptMode(AbsListView.TRANSCRIPT_MODE_ALWAYS_SCROLL);
        box.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        lp.topMargin = Ui.dp(this, 12);
        body.addView(box, lp);
        Button stop = Ui.button(this, "Stop", null);
        stop.setOnClickListener(v -> {
            cancelled = true;
            stop.setEnabled(false);
            stop.setText("Stopping after this album…");
        });
        frame(Screen.FIXING, "Fixing tags", body, stop);

        File undoDir = undoDir();
        long run = System.currentTimeMillis(); // every album fixed here can be undone together
        new Thread(() -> {
            List<Row> fixedRows = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            for (int i = 0; i < todo.size() && !cancelled; i++) {
                Row r = todo.get(i);
                int n = i;
                runOnUiThread(() -> count.setText((n + 1) + " of " + todo.size() + " · " + r.album.dir.getName()));
                ItemAdapter.Item item;
                try {
                    FixPlanner.Plan p = rename ? r.plan : r.plan.withoutRenames();
                    Fixer.fix(p, undoDir, System.currentTimeMillis(), run);
                    fixedRows.add(r);
                    item = new ItemAdapter.Item(r.album.dir.getName(), describeChanges(p).replace(" (optional)", ""), "Fixed", Ui.GOOD, null, false, null);
                } catch (Exception e) {
                    failed.add(r.album.dir.getName() + ": " + e.getMessage());
                    item = new ItemAdapter.Item(r.album.dir.getName(), e.getMessage(), "Not fixed", Ui.BAD, null, false, null);
                }
                r.plan = r.replan();
                ItemAdapter.Item shown = item;
                runOnUiThread(() -> {
                    log.add(shown);
                    bar.setProgress(n + 1);
                });
            }
            runOnUiThread(() -> {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                showFixReport(fixedRows, failed, todo.size());
            });
        }, "fix").start();
    }

    private void showFixReport(List<Row> done, List<String> failed, int planned) {
        int fixed = done.size();
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        String head = fixed == 1 ? "Fixed " + label(done.get(0)) : "Fixed " + fixed + " albums";
        body.addView(Ui.text(this, head, 20, fixed == 0 ? Ui.SUB : Ui.GOOD, true));
        StringBuilder b = new StringBuilder();
        if (fixed > 1) b.append(names(done)).append("\n\n");
        if (cancelled) b.append("Stopped after ").append(fixed + failed.size()).append(" of ").append(planned).append(".\n\n");
        if (!failed.isEmpty()) {
            b.append("Not fixed, nothing changed in these:\n");
            for (String f : failed) b.append("• ").append(f).append('\n');
            b.append('\n');
        }
        b.append("Now update your library on the Eversolo so it reads the new tags (it may start on its own).\n\n")
                .append("Changed your mind? Undo history puts the old tags back.");
        TextView t = Ui.text(this, b.toString(), 15, Ui.TEXT, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        body.addView(t);
        frameWithLeft(Screen.REPORT, scanRoot.getPath(), body,
                Ui.button(this, "Undo history", v -> showUndo()),
                Ui.button(this, "Back to results", true, v -> showResults()));
    }

    // ---------- undo history ----------

    private void showUndo() {
        File[] recs = undoDir().listFiles(f -> f.getName().endsWith(".json"));
        ItemAdapter adapter = new ItemAdapter(this);
        List<ItemAdapter.Item> all = new ArrayList<>();    // newest first, runs grouped under "Undo all"
        List<ItemAdapter.Item> albums = new ArrayList<>(); // one row per album, for search and A-Z
        if (recs != null) {
            Arrays.sort(recs, (a, b) -> b.getName().compareTo(a.getName()));
            SimpleDateFormat when = new SimpleDateFormat("MMM d, HH:mm", Locale.US);
            // Group by run, newest first, so a Fix all run can be undone in one go.
            Map<String, List<File>> runs = new java.util.LinkedHashMap<>();
            Map<File, String[]> info = new HashMap<>();
            for (File rec : recs) {
                String[] d = Fixer.describe(rec);
                if (d == null) continue;
                info.put(rec, d);
                runs.computeIfAbsent(d[3], k -> new ArrayList<>()).add(rec);
            }
            for (Map.Entry<String, List<File>> run : runs.entrySet()) {
                List<File> group = run.getValue();
                if (group.size() > 1) {
                    int changes = 0;
                    for (File rec : group) changes += Integer.parseInt(info.get(rec)[2]);
                    all.add(new ItemAdapter.Item("Fix all · " + group.size() + " albums",
                            when.format(new Date(Long.parseLong(run.getKey()))) + " · " + changes + " tag changes",
                            "Undo all", Ui.ACCENT, null, false, new UndoRun(group)));
                }
                for (File rec : group) {
                    String[] d = info.get(rec);
                    File album = new File(d[0]);
                    String artist = album.getParentFile() != null ? album.getParentFile().getName() + " · " : "";
                    String sub = when.format(new Date(Long.parseLong(d[1]))) + " · " + d[2] + " tag changes";
                    // The folder was moved, renamed or deleted since the fix: say so rather than fail on tap.
                    boolean gone = !album.isDirectory();
                    if (gone) sub += " · folder moved or renamed";
                    String status = gone ? "Moved" : "Undo";
                    int color = gone ? Ui.SUB : Ui.ACCENT;
                    Object tag = gone ? new MovedRecord(rec) : rec;
                    ItemAdapter.Item row = new ItemAdapter.Item(artist + album.getName(), sub, status, color, null, false, tag);
                    all.add(group.size() > 1 ? row.withIndent() : row);
                    albums.add(new ItemAdapter.Item(artist + album.getName(), sub, status, color, null, false, tag));
                }
            }
        }
        if (all.isEmpty()) all.add(new ItemAdapter.Item("Nothing to undo", "Fixes you make show up here.", null, Ui.SUB, null, false, null));
        adapter.setAll(all);
        LinearLayout body = card();

        // Search: with many fixes the list gets long. While searching, only matching albums show (no
        // "Undo all" rows), so a filtered list can never undo a whole run by accident.
        android.widget.EditText search = new android.widget.EditText(this);
        search.setHint("Search artist or album");
        search.setSingleLine(true);
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.SUB);
        search.setTextSize(15);
        search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        // Sort: newest first (with the "Undo all" rows) or A-Z by artist and album, to scroll to one.
        List<ItemAdapter.Item> az = new ArrayList<>(albums);
        az.sort((a, b) -> Text.searchKey(a.title).compareTo(Text.searchKey(b.title)));
        boolean[] byName = {false};
        Button sort = Ui.button(this, "Sort: Newest", null);
        Runnable refresh = () -> {
            String q = Text.searchKey(search.getText().toString());
            if (q.isEmpty()) {
                adapter.setAll(byName[0] ? az : all);
                return;
            }
            List<ItemAdapter.Item> hits = new ArrayList<>();
            for (ItemAdapter.Item it : byName[0] ? az : albums) if (Text.matchesAll(Text.searchKey(it.title), q)) hits.add(it);
            if (hits.isEmpty()) hits.add(new ItemAdapter.Item("No match", "Try part of the artist or album name.", null, Ui.SUB, null, false, null));
            adapter.setAll(hits);
        };
        sort.setOnClickListener(v -> {
            byName[0] = !byName[0];
            sort.setText(byName[0] ? "Sort: A-Z" : "Sort: Newest");
            refresh.run();
        });
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable s) { refresh.run(); }
        });
        if (albums.size() > 1) {
            LinearLayout tools = Ui.row(this);
            tools.addView(search, Ui.weight(1));
            tools.addView(sort, Ui.wrap(Ui.dp(this, 10)));
            body.addView(tools, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }

        ListView l = list(adapter);
        l.setOnItemClickListener((parent, v, pos, id) -> {
            Object tag = adapter.getItem(pos).tag;
            if (tag instanceof File) confirmUndo((File) tag, adapter.getItem(pos).title.trim());
            else if (tag instanceof MovedRecord) showMoved(((MovedRecord) tag).record, adapter.getItem(pos).title.trim());
            else if (tag instanceof UndoRun) confirmUndoAll(((UndoRun) tag).records);
        });
        body.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        frame(Screen.UNDO, "Undo history · newest first", body,
                Ui.button(this, "Back", true, v -> { if (scanRoot != null && !rows.isEmpty()) showResults(); else showBrowse(browseDir); }));
    }

    private void confirmUndo(File rec, String album) {
        String[] d = Fixer.describe(rec);
        String albumPath = d == null ? null : d[0];
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        body.addView(Ui.text(this, "Put the old tags back on " + album + "?", 20, Ui.TEXT, true));
        TextView t = Ui.text(this, "Each file gets back exactly the tags (and name) it had before the fix. A file whose music has changed since "
                + "(for example after a re-rip) is left alone.", 15, Ui.SUB, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        body.addView(t);
        Button go = Ui.button(this, "Undo", true, null);
        go.setOnClickListener(v -> {
            go.setEnabled(false);
            go.setText("Undoing…");
            new Thread(() -> {
                String msg;
                try {
                    Fixer.undo(rec);
                    msg = null;
                } catch (Exception e) {
                    msg = e.getMessage();
                }
                String m = msg;
                runOnUiThread(() -> {
                    if (m == null) {
                        for (Row r : rows) if (r.album.dir.getPath().equals(albumPath)) r.plan = r.replan();
                        showUndone(album, d == null ? null : d[2]);
                    } else {
                        t.setText("Couldn't undo everything: " + m + "\n\nThe undo record is kept.");
                        t.setTextColor(Ui.BAD);
                        go.setText("Undo");
                        go.setEnabled(true);
                    }
                });
            }, "undo").start();
        });
        frame(Screen.CONFIRM, "Undo", body, Ui.button(this, "Cancel", v -> showUndo()), go);
    }

    // ---------- artist names ----------

    private void showArtists() {
        ItemAdapter adapter = new ItemAdapter(this);
        for (ArtistNames.Group g : artistGroups) {
            List<String> names = new ArrayList<>();
            List<String> counts = new ArrayList<>();
            for (ArtistNames.Spelling s : g.spellings) {
                names.add(s.name);
                counts.add(s.name + " (" + s.albums.size() + ")");
            }
            adapter.add(new ItemAdapter.Item(String.join(" / ", names), String.join(" · ", counts), "Choose", Ui.ACCENT, null, false, g));
        }
        if (adapter.getCount() == 0) adapter.add(new ItemAdapter.Item("All artist names match", "Nothing to choose.", null, Ui.SUB, null, false, null));
        LinearLayout body = Ui.column(this);
        TextView n = Ui.text(this, "The same artist is spelled more than one way in this folder, so the Eversolo lists them as "
                + "separate artists. Tap one to choose which spelling to keep. Nothing changes until you confirm.", 15, Ui.TEXT, false);
        n.setPadding(Ui.dp(this, 4), 0, 0, Ui.dp(this, 8));
        body.addView(n);
        LinearLayout box = card();
        ListView l = list(adapter);
        l.setOnItemClickListener((p, v, pos, id) -> {
            Object tag = adapter.getItem(pos).tag;
            if (tag instanceof ArtistNames.Group) showChooser((ArtistNames.Group) tag);
        });
        box.addView(l, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
        body.addView(box, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        frame(Screen.RESULTS, "Artist names", body, Ui.button(this, "Back to results", true, v -> showResults()));
    }

    /** The owner picks the spelling; the most-used one is pre-selected, never applied on its own. */
    private void showChooser(ArtistNames.Group g) {
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        ArtistNames.Spelling top = g.majority();
        body.addView(Ui.text(this, "Most of your albums say " + top.name + " (" + top.albums.size() + "). Which spelling should all "
                + g.albumCount() + " use?", 18, Ui.TEXT, true));
        android.widget.RadioGroup choices = new android.widget.RadioGroup(this);
        choices.setPadding(0, Ui.dp(this, 10), 0, 0);
        for (int i = 0; i < g.spellings.size(); i++) {
            ArtistNames.Spelling s = g.spellings.get(i);
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setId(i + 1);
            StringBuilder t = new StringBuilder(s.name + "  ·  " + s.albums.size() + (s.albums.size() == 1 ? " album" : " albums"));
            if (s.albums.size() <= 3) {
                List<String> a = new ArrayList<>();
                for (Album al : s.albums) a.add(al.dir.getName());
                t.append(": ").append(String.join(", ", a));
            }
            if (s.notChangeable > 0) t.append("  (").append(s.notChangeable).append(" MP3, can't change yet)");
            rb.setText(t.toString());
            rb.setTextColor(Ui.TEXT);
            rb.setTextSize(15);
            rb.setButtonTintList(ColorStateList.valueOf(Ui.ACCENT));
            choices.addView(rb);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(choices);
        body.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        TextView hint = Ui.text(this, "Only the artist tags change, on every track of the albums that use the other spelling. "
                + "Guest credits like \"feat.\" are left as they are. You'll see the changes before anything is written, and it can be undone.",
                13, Ui.SUB, false);
        hint.setPadding(0, Ui.dp(this, 8), 0, 0);
        body.addView(hint);

        Button go = Ui.button(this, "", true, null);
        Runnable label = () -> {
            ArtistNames.Spelling keep = g.spellings.get(choices.getCheckedRadioButtonId() - 1);
            int n = 0;
            for (ArtistNames.Spelling s : g.spellings) if (s != keep) n += s.albums.size() - s.notChangeable;
            go.setText(n == 1 ? "Change 1 album" : "Change " + n + " albums");
            go.setEnabled(n > 0);
        };
        choices.setOnCheckedChangeListener((group, id) -> label.run());
        choices.check(1); // the most-used spelling, pre-selected
        go.setOnClickListener(v -> {
            ArtistNames.Spelling keep = g.spellings.get(choices.getCheckedRadioButtonId() - 1);
            go.setEnabled(false);
            go.setText("Reading tags…");
            new Thread(() -> {
                List<Row> todo = new ArrayList<>();
                for (ArtistNames.Spelling s : g.spellings) {
                    if (s == keep) continue;
                    for (Album a : s.albums) {
                        try {
                            FixPlanner.Plan plan = ArtistNames.plan(a, s.name, keep.name);
                            if (plan.fixable()) todo.add(new Row(a, null, plan));
                        } catch (Exception ignored) {
                            // An album whose tags can't be read is left out; the rest go ahead.
                        }
                    }
                }
                runOnUiThread(() -> {
                    if (todo.isEmpty()) {
                        go.setText("Nothing to change");
                        return;
                    }
                    // The group stays listed until the next scan; choosing it again then finds nothing to change.
                    confirmFix(todo);
                });
            }, "artist-plan").start();
        });
        frame(Screen.CONFIRM, "Artist names", body, Ui.button(this, "Back", v -> showArtists()), go);
    }

    /** An undo record whose album folder is no longer where it was fixed. */
    private static final class MovedRecord {
        final File record;
        MovedRecord(File record) { this.record = record; }
    }

    /** Explains why a record can't be undone, and offers to take it off the list. */
    private void showMoved(File rec, String album) {
        String[] d = Fixer.describe(rec);
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        body.addView(Ui.text(this, "Can't undo " + album, 20, Ui.TEXT, true));
        TextView t = Ui.text(this, "The folder this fix was made in is no longer there:\n" + (d != null ? d[0] : "")
                + "\n\nIt was moved, renamed or deleted after the fix, so FixMyRips can't find the files to put the old tags back. "
                + "If you renamed it, the fix is still in the files and nothing is wrong.\n\n"
                + "You can take this entry off the list. That only removes the undo record; it changes no music.", 15, Ui.SUB, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(t);
        body.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        Button remove = Ui.button(this, "Remove from list", true, v -> {
            //noinspection ResultOfMethodCallIgnored
            rec.delete();
            showUndo();
        });
        frame(Screen.CONFIRM, "Undo", body, Ui.button(this, "Back", v -> showUndo()), remove);
    }

    /** The undo records of one Fix all run, as the tag of its "Undo all" row. */
    private static final class UndoRun {
        final List<File> records;
        UndoRun(List<File> records) { this.records = records; }
    }

    private void confirmUndoAll(List<File> recs) {
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        body.addView(Ui.text(this, "Put the old tags back on all " + recs.size() + " albums from this Fix all?", 20, Ui.TEXT, true));
        TextView t = Ui.text(this, "Each album is undone the same way as on its own: every file gets back exactly the tags it had "
                + "before the fix, and a file whose music has changed since is left alone. Albums that can't be undone keep "
                + "their undo record, so you can try them again.", 15, Ui.SUB, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        body.addView(t);
        Button go = Ui.button(this, "Undo all", true, null);
        go.setOnClickListener(v -> {
            go.setEnabled(false);
            new Thread(() -> {
                int done = 0;
                List<String> failed = new ArrayList<>();
                Set<String> undonePaths = new HashSet<>();
                for (int i = 0; i < recs.size(); i++) {
                    File rec = recs.get(i);
                    String[] d = Fixer.describe(rec);
                    int n = i;
                    runOnUiThread(() -> go.setText("Undoing " + (n + 1) + " of " + recs.size() + "…"));
                    try {
                        Fixer.undo(rec);
                        done++;
                        if (d != null) undonePaths.add(d[0]);
                    } catch (Exception e) {
                        failed.add((d != null ? new File(d[0]).getName() : rec.getName()) + ": " + e.getMessage());
                    }
                }
                int ok = done;
                runOnUiThread(() -> {
                    for (Row r : rows) if (undonePaths.contains(r.album.dir.getPath())) r.plan = r.replan();
                    showUndoneAll(ok, failed);
                });
            }, "undo-all").start();
        });
        frame(Screen.CONFIRM, "Undo all", body, Ui.button(this, "Cancel", v -> showUndo()), go);
    }

    private void showUndoneAll(int done, List<String> failed) {
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        body.addView(Ui.text(this, "Undone: " + done + (done == 1 ? " album" : " albums"), 20, failed.isEmpty() ? Ui.GOOD : Ui.TEXT, true));
        StringBuilder b = new StringBuilder("Every undone file has exactly the tags it had before the fix, and the music was checked unchanged.");
        if (!failed.isEmpty()) {
            b.append("\n\nNot undone (their undo records are kept, so you can try again from Undo history):");
            for (String f : failed) b.append("\n• ").append(f);
        }
        b.append("\n\nNow update your library on the Eversolo so it shows the old tags again (it may start on its own).");
        TextView t = Ui.text(this, b.toString(), 15, Ui.TEXT, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(t);
        body.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        List<View> buttons = new ArrayList<>();
        if (scanRoot != null && !rows.isEmpty()) buttons.add(Ui.button(this, "Back to results", true, v -> showResults()));
        frameWithLeft(Screen.REPORT, "Undo", body, Ui.button(this, "Undo history", v -> showUndo()), buttons.toArray(new View[0]));
    }

    /** After a successful undo: say plainly what happened, rather than dropping back to an empty list. */
    private void showUndone(String album, String changes) {
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        body.addView(Ui.text(this, "Undone: " + album, 20, Ui.GOOD, true));
        TextView t = Ui.text(this, "All " + (changes != null ? changes + " " : "") + "tag changes were reversed. "
                + "Every file has exactly the tags it had before the fix, and the music was checked unchanged.\n\n"
                + "Now update your library on the Eversolo so it shows the old tags again (it may start on its own).", 15, Ui.TEXT, false);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        body.addView(t);
        List<View> buttons = new ArrayList<>();
        if (scanRoot != null && !rows.isEmpty()) buttons.add(Ui.button(this, "Back to results", true, v -> showResults()));
        frameWithLeft(Screen.REPORT, "Undo", body, Ui.button(this, "Undo history", v -> showUndo()), buttons.toArray(new View[0]));
    }

    /**
     * Undo records live in the shared Download folder, not app storage: an uninstall or a clean reinstall
     * wipes app storage, and with it the only way back (lost that way on the 2026-10-30 device test).
     */
    private static File undoDir() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FixMyRips/undo");
    }

    /** "Commodores · Anthology- The Best of the Commodores": artist (tags, else parent folder) and album folder. */
    private static String label(Row r) {
        String artist = r.artist();
        return (artist != null ? artist + " · " : "") + r.album.dir.getName();
    }

    /** One album per line, at most eight, then "and N more". */
    private static String names(List<Row> rows) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(8, rows.size()); i++) b.append(i > 0 ? "\n" : "").append("• ").append(label(rows.get(i)));
        if (rows.size() > 8) b.append("\n…and ").append(rows.size() - 8).append(" more");
        return b.toString();
    }

    private static String parentName(Album a) {
        File p = a.dir.getParentFile();
        return p == null ? null : p.getName();
    }

    // ---------- report ----------

    /** Plain-text report to the shared Download folder (never into the music folders). Null when it can't be written. */
    private File saveReport() {
        StringBuilder b = new StringBuilder();
        String now = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        b.append("FixMyRips report, ").append(BuildConfig.VERSION_NAME).append('\n');
        b.append(now).append(" · ").append(scanRoot.getPath()).append('\n');
        if (cancelled) b.append("Stopped after ").append(rows.size()).append(" of ").append(planned).append(" albums.\n");
        b.append('\n');
        b.append("RE-RIP (only a new rip fixes these)\n");
        boolean any = false;
        for (Row r : rows) {
            if (r.plan.reRip.isEmpty()) continue;
            any = true;
            b.append("\n").append(r.artist() != null ? r.artist() + " / " : "").append(r.album.dir.getName()).append('\n');
            b.append("  ").append(r.album.dir.getPath()).append('\n');
            for (String p : r.plan.reRip) b.append("  - ").append(p).append('\n');
        }
        if (!any) b.append("  none\n");
        b.append("\nTAG FIXES NOT YET APPLIED\n");
        any = false;
        for (Row r : rows) {
            if (!r.plan.fixable()) continue;
            any = true;
            b.append("\n").append(r.artist() != null ? r.artist() + " / " : "").append(r.album.dir.getName()).append('\n');
            for (FixPlanner.Change c : r.plan.changes) b.append("  - ").append(c).append('\n');
            for (FixPlanner.Rename n : r.plan.renames) b.append("  - (optional) ").append(n).append('\n');
        }
        if (!any) b.append("  none\n");
        b.append("\nLEFT ALONE\n");
        any = false;
        for (Row r : rows) {
            for (String note : r.plan.notes) {
                any = true;
                b.append("  ").append(r.album.dir.getName()).append(": ").append(note).append('\n');
            }
        }
        if (!any) b.append("  none\n");
        b.append("\nNOT CHECKED (nothing reliable to compare with)\n");
        any = false;
        for (Row r : rows) {
            if (r.check == null || r.check.skipped == null) continue;
            any = true;
            b.append("  ").append(r.artist() != null ? r.artist() + " / " : "").append(r.album.dir.getName())
                    .append(": ").append(r.check.skipped).append('\n');
        }
        if (!any) b.append("  none\n");
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File f = new File(dir, "FixMyRips-report-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date()) + ".txt");
        try {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
            try (java.io.Writer w = new java.io.OutputStreamWriter(new java.io.FileOutputStream(f), java.nio.charset.StandardCharsets.UTF_8)) {
                w.write(b.toString());
            }
            return f;
        } catch (java.io.IOException e) {
            return null;
        }
    }

    // ---------- back ----------

    @Override
    public void onBackPressed() {
        switch (screen) {
            case BROWSE:
                if (browseDir != null) { goUp(); return; }
                break;
            case RESULTS:
            case UNDO:
                showBrowse(scanRoot != null ? scanRoot : browseDir);
                return;
            case ALBUM:
            case CONFIRM:
            case REPORT:
                showResults();
                return;
            case INVENTORY:
                leaveInventory();
                return;
            case CHECKING:
            case FIXING:
                return; // Stop is explicit; back must not abandon a run half-way.
            default:
                break;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        stopServer();
        super.onDestroy();
    }

    // ---------- Rip Inventory: serves the phone page while this screen is open ----------

    private InventoryServer server;
    private Runnable inventoryReturn;

    private static File indexFile() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "FixMyRips/library.json");
    }

    private void showInventory(Runnable back) {
        inventoryReturn = back;
        stopServer();
        LibraryIndex lib = LibraryIndex.load(indexFile());
        server = new InventoryServer(new UrlHttp(BuildConfig.USER_AGENT), () -> LibraryIndex.load(indexFile()), this::asset);
        LinearLayout body = card();
        int p = Ui.dp(this, 18);
        body.setPadding(p, p, p, p);
        String ip = lanAddress();
        int port;
        try {
            port = server.start(8765);
        } catch (IOException e) {
            server = null;
            body.addView(Ui.text(this, "Couldn't start Rip Inventory: " + e.getMessage(), 17, Ui.BAD, true));
            frame(Screen.INVENTORY, "Rip Inventory", body, Ui.button(this, "Back", true, v -> leaveInventory()));
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        body.addView(Ui.text(this, "On your phone, open the browser (Safari or Chrome) and go to:", 16, Ui.SUB, false));
        TextView url = Ui.text(this, ip == null ? "(no network found)" : "http://" + ip + ":" + port, 30, Ui.ACCENT, true);
        url.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        body.addView(url);
        String libLine = lib.entries.isEmpty()
                ? "No library list yet. Go Back, open your music folder (for example EverSoloMusic) and tap Scan this folder; the list is saved when the scan finishes."
                : "Library list: " + lib.entries.size() + " albums, from " + new SimpleDateFormat("MMM d, HH:mm", Locale.US).format(new Date(lib.updated))
                    + ". Rescan a folder to bring it up to date.";
        TextView t = Ui.text(this, "Snap a CD's barcode or type a name. It answers: Ripped; Ripped, but needs a re-rip; "
                + "Ripped, but a different edition; or Not ripped yet.\n\n" + libLine + "\n\n"
                + "Keep this screen open while you scan. It only answers on your home network, and only reads.", 15, Ui.TEXT, false);
        body.addView(t);
        frame(Screen.INVENTORY, "Rip Inventory · keep this screen open", body, Ui.button(this, "Stop", true, v -> leaveInventory()));
    }

    private void leaveInventory() {
        stopServer();
        Runnable back = inventoryReturn;
        inventoryReturn = null;
        if (back != null) back.run();
        else showBrowse(browseDir);
    }

    private void stopServer() {
        if (server != null) {
            server.stop();
            server = null;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private byte[] asset(String name) throws IOException {
        try (java.io.InputStream in = getAssets().open(name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    /** The unit's IPv4 address on the home network (Ethernet or Wi-Fi), or null. */
    private static String lanAddress() {
        try {
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (java.net.InetAddress a : java.util.Collections.list(ni.getInetAddresses())) {
                    if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
            // fall through
        }
        return null;
    }
}
