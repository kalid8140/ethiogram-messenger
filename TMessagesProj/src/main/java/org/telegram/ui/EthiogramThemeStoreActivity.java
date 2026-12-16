package org.telegram.ui;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Base64;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Set;
import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public final class EthiogramThemeStoreActivity extends BaseFragment {
    private static final String BASE = "https://ethiogram-admin-dashboard.onrender.com/api/v1/themes";
    private static final int MAX_FILE = 65536, MAX_CATALOG = 512 * 1024;
    private static final String[] CATEGORIES = {"All", "Featured", "Light", "Dark", "Colorful", "Ethiopian"};
    private static final Pattern COLOR_LINE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,127}=-?[0-9]{1,10}");
    private static final int MAX_SAVED = 100, MAX_RECORD = 128 * 1024;
    private final boolean offline;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayList<Entry> catalog = new ArrayList<>();
    private final ArrayList<Entry> visible = new ArrayList<>();
    private UniversalRecyclerView list;
    private boolean busy, destroyed, active;
    private boolean refreshingCatalog, catalogStale;
    private static volatile Set<String> cachedColorKeys;
    private String status = "Loading themes…", query = "";
    private int category;
    private int sortMode;
    private static final String[] SORT_MODES = {"Default", "Most Popular", "Trending (7 days)", "Newest Added", "Featured First"};

    private static long createdTime(JSONObject row) {
        try { return OffsetDateTime.parse(row.optString("created_at", "")).toInstant().toEpochMilli(); }
        catch (RuntimeException ignored) { return -1L; }
    }

    private int compareOnline(Entry a, Entry b) {
        int result = 0;
        switch (sortMode) {
            case 1: result = Long.compare(b.downloadCount, a.downloadCount); break;
            case 2: result = Long.compare(b.trendingCount, a.trendingCount); break;
            case 3: result = Long.compare(b.createdAt, a.createdAt); break;
            case 4: result = Boolean.compare(b.featured, a.featured); break;
            default: return 0;
        }
        if (result == 0 && sortMode == 2) result = Long.compare(b.downloadCount, a.downloadCount);
        if (result == 0) result = a.name.compareToIgnoreCase(b.name);
        return result == 0 ? a.id.compareTo(b.id) : result;
    }
    private static final class Entry {
        final String id, name, description, category, searchText;
        final boolean featured;
        long downloadCount;
        final long trendingCount, createdAt;
        Entry(JSONObject row) throws Exception {
            id = UUID.fromString(row.getString("id")).toString();
            name = row.getString("name");
            description = row.optString("description", "");
            category = row.getString("category");
            searchText = (name + " " + description).toLowerCase(Locale.ROOT);
            featured = row.optBoolean("featured", false);
            downloadCount = Math.max(-1L, row.optLong("download_count", -1L));
            trendingCount = Math.max(-1L, row.optLong("trending_count", -1L));
            createdAt = createdTime(row);
            if (name.trim().isEmpty() || name.length() > 160 || description.length() > 1000 ||
                    !category.matches("light|dark|colorful|ethiopian")) throw new IllegalArgumentException("Invalid metadata");
        }
    }
    public EthiogramThemeStoreActivity(int account) { this(account, false); }
    public EthiogramThemeStoreActivity(int account, boolean offline) {
        super(); setCurrentAccount(account); this.offline = offline;
    }
    @Override protected boolean useSimpleActionBar() { return true; }
    @Override public boolean isSupportEdgeToEdge() { return true; }
    @Override protected RecyclerListView getListViewForSimpleGlass() { return list; }
    @Override public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle(offline ? "My Downloaded Themes" : "Ethiogram Theme Store");
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        FrameLayout root = new FrameLayout(context);
        list = new UniversalRecyclerView(this, this::fillItems, this::onClick,
                (item, view, position, x, y) -> false);
        list.adapter.setApplyBackground(false);
        list.setSections();
        list.setSectionsDrawBackground(true);
        list.setClipToPadding(false);
        root.addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        fragmentView = root;
        refresh();
        return root;
    }
    @Override public void onResume() { super.onResume(); active = true; }
    @Override public void onPause() { active = false; super.onPause(); }
    @Override public void onFragmentDestroy() {
        destroyed = true;
        active = false;
        worker.shutdownNow();
        super.onFragmentDestroy();
    }
    private void row(ArrayList<UItem> items, int id, String title, String subtitle) {
        items.add(SettingsActivity.SettingCell.Factory.of(id, 0xFF7C3AED, 0xFF2563EB,
                R.drawable.settings_chat, title, subtitle));
    }
    private static String downloadLabel(long count) {
        return count < 0 ? "Downloads unavailable" : String.format(Locale.getDefault(), "%,d downloads", count);
    }
    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader(offline ? "Saved on this device" : "Free online themes"));
        if (!offline) row(items, 4, "My Downloaded Themes", "Use saved themes without internet");
        row(items, 1, offline ? "Refresh Library" : "Refresh Themes", status);
        row(items, 2, "Search Themes", query.isEmpty() ? "Search by name or description" : query);
        row(items, 3, "Category", CATEGORIES[category]);
        if (!offline) row(items, 5, "Sort Themes", SORT_MODES[sortMode]);
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader("Themes"));
        visible.clear();
        String search = query.toLowerCase(Locale.ROOT);
        String selectedCategory = category >= 2 ? CATEGORIES[category].toLowerCase(Locale.ROOT) : null;
        for (Entry e : catalog) {
            if (category == 1 && !e.featured) continue;
            if (selectedCategory != null && !e.category.equals(selectedCategory)) continue;
            if (!e.searchText.contains(search)) continue;
            visible.add(e);
        }
        if (!offline && sortMode != 0) visible.sort(this::compareOnline);
        for (int i = 0; i < visible.size(); i++) {
            Entry e = visible.get(i);
            row(items, 100 + i, e.name,
                    (e.featured ? "Featured · " : "") + e.category + (offline ? " · Saved · Tap to preview or delete" : " · " + downloadLabel(e.downloadCount) + (sortMode == 2 ? (e.trendingCount < 0 ? " · 7-day count unavailable" : String.format(Locale.getDefault(), " · %,d in 7 days", e.trendingCount)) : "") + " · Free"));
        }
        if (visible.isEmpty()) items.add(UItem.asHeader(busy ? "Loading…" : "No matching themes"));
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader("DEVELOPED BY KALID MEDIA"));
    }
    private void update() { if (!destroyed && list != null) list.adapter.update(false); }
    private void onClick(UItem item, View view, int position, float x, float y) {
        if (destroyed || getParentActivity() == null) return;
        // The local library need not wait for a slow public catalog request.
        if (item.id == 4 && !offline && (!busy || refreshingCatalog)) {
            presentFragment(new EthiogramThemeStoreActivity(currentAccount, true));
            return;
        }
        if (busy) return;
        if (item.id == 1) refresh();
        else if (item.id == 5 && !offline) {
            new android.app.AlertDialog.Builder(getParentActivity())
                    .setTitle("Sort Themes").setSingleChoiceItems(SORT_MODES, sortMode, (d,w) -> { sortMode = w; d.dismiss(); update(); })
                    .setNegativeButton("Cancel", null).show();
        } else if (item.id == 2) {
            EditText input = new EditText(getParentActivity());
            input.setSingleLine(true);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
            input.setText(query);
            new android.app.AlertDialog.Builder(getParentActivity())
                    .setTitle("Search Themes").setView(input)
                    .setPositiveButton("Search", (d,w) -> { query = input.getText().toString().trim(); update(); })
                    .setNeutralButton("Clear", (d,w) -> { query = ""; update(); })
                    .setNegativeButton("Cancel", null).show();
        } else if (item.id == 3) {
            new android.app.AlertDialog.Builder(getParentActivity())
                    .setTitle("Category").setItems(CATEGORIES, (d,w) -> { category = w; update(); })
                    .setNegativeButton("Cancel", null).show();
        } else if (item.id >= 100 && item.id - 100 < visible.size()) {
            Entry entry = visible.get(item.id - 100);
            if (offline) {
                new android.app.AlertDialog.Builder(getParentActivity())
                    .setTitle(entry.name)
                    .setMessage("Preview this saved theme without internet, or remove its library copy.")
                    .setPositiveButton("Preview", (d,w) -> openSaved(entry))
                    .setNegativeButton("Cancel", null)
                    .setNeutralButton("Delete", (d,w) -> confirmDelete(entry)).show();
                return;
            }
            AlertDialog.Builder dialog = new AlertDialog.Builder(getParentActivity());
            dialog.setTitle(entry.name);
            dialog.setMessage(entry.description.isEmpty() ? "Download and save this free color theme on this device, then open native preview?" : entry.description + "\n\nDownload and save this free theme on this device, then preview?");
            dialog.setNegativeButton("Cancel", null);
            dialog.setPositiveButton("Save & Preview", (d,w) -> download(entry));
            showDialog(dialog.create());
        }
    }
    private static byte[] bounded(InputStream in, int max) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted() || n > max - out.size()) throw new IllegalArgumentException("Response too large or interrupted");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
    private static HttpURLConnection connect(String suffix) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(BASE + suffix).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(25000);
        connection.setUseCaches(false);
        connection.setRequestProperty("Accept-Encoding", "identity");
        return connection;
    }
    private static String sha256(byte[] data) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);
        final String hex = "0123456789abcdef";
        char[] result = new char[hash.length * 2];
        for (int i = 0; i < hash.length; i++) {
            int value = hash[i] & 255;
            result[i * 2] = hex.charAt(value >>> 4);
            result[i * 2 + 1] = hex.charAt(value & 15);
        }
        return new String(result);
    }
    private void refresh() {
        if (busy || destroyed) return;
        if (offline) { refreshSaved(); return; }
        busy = true; refreshingCatalog = true; status = "Loading themes…"; update();
        worker.execute(() -> {
            ArrayList<Entry> entries = new ArrayList<>();
            boolean success = false;
            HttpURLConnection connection = null;
            try {
                connection = connect("");
                if (connection.getResponseCode() != 200) throw new IllegalStateException("Catalog unavailable");
                byte[] raw;
                try (InputStream in = connection.getInputStream()) { raw = bounded(in, MAX_CATALOG); }
                JSONArray rows = new JSONObject(new String(raw, StandardCharsets.UTF_8)).getJSONArray("themes");
                if (rows.length() > 100) throw new IllegalArgumentException("Too many themes");
                HashSet<String> seen = new HashSet<>();
                for (int i = 0; i < rows.length(); i++) {
                    Entry entry = new Entry(rows.getJSONObject(i));
                    if (!seen.add(entry.id)) throw new IllegalArgumentException("Duplicate theme");
                    entries.add(entry);
                }
                success = true;
            } catch (Exception e) { FileLog.e(e); }
            finally { if (connection != null) connection.disconnect(); }
            final boolean ok = success;
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed) return;
                busy = false;
                refreshingCatalog = false;
                if (ok) {
                    catalog.clear();
                    catalog.addAll(entries);
                    catalogStale = false;
                } else {
                    catalogStale = true;
                }
                status = catalogStatus();
                update();
            });
        });
    }
    private String catalogStatus() {
        if (!catalogStale) return catalog.size() + " published themes";
        return catalog.isEmpty() ? "Could not load themes. Tap to retry." :
                "Last loaded list (refresh failed). Tap to retry.";
    }
    private static Set<String> colorKeys(Context context) throws Exception {
        Set<String> keys = cachedColorKeys;
        if (keys != null) return keys;
        synchronized (EthiogramThemeStoreActivity.class) {
            if (cachedColorKeys == null) {
                HashSet<String> loaded = new HashSet<>();
                try (InputStream in = context.getAssets().open("ethiogram_online_color_keys.txt")) {
                    for (String key : new String(bounded(in, MAX_FILE), StandardCharsets.UTF_8).split("\n")) loaded.add(key);
                }
                if (loaded.isEmpty()) throw new IllegalStateException("Missing color keys");
                cachedColorKeys = Collections.unmodifiableSet(loaded);
            }
            return cachedColorKeys;
        }
    }
    private static void validate(Context context, byte[] raw) throws Exception {
        if (raw.length == 0 || raw.length > MAX_FILE) throw new IllegalArgumentException("Invalid theme size");
        Set<String> keys = colorKeys(context);
        HashSet<String> seen = new HashSet<>();
        for (byte b : raw) if ((b & 255) > 127) throw new IllegalArgumentException("Non-ASCII theme");
        for (String line : new String(raw, StandardCharsets.US_ASCII).split("\n")) {
            if (!COLOR_LINE.matcher(line).matches()) throw new IllegalArgumentException("Invalid color line");
            int separator = line.indexOf('=');
            String key = line.substring(0, separator);
            if (!keys.contains(key) || !seen.add(key)) throw new IllegalArgumentException("Invalid color key");
            Integer.parseInt(line.substring(separator + 1));
        }
        if (seen.isEmpty() || seen.size() > 2000) throw new IllegalArgumentException("Invalid color count");
    }
    private void download(Entry entry) {
        if (destroyed || busy || getParentActivity() == null) return;
        Context context = getParentActivity().getApplicationContext();
        busy = true; status = "Downloading theme…"; update();
        worker.execute(() -> {
            byte[] data = null;
            HttpURLConnection connection = null;
            try {
                connection = connect("/" + entry.id + "/download");
                if (connection.getResponseCode() != 200) throw new IllegalStateException("Theme unavailable");
                byte[] raw;
                try (InputStream in = connection.getInputStream()) { raw = bounded(in, MAX_FILE); }
                String expected = connection.getHeaderField("X-Theme-SHA256");
                if (expected == null || !sha256(raw).equalsIgnoreCase(expected)) throw new IllegalArgumentException("Theme checksum mismatch");
                saveRecord(context, entry, raw); // validates before persistence
                data = raw;
                long reported = -1;
                try {
                    String header = connection.getHeaderField("X-Theme-Download-Count");
                    if (header != null) reported = Long.parseLong(header);
                } catch (NumberFormatException ignored) { }
                final long serverCount = reported;
                if (serverCount >= 0) AndroidUtilities.runOnUIThread(() -> {
                    if (!destroyed) entry.downloadCount = Math.max(entry.downloadCount, serverCount);
                });
            } catch (Exception e) { FileLog.e(e); }
            finally { if (connection != null) connection.disconnect(); }
            final byte[] verified = data;
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed) return;
                busy = false;
                status = catalogStatus();
                update();
                if (!active || getParentActivity() == null) return;
                if (verified == null) { showError("Could not download, validate or save this theme. Check storage or remove an old saved theme and retry."); return; }
                preview(context, entry, verified);
            });
        });
    }
    // App-private, device-local library. Only validated color data is persisted.
    private static File library(Context context) throws Exception {
        File dir = new File(context.getNoBackupFilesDir(), "ethiogram_saved_themes");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Library unavailable");
        return dir;
    }
    private static File recordFile(Context context, String id) throws Exception {
        return new File(library(context), UUID.fromString(id).toString() + ".json");
    }
    private static File[] records(Context context) throws Exception {
        File[] files = library(context).listFiles((dir, name) -> name.matches("[0-9a-f-]{36}\\.json"));
        if (files == null || files.length > MAX_SAVED) throw new IllegalStateException("Invalid library size");
        return files;
    }
    private static synchronized void saveRecord(Context context, Entry entry, byte[] raw) throws Exception {
        validate(context, raw);
        File file = recordFile(context, entry.id);
        if (!file.exists() && records(context).length >= MAX_SAVED) throw new IllegalStateException("Library full");
        JSONObject row = new JSONObject();
        row.put("id", entry.id); row.put("name", entry.name);
        row.put("description", entry.description); row.put("category", entry.category);
        row.put("featured", entry.featured); row.put("sha256", sha256(raw));
        row.put("colors", Base64.encodeToString(raw, Base64.NO_WRAP));
        byte[] bytes = row.toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_RECORD) throw new IllegalArgumentException("Record too large");
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream out = atomic.startWrite();
        try { out.write(bytes); atomic.finishWrite(out); }
        catch (Exception e) { atomic.failWrite(out); throw e; }
    }
    private static final class Saved {
        final Entry entry; final byte[] colors;
        Saved(Entry entry, byte[] colors) { this.entry = entry; this.colors = colors; }
    }
    private static synchronized Saved readRecord(Context context, File file) throws Exception {
        byte[] bytes;
        try (InputStream in = new AtomicFile(file).openRead()) { bytes = bounded(in, MAX_RECORD); }
        JSONObject row = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        Entry entry = new Entry(row);
        if (!file.getName().equals(entry.id + ".json")) throw new IllegalArgumentException("Record ID mismatch");
        byte[] colors = Base64.decode(row.getString("colors"), Base64.NO_WRAP);
        if (!sha256(colors).equalsIgnoreCase(row.getString("sha256"))) throw new IllegalArgumentException("Saved checksum mismatch");
        validate(context, colors);
        return new Saved(entry, colors);
    }
    private void refreshSaved() {
        if (getParentActivity() == null) return;
        Context context = getParentActivity().getApplicationContext();
        busy = true; status = "Loading saved themes…"; update();
        worker.execute(() -> {
            ArrayList<Entry> entries = new ArrayList<>();
            int invalid = 0; boolean ok = true;
            try {
                for (File file : records(context)) {
                    try { entries.add(readRecord(context, file).entry); }
                    catch (Exception e) { invalid++; FileLog.e(e); }
                }
                entries.sort((a,b) -> a.name.compareToIgnoreCase(b.name));
            } catch (Exception e) { ok = false; FileLog.e(e); }
            final String result = ok ? entries.size() + " saved themes" + (invalid > 0 ? " · Invalid records skipped: " + invalid : "") : "Could not read library";
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed) return;
                busy = false; catalog.clear(); catalog.addAll(entries); status = result; update();
            });
        });
    }
    private void openSaved(Entry entry) {
        if (busy || destroyed || getParentActivity() == null) return;
        Context context = getParentActivity().getApplicationContext();
        busy = true; update();
        worker.execute(() -> {
            Saved saved = null;
            try { saved = readRecord(context, recordFile(context, entry.id)); }
            catch (Exception e) { FileLog.e(e); }
            final Saved result = saved;
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed) return;
                busy = false; update();
                if (!active || getParentActivity() == null) return;
                if (result == null) showError("Saved theme is missing or invalid.");
                else preview(context, result.entry, result.colors);
            });
        });
    }
    private void confirmDelete(Entry entry) {
        if (busy || destroyed || getParentActivity() == null) return;
        AlertDialog.Builder dialog = new AlertDialog.Builder(getParentActivity());
        dialog.setTitle("Delete saved theme?");
        dialog.setMessage("Remove the library copy of " + entry.name + "? This does not reset your current theme.");
        dialog.setNegativeButton("Cancel", null);
        dialog.setPositiveButton("Delete", (d,w) -> deleteSaved(entry));
        showDialog(dialog.create());
    }
    private void deleteSaved(Entry entry) {
        if (busy || destroyed || getParentActivity() == null) return;
        Context context = getParentActivity().getApplicationContext();
        busy = true; update();
        worker.execute(() -> {
            boolean ok = false;
            try {
                synchronized (EthiogramThemeStoreActivity.class) {
                    File file = recordFile(context, entry.id);
                    new AtomicFile(file).delete();
                    ok = !file.exists();
                }
            } catch (Exception e) { FileLog.e(e); }
            final boolean deleted = ok;
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed) return;
                busy = false;
                if (!deleted) showError("Could not delete saved theme.");
                refresh();
            });
        });
    }
    private void preview(Context context, Entry entry, byte[] verified) {
        boolean temporaryApplied = false;
        try {
            // One bounded private preview file, never a server-provided path.
            File file = new File(context.getCacheDir(), "ethiogram_online_preview.attheme");
            try (FileOutputStream output = new FileOutputStream(file)) { output.write(verified); }
            String safeName = entry.name.replaceAll("[^A-Za-z0-9 _-]", "_").trim();
            if (safeName.length() > 40) safeName = safeName.substring(0, 40);
            if (safeName.isEmpty()) safeName = "Theme";
            temporaryApplied = true;
            Theme.ThemeInfo info = Theme.applyThemeFile(file, "Ethiogram Online " + safeName + " " + entry.id + ".attheme", null, true);
            if (info == null) throw new IllegalStateException("Preview failed");
            ThemePreviewActivity page = new ThemePreviewActivity(info);
            page.setCurrentAccount(currentAccount);
            if (!presentFragment(page)) throw new IllegalStateException("Navigation failed");
            temporaryApplied = false;
        } catch (Exception e) {
            if (temporaryApplied) Theme.applyPreviousTheme();
            FileLog.e(e);
            showError("Could not preview this theme. Your previous theme has been restored if it was changed.");
        }
    }
    private void showError(String text) {
        if (!destroyed && active && getParentActivity() != null) {
            AlertDialog.Builder dialog = new AlertDialog.Builder(getParentActivity());
            dialog.setTitle("Ethiogram Theme Store");
            dialog.setMessage(text);
            dialog.setPositiveButton("OK", null);
            showDialog(dialog.create());
        }
    }
}
