package org.telegram.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.UUID;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class EthiogramAnalytics {

    private static String getRelease() {
        try {
            Context context = ApplicationLoader.applicationContext;
            String version = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), 0)
                .versionName;
            if (version != null && !version.isEmpty()) {
                return "V" + version;
            }
        } catch (Exception ignored) {
        }
        return "unknown";
    }

    private static final String ENDPOINT =
        "https://ethiogram-admin-dashboard.onrender.com"
        + "/api/v1/analytics";

    private static final ExecutorService WORKER =
        Executors.newSingleThreadExecutor();

    private static final long INTERVAL =
        15 * 60 * 1000L;

    private static long lastAttempt = -INTERVAL;

    private static String status =
        "Not checked in this session";

    private EthiogramAnalytics() {
    }

    private static AtomicFile storage(Context context) {
        return new AtomicFile(
            new File(
                context.getNoBackupFilesDir(),
                "ethiogram_analytics.json"
            )
        );
    }

    private static String newToken() {

        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);

        StringBuilder text = new StringBuilder();

        for (byte value : bytes) {
            text.append(String.format(
                Locale.US, "%02x", value & 0xff
            ));
        }

        return text.toString();
    }

    private static JSONObject newState()
            throws Exception {

        JSONObject state = new JSONObject();

        state.put("id", UUID.randomUUID().toString());
        state.put("token", newToken());
        state.put("enabled", false);
        state.put("delete_pending", false);

        return state;
    }

    private static void save(
            Context context,
            JSONObject state) throws Exception {

        AtomicFile file = storage(context);
        FileOutputStream out = file.startWrite();

        try {
            out.write(
                state.toString().getBytes(
                    StandardCharsets.UTF_8
                )
            );

            file.finishWrite(out);

        } catch (Exception error) {
            file.failWrite(out);
            throw error;
        }
    }

    private static JSONObject load(
            Context context,
            boolean create) throws Exception {

        AtomicFile file = storage(context);

        try {

            JSONObject state = new JSONObject(
                new String(
                    file.readFully(),
                    StandardCharsets.UTF_8
                )
            );

            UUID.fromString(state.getString("id"));

            if (!state.getString("token")
                    .matches("[0-9a-f]{64}")) {
                throw new IllegalStateException();
            }

            return state;

        } catch (FileNotFoundException error) {

            if (file.getBaseFile().exists()) {
                throw error;
            }

            if (!create) {
                return null;
            }

            JSONObject state = newState();
            save(context, state);

            return state;
        }
    }

    private static String language() {

        try {

            String value = LocaleController
                .getInstance()
                .getCurrentLocaleInfo()
                .shortName;

            if (value != null
                    && value.matches("[A-Za-z0-9_-]{1,20}")) {

                return value.toLowerCase(Locale.US);
            }

        } catch (Exception ignored) {
        }

        return "unknown";
    }

    private static String request(
            JSONObject state,
            String action) throws Exception {

        JSONObject payload = new JSONObject();

        payload.put("action", action);
        payload.put("id", state.getString("id"));
        payload.put("token", state.getString("token"));

        if ("sync".equals(action)) {

            payload.put("version", getRelease());
            payload.put("language", language());
            payload.put("sdk", Build.VERSION.SDK_INT);

            payload.put("subscribed", JSONObject.NULL);
        }

        byte[] bytes = payload.toString().getBytes(
            StandardCharsets.UTF_8
        );

        HttpURLConnection connection =
            (HttpURLConnection) new URL(ENDPOINT)
                .openConnection();

        try {

            connection.setRequestMethod("POST");
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(25000);
            connection.setUseCaches(false);
            connection.setDoOutput(true);

            connection.setRequestProperty(
                "Content-Type", "application/json"
            );

            connection.setFixedLengthStreamingMode(
                bytes.length
            );

            try (OutputStream out =
                    connection.getOutputStream()) {

                out.write(bytes);
            }

            int code = connection.getResponseCode();

            if (code != 200) {
                return "HTTP " + code;
            }

            ByteArrayOutputStream buffer =
                new ByteArrayOutputStream();

            try (InputStream in =
                    connection.getInputStream()) {

                byte[] chunk = new byte[512];
                int size;

                while ((size = in.read(chunk)) != -1) {

                    if (buffer.size() + size > 2048) {
                        throw new IllegalStateException();
                    }

                    buffer.write(chunk, 0, size);
                }
            }

            JSONObject result = new JSONObject(
                new String(
                    buffer.toByteArray(),
                    StandardCharsets.UTF_8
                )
            );

            return result.optString(
                "status", "Invalid response"
            );

        } finally {
            connection.disconnect();
        }
    }

    private static void update(
            Context context,
            JSONObject state) throws Exception {

        lastAttempt = SystemClock.elapsedRealtime();

        if (state.optBoolean("delete_pending")) {

            String result = request(state, "delete");

            if ("deleted".equals(result)) {

                save(context, newState());

                status = "Analytics data deleted";

            } else {

                status = "Deletion pending: " + result;
            }

            return;
        }

        if (!state.optBoolean("enabled")) {
            return;
        }

        String result = request(state, "sync");

        status = "synced".equals(result)
            ? "Synced successfully"
            : "Sync unavailable: " + result;
    }

    public static void refreshIfNeeded(Context context) {

        Context app = context.getApplicationContext();

        WORKER.execute(() -> {

            try {

                JSONObject state = load(app, false);

                if (state == null) {
                    return;
                }

                if (!state.optBoolean("enabled")
                        && !state.optBoolean("delete_pending")) {
                    return;
                }

                if (SystemClock.elapsedRealtime()
                        - lastAttempt < INTERVAL) {
                    return;
                }

                update(app, state);

            } catch (Exception error) {
                status = "Connection or storage unavailable";
            }
        });
    }

    private static void toast(
            Activity activity,
            String message) {

        activity.runOnUiThread(() -> {

            if (!activity.isFinishing()
                    && !activity.isDestroyed()) {

                Toast.makeText(
                    activity,
                    message,
                    Toast.LENGTH_LONG
                ).show();
            }
        });
    }

    private static void change(
            Activity activity,
            boolean enable) {

        Context app = activity.getApplicationContext();

        WORKER.execute(() -> {

            try {

                JSONObject state = load(app, true);

                if (enable) {

                    if (state.optBoolean("delete_pending")) {

                        toast(
                            activity,
                            "Complete data deletion first."
                        );

                        return;
                    }

                    state.put("enabled", true);
                    save(app, state);

                } else {

                    if (!state.optBoolean("enabled")
                            && !state.optBoolean("delete_pending")) {

                        toast(activity, "Analytics already OFF");
                        return;
                    }

                    state.put("enabled", false);
                    state.put("delete_pending", true);

                    save(app, state);
                }

                update(app, state);

                toast(activity, status);

            } catch (Exception error) {

                status = "Connection or storage unavailable";

                toast(activity, status);
            }
        });
    }

    public static void showSettings(Activity activity) {

        if (activity == null
                || activity.isFinishing()
                || activity.isDestroyed()) {

            return;
        }

        Context app = activity.getApplicationContext();

        WORKER.execute(() -> {

            try {

                JSONObject state = load(app, true);

                final String id = state.getString("id");

                final String enabled =
                    state.optBoolean("enabled")
                        ? "ON" : "OFF";

                final String currentStatus =
                    state.optBoolean("delete_pending")
                        ? "Deletion pending"
                        : status;

                activity.runOnUiThread(() -> {

                    if (activity.isFinishing()
                            || activity.isDestroyed()) {
                        return;
                    }

                    EthiogramNotifications
                        .themedBuilder(activity)

                        .setTitle("Ethiogram Analytics")

                        .setMessage(
                            "Status: " + enabled
                            + "\nServer: " + currentStatus
                            + "\n\nOptional usage statistics:"
                            + "\nApp version, language,"
                            + "\nAndroid SDK and active time."
                            + "\n\nNo messages, phone numbers,"
                            + "\npasswords or OTP collection."
                            + "\n\nPilot Installation ID:\n"
                            + id
                        )

                        .setPositiveButton(
                            "Enable",
                            (dialog, which) ->
                                change(activity, true)
                        )

                        .setNegativeButton(
                            "Disable & Delete",
                            (dialog, which) -> {

                                EthiogramNotifications
                                    .themedBuilder(activity)
                                    .setTitle("Delete analytics data?")
                                    .setMessage(
                                        "Analytics will stop and "
                                        + "your installation record "
                                        + "will be deleted when "
                                        + "the server is reachable."
                                    )
                                    .setPositiveButton(
                                        "Confirm",
                                        (d, w) ->
                                            change(activity, false)
                                    )
                                    .setNegativeButton(
                                        "Cancel", null
                                    )
                                    .show();
                            }
                        )

                        .setNeutralButton(
                            "Copy Pilot ID",
                            (dialog, which) -> {

                                ClipboardManager clipboard =
                                    (ClipboardManager)
                                    activity.getSystemService(
                                        Context.CLIPBOARD_SERVICE
                                    );

                                if (clipboard != null) {

                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText(
                                            "Ethiogram Pilot ID",
                                            id
                                        )
                                    );

                                    toast(
                                        activity,
                                        "Pilot ID copied"
                                    );
                                }
                            }
                        )

                        .show();
                });

            } catch (Exception error) {

                toast(
                    activity,
                    "Analytics storage unavailable"
                );
            }
        });
    }
}
