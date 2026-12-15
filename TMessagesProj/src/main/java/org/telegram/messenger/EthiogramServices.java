package org.telegram.messenger;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.PackageInfo;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

public final class EthiogramServices {

    private EthiogramServices() {
    }

    public static void show(Activity activity) {

        if (activity == null
                || activity.isFinishing()
                || activity.isDestroyed()) {
            return;
        }

        JSONObject cached =
            EthiogramConfig.getCachedConfig();

        AlertDialog dialog = EthiogramNotifications.themedBuilder(activity)
            .setTitle("Ethiogram Services")
            .setMessage(
                cached == null
                    ? "Connecting to Ethiogram..."
                    : render(activity, cached)
            )
            .setPositiveButton("Close", null)
            .setNeutralButton("Refresh", null)
            .create();

        dialog.show();

        dialog.getButton(
            DialogInterface.BUTTON_NEUTRAL
        ).setOnClickListener(v ->
            refresh(activity, dialog)
        );

        if (cached == null) {
            refresh(activity, dialog);
        }
    }

    private static void refresh(
            Activity activity,
            AlertDialog dialog) {

        dialog.getButton(
            DialogInterface.BUTTON_NEUTRAL
        ).setEnabled(false);

        dialog.setMessage(
            "Connecting to Ethiogram..."
        );

        EthiogramConfig.fetch(
            new EthiogramConfig.Callback() {

                @Override
                public void onSuccess(JSONObject config) {

                    if (!dialog.isShowing()
                            || activity.isDestroyed()
                            || activity.isFinishing()) {
                        return;
                    }

                    dialog.setMessage(
                        render(activity, config)
                    );

                    dialog.getButton(
                        DialogInterface.BUTTON_NEUTRAL
                    ).setEnabled(true);
                }

                @Override
                public void onError() {

                    if (!dialog.isShowing()
                            || activity.isDestroyed()
                            || activity.isFinishing()) {
                        return;
                    }

                    JSONObject cached =
                        EthiogramConfig.getCachedConfig();

                    String message =
                        "Configuration unavailable. "
                        + "Please try Refresh again.";

                    if (cached != null) {

                        message += "\n\n"
                            + render(activity, cached);
                    }

                    dialog.setMessage(message);

                    dialog.getButton(
                        DialogInterface.BUTTON_NEUTRAL
                    ).setEnabled(true);
                }
            }
        );
    }

    private static String render(
            Activity activity,
            JSONObject config) {

        StringBuilder text = new StringBuilder();

        text.append("ETHIOGRAM MESSENGER\n");
        text.append("KALID MEDIA\n\n");

        text.append("Last fetched configuration\n\n");

        text.append("SERVICE STATUS\n");

        boolean maintenance =
            config.optBoolean(
                "maintenance_mode", false
            );

        if (maintenance) {

            text.append("Maintenance: ON\n");

            text.append(
                config.optString(
                    "maintenance_message",
                    "Scheduled maintenance"
                )
            );

        } else {

            text.append("Maintenance: OFF");
        }

        text.append("\n\n");
        text.append("APP UPDATES\n");

        JSONObject update =
            config.optJSONObject("latest_update");

        if (update == null) {

            text.append(
                "No published update available."
            );

        } else {

            long installedVersion =
                getInstalledVersion(activity);

            long latestVersion =
                update.optLong("version_code", -1);

            if (installedVersion < 0
                    || latestVersion <= 0) {

                text.append(
                    "Unable to compare versions."
                );

            } else if (latestVersion > installedVersion) {

                text.append("New update available!\n");

                text.append("Version: ");

                text.append(
                    update.optString("version_name")
                );

                text.append("\n");

                text.append(
                    update.optString("release_notes", "")
                );

            } else {

                text.append(
                    "No newer published version."
                );
            }
        }

        text.append("\n\n");
        text.append("ANNOUNCEMENTS\n");

        JSONArray announcements =
            config.optJSONArray("announcements");

        if (announcements == null
                || announcements.length() == 0) {

            text.append(
                "No announcements available."
            );

        } else {

            for (int i = 0;
                    i < announcements.length();
                    i++) {

                JSONObject item =
                    announcements.optJSONObject(i);

                if (item == null) {
                    continue;
                }

                text.append("\n");

                text.append(
                    item.optString("title")
                );

                text.append("\n\n");

                text.append(
                    item.optString("message")
                );

                text.append("\n\nLanguage: ");

                text.append(
                    item.optString("language", "all")
                );

                text.append("\n--------------------\n");
            }
        }

        String support =
            config.optString("support_url", "");

        if (!config.isNull("support_url")
                && support.startsWith("https://")) {

            text.append("\nSUPPORT\n");
            text.append(support);
        }

        return text.toString();
    }

    private static long getInstalledVersion(
            Activity activity) {

        try {

            PackageInfo info =
                activity.getPackageManager()
                    .getPackageInfo(
                        activity.getPackageName(), 0
                    );

            if (Build.VERSION.SDK_INT >= 28) {

                return info.getLongVersionCode();
            }

            return info.versionCode;

        } catch (Exception exception) {

            return -1;
        }
    }
}
