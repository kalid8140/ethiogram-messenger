package org.telegram.messenger;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;

public final class EthiogramConfig {

    private static final String API_URL =
        "https://ethiogram-admin-dashboard.onrender.com/api/v1/config";

    private static final int MAX_RESPONSE_SIZE = 1024 * 1024;

    private static final ExecutorService executor =
        Executors.newSingleThreadExecutor();

    private static final Handler mainHandler =
        new Handler(Looper.getMainLooper());

    private static volatile JSONObject cachedConfig;

    private static boolean loading = false;

    private EthiogramConfig() {
    }

    public interface Callback {

        void onSuccess(JSONObject config);

        void onError();
    }

    public static synchronized void fetch(Callback callback) {

        if (loading) {
            mainHandler.post(callback::onError);
            return;
        }

        loading = true;

        executor.execute(() -> {

            HttpsURLConnection connection = null;

            try {

                URL url = new URL(API_URL);

                connection =
                    (HttpsURLConnection) url.openConnection();

                connection.setRequestMethod("GET");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);

                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);

                connection.setRequestProperty(
                    "Accept", "application/json"
                );

                int status = connection.getResponseCode();

                if (status != 200) {
                    throw new IllegalStateException(
                        "Configuration unavailable"
                    );
                }

                ByteArrayOutputStream output =
                    new ByteArrayOutputStream();

                try (
                    InputStream input =
                        connection.getInputStream()
                ) {

                    byte[] buffer = new byte[4096];

                    int length;
                    int total = 0;

                    while ((length = input.read(buffer)) != -1) {

                        total += length;

                        if (total > MAX_RESPONSE_SIZE) {
                            throw new IllegalStateException(
                                "Response too large"
                            );
                        }

                        output.write(buffer, 0, length);
                    }
                }

                String body = new String(
                    output.toByteArray(),
                    StandardCharsets.UTF_8
                );

                JSONObject config = new JSONObject(body);

                if (!"1.0".equals(
                        config.optString("api_version")
                    )) {

                    throw new IllegalStateException(
                        "Unsupported API version"
                    );
                }

                cachedConfig = config;

                mainHandler.post(
                    () -> callback.onSuccess(config)
                );

            } catch (Exception exception) {

                mainHandler.post(callback::onError);

            } finally {

                if (connection != null) {
                    connection.disconnect();
                }

                synchronized (EthiogramConfig.class) {
                    loading = false;
                }
            }
        });
    }


    // ETHIOGRAM AUTO REFRESH

    private static long lastRefreshAttempt = -1;

    private static final long REFRESH_INTERVAL =
        5 * 60 * 1000L;

    public static synchronized void refreshIfNeeded() {

        long now = android.os.SystemClock.elapsedRealtime();

        if (loading) {
            return;
        }

        if (lastRefreshAttempt >= 0
                && now - lastRefreshAttempt < REFRESH_INTERVAL) {
            return;
        }

        lastRefreshAttempt = now;

        fetch(new Callback() {

            @Override
            public void onSuccess(JSONObject config) {
                // Configuration cached successfully.
            }

            @Override
            public void onError() {
                // Existing Telegram features remain available.
            }
        });
    }

    public static JSONObject getCachedConfig() {

        return cachedConfig;
    }

    public static String getAppName() {

        JSONObject config = cachedConfig;

        return config == null
            ? "ETHIOGRAM MESSENGER"
            : config.optString(
                "app_name", "ETHIOGRAM MESSENGER"
            );
    }

    public static boolean isMaintenanceEnabled() {

        JSONObject config = cachedConfig;

        return config != null
            && config.optBoolean(
                "maintenance_mode", false
            );
    }

    public static String getMaintenanceMessage() {

        JSONObject config = cachedConfig;

        return config == null
            ? ""
            : config.optString(
                "maintenance_message", ""
            );
    }
}
