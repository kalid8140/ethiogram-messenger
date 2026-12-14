package org.telegram.messenger;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import org.telegram.ui.LaunchActivity;

import java.util.Map;

public final class EthiogramNotifications {

    public static final String CHANNEL_ID =
        "ethiogram_announcements";

    public static final String TOPIC =
        "ethiogram_announcements_v1";

    private static final String PREFS =
        "ethiogram_notifications";

    private EthiogramNotifications() {
    }

    public static boolean isEnabled(Context context) {

        return context.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE
        ).getBoolean("enabled", false);
    }

    public static void setEnabled(
            Context context,
            boolean enabled) {

        context.getSharedPreferences(
            PREFS, Context.MODE_PRIVATE
        ).edit()
            .putBoolean("enabled", enabled)
            .apply();
    }

    public static boolean hasPermission(Context context) {

        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED) {

            return false;
        }

        NotificationManager manager =
            (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE
            );

        if (manager == null) {
            return false;
        }

        return Build.VERSION.SDK_INT < 24
            || manager.areNotificationsEnabled();
    }


    // ETHIOGRAM NOTIFICATION SETTINGS

    public static void syncTopic(Context context) {

        Context app = context.getApplicationContext();

        if (!app.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE
            ).contains("enabled")) {
            return;
        }

        try {
            com.google.firebase.messaging.FirebaseMessaging fcm =
                com.google.firebase.messaging.FirebaseMessaging
                    .getInstance();

            if (isEnabled(app)) {
                fcm.subscribeToTopic(TOPIC);
            } else {
                fcm.unsubscribeFromTopic(TOPIC);
            }

        } catch (RuntimeException ignored) {
            // Existing Telegram features remain available.
        }
    }

    public static void showSettings(android.app.Activity activity) {

        if (activity == null
                || activity.isFinishing()
                || activity.isDestroyed()) {
            return;
        }

        boolean enabled = isEnabled(activity);

        new android.app.AlertDialog.Builder(activity)

            .setTitle("Ethiogram Notifications")

            .setMessage(
                "Status: " + (enabled ? "ON" : "OFF")
                + "\\n\\nReceive app updates, announcements "
                + "and service alerts from KALID MEDIA."
                + "\\n\\nYou can disable these notifications "
                + "at any time."
            )

            .setPositiveButton("Enable", (dialog, which) -> {

                if (!hasPermission(activity)) {

                    new android.app.AlertDialog.Builder(activity)
                        .setTitle("Notification Permission")
                        .setMessage(
                            "Allow notifications in Android Settings, "
                            + "then return here and select Enable."
                        )
                        .setPositiveButton("Open Settings", (d, w) -> {

                            Intent intent;

                            if (Build.VERSION.SDK_INT >= 26) {
                                intent = new Intent(
                                    android.provider.Settings
                                        .ACTION_APP_NOTIFICATION_SETTINGS
                                );

                                intent.putExtra(
                                    android.provider.Settings
                                        .EXTRA_APP_PACKAGE,
                                    activity.getPackageName()
                                );

                            } else {

                                intent = new Intent(
                                    android.provider.Settings
                                        .ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse(
                                        "package:" + activity.getPackageName()
                                    )
                                );
                            }

                            activity.startActivity(intent);
                        })
                        .setNegativeButton("Cancel", null)
                        .show();

                    return;
                }

                createChannel(activity);
                setEnabled(activity, true);
                syncTopic(activity);

                android.widget.Toast.makeText(
                    activity,
                    "ON - Subscription requested",
                    android.widget.Toast.LENGTH_SHORT
                ).show();
            })

            .setNegativeButton("Disable", (dialog, which) -> {

                setEnabled(activity, false);
                syncTopic(activity);

                android.widget.Toast.makeText(
                    activity,
                    "Ethiogram Notifications OFF",
                    android.widget.Toast.LENGTH_SHORT
                ).show();
            })

            .setNeutralButton("Close", null)
            .show();
    }

    public static void createChannel(Context context) {

        if (Build.VERSION.SDK_INT < 26) {
            return;
        }

        NotificationManager manager =
            (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE
            );

        if (manager == null) {
            return;
        }

        NotificationChannel channel =
            new NotificationChannel(
                CHANNEL_ID,
                "Ethiogram Announcements",
                NotificationManager.IMPORTANCE_DEFAULT
            );

        channel.setDescription(
            "App updates and announcements from Ethiogram"
        );

        manager.createNotificationChannel(channel);
    }

    private static String limit(
            String value,
            int maxLength) {

        if (value == null) {
            return "";
        }

        return value.substring(
            0, Math.min(value.length(), maxLength)
        );
    }

    public static void show(
            Context context,
            Map<String, String> data) {

        if (!isEnabled(context)
                || !hasPermission(context)) {
            return;
        }

        String title = limit(data.get("title"), 150);
        String body = limit(data.get("body"), 2000);

        if (title.trim().isEmpty()) {
            title = "ETHIOGRAM MESSENGER";
        }

        if (body.trim().isEmpty()) {
            return;
        }

        createChannel(context);

        Intent intent =
            new Intent(context, LaunchActivity.class);

        intent.addFlags(
            Intent.FLAG_ACTIVITY_CLEAR_TOP
            | Intent.FLAG_ACTIVITY_SINGLE_TOP
        );

        PendingIntent pendingIntent =
            PendingIntent.getActivity(
                context,
                6505,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT
                | PendingIntent.FLAG_IMMUTABLE
            );

        Notification.Builder builder;

        if (Build.VERSION.SDK_INT >= 26) {

            builder = new Notification.Builder(
                context, CHANNEL_ID
            );

        } else {

            builder = new Notification.Builder(context);
        }

        builder
            .setSmallIcon(
                android.R.drawable.ic_dialog_info
            )
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(
                new Notification.BigTextStyle()
                    .bigText(body)
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setColor(0xFF2563EB)
            .setVisibility(Notification.VISIBILITY_PRIVATE);

        NotificationManager manager =
            (NotificationManager) context.getSystemService(
                Context.NOTIFICATION_SERVICE
            );

        if (manager != null) {

            int notificationId =
                (int) (System.currentTimeMillis()
                    & 0x7fffffff);

            try {

                manager.notify(
                    "ethiogram",
                    notificationId,
                    builder.build()
                );

            } catch (SecurityException ignored) {
                // Notification permission was revoked.
            }
        }
    }
}
