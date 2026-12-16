package org.telegram.ui;

import android.content.Context;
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
import java.util.ArrayList;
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
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayList<Entry> catalog = new ArrayList<>();
    private final ArrayList<Entry> visible = new ArrayList<>();
    private UniversalRecyclerView list;
    private boolean busy, destroyed, active;
    private String status = "Loading themes…", query = "";
    private int category;
    private static final class Entry {
        final String id, name, description, category;
        final boolean featured;
        Entry(JSONObject row) throws Exception {
            id = UUID.fromString(row.getString("id")).toString();
            name = row.getString("name");
            description = row.optString("description", "");
            category = row.getString("category");
            featured = row.optBoolean("featured", false);
            if (name.trim().isEmpty() || name.length() > 160 || description.length() > 1000 ||
                    !category.matches("light|dark|colorful|ethiopian")) throw new IllegalArgumentException("Invalid metadata");
        }
    }
    public EthiogramThemeStoreActivity(int account) { super(); setCurrentAccount(account); }
    @Override protected boolean useSimpleActionBar() { return true; }
    @Override public boolean isSupportEdgeToEdge() { return true; }
    @Override protected RecyclerListView getListViewForSimpleGlass() { return list; }
    @Override public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle("Ethiogram Theme Store");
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
    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader("Free online themes"));
        row(items, 1, "Refresh Themes", status);
        row(items, 2, "Search Themes", query.isEmpty() ? "Search by name or description" : query);
        row(items, 3, "Category", CATEGORIES[category]);
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader("Themes"));
        visible.clear();
        for (Entry e : catalog) {
            if (category == 1 && !e.featured) continue;
            if (category >= 2 && !e.category.equals(CATEGORIES[category].toLowerCase(Locale.ROOT))) continue;
            if (!(e.name + " " + e.description).toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT))) continue;
            visible.add(e);
            row(items, 100 + visible.size() - 1, e.name,
                    (e.featured ? "Featured · " : "") + e.category + " · Free · Tap to preview");
        }
        if (visible.isEmpty()) items.add(UItem.asHeader(busy ? "Loading…" : "No matching themes"));
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader("DEVELOPED BY KALID MEDIA"));
    }
    private void update() { if (!destroyed && list != null) list.adapter.update(false); }
    private void onClick(UItem item, View view, int position, float x, float y) {
        if (destroyed || getParentActivity() == null || busy) return;
        if (item.id == 1) refresh();
        else if (item.id == 2) {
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
            AlertDialog.Builder dialog = new AlertDialog.Builder(getParentActivity());
            dialog.setTitle(entry.name);
            dialog.setMessage(entry.description.isEmpty() ? "Download this free color theme and open native preview?" : entry.description + "\n\nDownload and preview this free theme?");
            dialog.setNegativeButton("Cancel", null);
            dialog.setPositiveButton("Download & Preview", (d,w) -> download(entry));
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
        StringBuilder result = new StringBuilder(64);
        for (byte b : hash) result.append(String.format(Locale.ROOT, "%02x", b & 255));
        return result.toString();
    }
    private void refresh() {
        if (busy || destroyed) return;
        busy = true; status = "Loading themes…"; update();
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
                catalog.clear();
                if (ok) catalog.addAll(entries);
                status = ok ? catalog.size() + " published themes" : "Could not load themes. Tap to retry.";
                update();
            });
        });
    }
    private static void validate(Context context, byte[] raw) throws Exception {
        if (raw.length == 0 || raw.length > MAX_FILE) throw new IllegalArgumentException("Invalid theme size");
        HashSet<String> keys = new HashSet<>(), seen = new HashSet<>();
        try (InputStream in = context.getAssets().open("ethiogram_online_color_keys.txt")) {
            for (String key : new String(bounded(in, MAX_FILE), StandardCharsets.UTF_8).split("\n")) keys.add(key);
        }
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
                validate(context, raw);
                data = raw;
            } catch (Exception e) { FileLog.e(e); }
            finally { if (connection != null) connection.disconnect(); }
            final byte[] verified = data;
            AndroidUtilities.runOnUIThread(() -> {
                if (destroyed) return;
                busy = false;
                status = catalog.size() + " published themes";
                update();
                if (!active || getParentActivity() == null) return;
                if (verified == null) { showError("Could not download or validate this theme. Refresh the catalog and try again."); return; }
                preview(context, entry, verified);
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
