# Notification Log (`com.darji.notihistory`)

A privacy-first, offline Android notification history manager built with Kotlin, ObjectBox, Material 3, and Jetpack Compose.

## Features

- **Save & Recover Notifications** – Automatically logs incoming and deleted notifications locally on your device.
- **App Filter Bar** – Filter notifications at the top of the home screen by app, with **Showing** (include) and **Hiding** (exclude) modes.
- **Notification Image Capture** – Extracts and displays attached notification images (`BigPictureStyle` and `MessagingStyle` images) in the history list, detail dialog, and chat view.
- **Interactive Active Notifications Widget** – Home screen widget showing live active notifications with one-tap dismiss to clear them directly from the Android notification drawer.
- **Notification Flood Protection** – Per-package sliding-window rate limiter to ignore rapid notification bursts and protect storage and battery.
- **Search & Analytics** – Full-text search, advanced search, per-app charts, chat grouping, blacklist/whitelist, auto-cleanup, and biometric/PIN lock.

## Requirements

- Android 7.0+ (`minSdk 24`)
- Java 17 & Gradle (or GitHub Actions CI via `.github/workflows/build-ci.yml`)
