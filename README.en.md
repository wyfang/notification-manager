# Notification Manager

Manage app notification settings in batches, view sending statistics and reset channels on rooted Xiaomi phones.

[Download APK](https://github.com/wyfang/notification-manager/releases/latest/download/notification-manager.apk) · [简体中文](./README.md)

## Features

- Manage notification permission, badges, floating notifications, lock screen notifications, sound and vibration separately. Toggle one app or select several to enable or disable a setting. Each change is read back.
- Search by name or package, show all, third-party or system apps, and sort by last notification, frequency or name. Filter by the selected setting’s on or off state.
- Sort by active channel count in 通知类别, reset selected apps’ channels and verify the results.

## Usage

Open 通知管理, allow app list access and grant root in your root manager. The previous Notification Reset package can remain installed alongside this app. Older releases may only support channel resets.

Swipe the tab bar to choose a setting. Select all and invert apply only to eligible apps in the current list. Changing tabs, search or filters clears the selection. Subsettings require notification permission. Tap 刷新 after changing system settings.

### Local build

Use macOS or Linux with Bash, zip, JDK 17, Android SDK Platform 36 and Build Tools 36.0.0. Set `JAVA_HOME` and `ANDROID_HOME`, then run

```sh
./build.sh
adb install -r build/notification-manager.apk
```

Installation requires ADB. The build creates and reuses a local debug key in `build/debug.keystore`. The v1.1.0 APK uses the same local debug key as the device test build. Self-built APKs usually have a different signature and cannot replace the published APK in place. Deleting the key may prevent in-place upgrades.

## Notes

- Requires Android 11 or later and a root manager with `su`. The new package `net.wyfang.notificationmanager` needs its own authorization.
- Subsettings and usage statistics depend on Xiaomi system interfaces in the owner profile, tested on Xiaomi 15 with HyperOS 4. Frequency uses descending system notification counts. Other systems may support only some features. Unknown switches are disabled and the system can reject changes.
- Uses `QUERY_ALL_PACKAGES` to list visible apps for the current user, excluding itself and core UIDs. Statistics use app identifiers, timestamps and counts without reading notification content. No network permission.
- A reset clears posted notifications, channels and channel history, resets notification preferences and may affect notification listeners and Do Not Disturb settings. Apps with no channels or channel history are skipped. App storage is preserved.
- There is no undo. Apps may immediately recreate channels or fail to restore them, resulting in missed transaction, security or other alerts. Reopen the target apps and check settings afterward. Scan again after interruption.

## License

All rights reserved. No open-source license has been granted.
