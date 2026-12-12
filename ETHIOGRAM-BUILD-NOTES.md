# Ethiogram Messenger — build notes

Apply these files over the existing Git repository; do not replace its Git submodule references with empty ZIP directories. This source ZIP lacks submodule contents and pinned Git commit references. Restore them from the original repository revision before building (`git submodule update --init --recursive`). Do not substitute arbitrary latest dependency revisions.

GitHub Settings > Secrets and variables > Actions > New repository secret: TELEGRAM_API_ID and TELEGRAM_API_HASH. Optional private signing: SIGNING_KEY_BASE64, RELEASE_STORE_PASSWORD, RELEASE_KEY_ALIAS, RELEASE_KEY_PASSWORD. Without these optional secrets the existing dummy key is for testing only. Never publish with it.

Firebase package: com.ethiogram.messenger. Root google-services.json is copied into the app module by CI. Debug uses this package without a beta suffix. Other variants may require separate Firebase registrations.

Actions > Ethiogram Messenger Android > Run workflow. Download the APK artifact after success. This patch was not compiled; Android SDK and required submodules are missing in the supplied environment. Existing Gradle/AGP versions are retained and their availability is not verified.
