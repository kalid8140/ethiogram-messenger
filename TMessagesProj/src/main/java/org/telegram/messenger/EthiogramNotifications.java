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


    private static volatile String topicStatus =
        "Not checked in this session";

    private static long topicRequestId = 0;

    public static android.app.AlertDialog.Builder
            themedBuilder(android.app.Activity activity) {

        boolean dark =
            org.telegram.ui.ActionBar.Theme
                .isCurrentThemeDark();

        return new android.app.AlertDialog.Builder(
            activity,
            dark
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert
        );
    }

    private static synchronized void finishTopic(
            long requestId,
            String status) {

        if (requestId == topicRequestId) {
            topicStatus = status;
        }
    }

    private static void localTest(
            android.app.Activity activity) {

        if (!isEnabled(activity)
                || !hasPermission(activity)) {

            android.widget.Toast.makeText(
                activity,
                "Enable notifications first.",
                android.widget.Toast.LENGTH_LONG
            ).show();

            return;
        }

        java.util.HashMap<String, String> data =
            new java.util.HashMap<>();

        data.put(
            "title",
            "ETHIOGRAM MESSENGER V6.5.1"
        );

        data.put(
            "body",
            "Local notification test from KALID MEDIA."
        );

        show(activity, data);
    }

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


    public static synchronized void syncTopic(
            Context context) {

        Context app =
            context.getApplicationContext();

        if (!app.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE
            ).contains("enabled")) {

            return;
        }

        final boolean enabled = isEnabled(app);
        final long requestId = ++topicRequestId;

        topicStatus = enabled
            ? "Subscribing..."
            : "Unsubscribing...";

        try {

            com.google.firebase.messaging.FirebaseMessaging fcm =
                com.google.firebase.messaging.FirebaseMessaging
                    .getInstance();

            com.google.android.gms.tasks.Task<Void> task =
                enabled
                    ? fcm.subscribeToTopic(TOPIC)
                    : fcm.unsubscribeFromTopic(TOPIC);

            task.addOnCompleteListener(result -> {

                if (result.isSuccessful()) {

                    finishTopic(
                        requestId,
                        enabled
                            ? "Subscribed successfully"
                            : "Unsubscribed successfully"
                    );

                } else {

                    finishTopic(
                        requestId,
                        "Failed - please retry"
                    );
                }
            });

        } catch (RuntimeException error) {

            finishTopic(
                requestId,
                "Firebase unavailable - please retry"
            );
        }
    }

    public static void showSettings(android.app.Activity activity) {

        if (activity == null
                || activity.isFinishing()
                || activity.isDestroyed()) {
            return;
        }

        boolean enabled = isEnabled(activity);

        themedBuilder(activity)

            .setTitle("Ethiogram Notifications")

            .setMessage(
                "Status: " + (enabled ? "ON" : "OFF")
                + "\nFirebase: " + topicStatus
                + "\nAndroid permission: "
                + (hasPermission(activity)
                    ? "Allowed" : "Blocked")
                + "\n\nReceive app updates, announcements "
                + "and service alerts from KALID MEDIA."
                + "\n\nYou can disable these notifications "
                + "at any time."
            )

            .setPositiveButton("Enable", (dialog, which) -> {

                if (!hasPermission(activity)) {

                    themedBuilder(activity)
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
                    "Subscription requested. Reopen to check status.",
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

            .setNeutralButton(
                "Local Test",
                (dialog, which) -> localTest(activity)
            )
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
