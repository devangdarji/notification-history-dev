# Notification Log

A privacy-first, offline Android notification history manager built with Kotlin, ObjectBox, Material 3, and Jetpack Compose.

**Repository:** [https://github.com/devangdarji/notification-history-dev](https://github.com/devangdarji/notification-history-dev)

---

## Features

- **Save & Recover Notifications** – Automatically records incoming and deleted notifications locally on your device.
- **App & Date/Time Filters** – Filter notifications at the top of the home screen using a multi-select **App Dropdown** and **Date & Time** presets (`Today`, `Last 24 Hours`, `Last 7 Days`, `Last 30 Days`, or `Custom Date Range`).
- **Notification Image Capture** – Extracts and displays attached notification images (`BigPictureStyle` and `MessagingStyle` images) in the list, detail dialog, and chat view.
- **Rich Notification Details** – View timestamps, package names, sub-text, category, channel ID, big text, conversation title, and people list, with one-tap **Copy** and **Share** actions.
- **Interactive Active Notifications Widget** – Home screen widget displaying live active notifications with one-tap dismiss to clear them directly from the Android notification drawer.
- **Notification Flood Protection** – Configurable per-package sliding-window rate limiter to ignore rapid notification bursts and protect storage and battery.
- **Analytics & Organization** – Per-app pie & detail charts, full-text and advanced search, chat grouping, blacklist/whitelist, auto-cleanup worker, ZIP import/export, and biometric/PIN lock.

---

## Project Structure

```text
notification-history-dev/
├── .github/workflows/
│   ├── build-ci.yml            # Automated Debug APK build & unit tests on push/PR
│   └── publish-release.yml     # Signed Release APK workflow on version tags (v*)
├── app/
│   ├── objectbox-models/       # ObjectBox schema definitions
│   └── src/main/
│       ├── java/com/android/alftendev/
│       │   ├── activities/     # Main, base list viewer, home screens, settings
│       │   ├── adapters/       # RecyclerView adapters & detail dialog
│       │   ├── composes/       # Jetpack Compose chat UI components
│       │   ├── models/         # ObjectBox entities (Notifications, PackageName)
│       │   ├── services/       # NotificationListenerServiceImpl
│       │   ├── utils/          # DBUtils, FloodGuard, ImageUtils, Auth, CleanupWorker
│       │   └── widget/         # Home screen widgets (Active, Last, Chat, Deleted)
│       └── res/                # Material 3 layouts, vector icons, themes, strings
├── build.gradle
└── settings.gradle
```

---

## Tech Stack

- **Language:** Kotlin (JVM 17)
- **UI:** XML + ViewBinding, Material Components (`Material 3`), Jetpack Compose
- **Database:** ObjectBox (`5.4.2`)
- **Charts:** MPAndroidChart (`v3.1.0`)
- **Background Work:** AndroidX WorkManager
- **Security:** AndroidX BiometricPrompt, local-only storage (no network permission)
- **Minimum SDK:** Android 7.0 (API 24) · **Target SDK:** API 37

---

## Setup & Build

### Prerequisites
- JDK 17
- Android SDK (or use GitHub Actions CI)

### Local Build
```bash
git clone https://github.com/devangdarji/notification-history-dev.git
cd notification-history-dev
./gradlew assembleDebug
```
The output APK will be generated at:
`app/build/outputs/apk/debug/app-debug.apk`

### GitHub Actions CI/CD
- **Debug APK (Automatic):** Every push or pull request to `main` runs `.github/workflows/build-ci.yml` and uploads `notification-history-dev-debug-apk` under **Actions → Artifacts**.
- **Signed Release APK:** Configure repository secrets (`ANDROID_KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) and push a tag (e.g., `git tag v1.0.0 && git push origin v1.0.0`) to trigger `.github/workflows/publish-release.yml`.

---

## Privacy & Permissions

- **Notification Access (`BIND_NOTIFICATION_LISTENER_SERVICE`):** Required to read and log notifications locally.
- **No Internet Access:** `ACCESS_NETWORK_STATE` is explicitly removed; all notification data and captured images stay on your device.

---

## Credits & License

- Built upon the open-source [notification-listener-android](https://github.com/Alfio010/notification-listener-android) project by **Alfio010**.
- Uses [MPAndroidChart](https://github.com/PhilJay/MPAndroidChart) (Apache License 2.0).
- Distributed under the terms of the [LICENSE](LICENSE) file in this repository.
