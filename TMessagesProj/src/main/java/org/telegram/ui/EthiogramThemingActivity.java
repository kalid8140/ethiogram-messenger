package org.telegram.ui;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;

public final class EthiogramThemingActivity extends BaseFragment {
    private UniversalRecyclerView list;
    private boolean openingPreview;
    private static final String[] NAMES = {
        "Classic Blue", "Premium Purple", "Midnight Black", "Emerald Green",
        "Pure White", "Sunset Orange", "Ethiopian Theme"
    };
    private static final String[] ASSETS = {
        "blue", "purple", "black", "green", "white", "orange", "ethiopia"
    };
    private static final int[] TOP = {
        0xFF2563EB, 0xFF7C3AED, 0xFF34366B, 0xFF047857,
        0xFFE2E8F0, 0xFFC2410C, 0xFF078930
    };
    private static final int[] BOTTOM = {
        0xFF1E40AF, 0xFF5B21B6, 0xFF09090B, 0xFF065F46,
        0xFF64748B, 0xFF9A3412, 0xFFB91C1C
    };
    private static final String[] SUBTITLES = {
        "Blue accent and clean light background", "Purple accent and soft lavender",
        "Dark surfaces and violet accents", "Green accent and mint background",
        "White surfaces and blue accents", "Warm orange and cream",
        "Green, gold and red accents"
    };

    public EthiogramThemingActivity(int account) {
        super();
        setCurrentAccount(account);
    }

    @Override protected boolean useSimpleActionBar() { return true; }
    @Override public boolean isSupportEdgeToEdge() { return true; }
    @Override protected RecyclerListView getListViewForSimpleGlass() { return list; }

    @Override public View createView(Context context) {
        setHasOwnBackground(true);
        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        simpleActionBar.setTitle("Ethiogram Theming");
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
        return fragmentView = root;
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asHeader("Choose your favorite theme"));
        for (int i = 0; i < NAMES.length; i++) {
            items.add(SettingsActivity.SettingCell.Factory.of(100+i, TOP[i], BOTTOM[i],
                R.drawable.settings_chat, NAMES[i], SUBTITLES[i]));
        }
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader("Online Theme Store"));
        items.add(SettingsActivity.SettingCell.Factory.of(203, 0xFF7C3AED, 0xFF2563EB,
            R.drawable.settings_features, "Download Themes", "Browse free online themes"));
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader("Offline Theme Library"));
        items.add(SettingsActivity.SettingCell.Factory.of(204, 0xFF7C3AED, 0xFF2563EB,
            R.drawable.settings_chat, "My Downloaded Themes", "Preview saved themes without internet"));
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader("Customize"));
        items.add(SettingsActivity.SettingCell.Factory.of(200, 0xFF7C3AED, 0xFF2563EB,
            R.drawable.settings_chat, "Create Custom Theme", "Open the native theme editor"));
        items.add(SettingsActivity.SettingCell.Factory.of(201, 0xFF7C3AED, 0xFF2563EB,
            R.drawable.settings_features, "Restore Default Theme", "Switch to the original Blue theme"));
        items.add(SettingsActivity.SettingCell.Factory.of(202, 0xFF7C3AED, 0xFF2563EB,
            R.drawable.settings_chat, "Appearance Settings", "Auto-night mode and more"));
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader("DEVELOPED BY KALID MEDIA"));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (getParentActivity() == null || openingPreview) return;
        if (item.id >= 100 && item.id < 100 + NAMES.length) {
            preview(item.id - 100);
        } else if (item.id == 200) {
            AlertsCreator.createThemeCreateDialog(this, 0, null, null);
        } else if (item.id == 201) {
            AlertDialog.Builder dialog = new AlertDialog.Builder(getParentActivity());
            dialog.setTitle("Restore Default Theme");
            dialog.setMessage("Switch to the original Blue theme? This also turns off automatic night mode. Your saved custom themes will not be deleted.");
            dialog.setNegativeButton("Cancel", null);
            dialog.setPositiveButton("Restore", (d, which) -> {
                Theme.ThemeInfo original = Theme.getTheme("Blue");
                if (original == null) {
                    openAppearance();
                    return;
                }
                Theme.turnOffAutoNight(this);
                Theme.switchThemeWithReveal(original, false, Theme.DEFALT_THEME_ACCENT_ID, null);
            });
            showDialog(dialog.create());
        } else if (item.id == 203) {
            presentFragment(new EthiogramThemeStoreActivity(currentAccount));
        } else if (item.id == 204) {
            presentFragment(new EthiogramThemeStoreActivity(currentAccount, true));
        } else if (item.id == 202) {
            openAppearance();
        }
    }

    private void openAppearance() {
        ThemeActivity page = new ThemeActivity(ThemeActivity.THEME_TYPE_BASIC);
        page.setCurrentAccount(currentAccount);
        presentFragment(page);
    }

    private void preview(int index) {
        openingPreview = true;
        boolean temporaryApplied = false;
        try {
            Context context = getParentActivity();
            if (context == null) return;
            String filename = "ethiogram_" + ASSETS[index] + ".attheme";
            // Seven bounded private cache files; packaged assets only, never remote URLs.
            File file = new File(context.getCacheDir(), filename);
            try (InputStream input = context.getAssets().open(filename);
                 FileOutputStream output = new FileOutputStream(file)) {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
            }
            temporaryApplied = true;
            Theme.ThemeInfo info = Theme.applyThemeFile(file, "Ethiogram " + NAMES[index] + ".attheme", null, true);
            if (info == null) throw new IllegalStateException("Theme preview failed");
            ThemePreviewActivity page = new ThemePreviewActivity(info);
            page.setCurrentAccount(currentAccount);
            if (!presentFragment(page)) throw new IllegalStateException("Theme navigation failed");
            temporaryApplied = false; // Native preview owns Apply / Cancel from here.
        } catch (Exception error) {
            if (temporaryApplied) Theme.applyPreviousTheme();
            FileLog.e(error);
            if (getParentActivity() != null) {
                AlertDialog.Builder dialog = new AlertDialog.Builder(getParentActivity());
                dialog.setTitle("Ethiogram Theming");
                dialog.setMessage("The theme could not be previewed. Your previous theme has been restored if it was changed.");
                dialog.setPositiveButton("OK", null);
                showDialog(dialog.create());
            }
        } finally {
            openingPreview = false;
        }
    }
}
