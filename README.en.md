# Notification Reset

Reset notification channels for selected Android apps in batches on a rooted phone while keeping app data.

[Download APK](https://github.com/wyfang/notification-reset/releases/latest) · [简体中文](./README.md)

## Features

- Search by name or package and switch between third-party and system apps. Use root to read active channel counts for the current list.
- Select individual apps, select all, invert or clear the selection. Changing the search or scope clears the selection.
- Confirm the targets and check the results for each app. The summary separates cleared, already empty and unverified or nonempty apps.

## Usage

Install the APK, open 通知重置, select apps and tap 清空所选通知渠道. Review the names and packages before confirming. Grant root in your root manager on the first scan or reset. Test with a nonessential app first.

### Local build

Use macOS or Linux with Bash, zip, JDK 17, Android SDK Platform 36 and Build Tools 36.0.0. Set `JAVA_HOME` and `ANDROID_HOME`, then run

```sh
./build.sh
adb install -r build/notification-reset.apk
```

Installation requires ADB. The build creates and reuses a local debug key in `build/debug.keystore`. Keep it out of production releases. Deleting the key may prevent in-place upgrades.

## Notes

- The public v1.0.1 APK retains the original local debug signing key for in-place upgrades. Builds signed with a different key cannot be installed over it.
- Requires Android 11 or later and a root manager with `su`. Internal Android services may differ across releases and vendors.
- Uses `QUERY_ALL_PACKAGES` to enumerate visible installed apps for the current user. Some devices require additional consent. Excludes itself and core UIDs. No network permission or app list uploads.
- A reset clears posted notifications, channels and channel history, resets notification preferences and may affect notification listeners and Do Not Disturb settings. Apps with no channels or channel history are skipped. App storage is preserved.
- There is no undo. Apps may immediately recreate channels or fail to restore them, resulting in missed transaction, security or other alerts. Reopen the target apps and check settings afterward. Scan again after interruption.

## License

All rights reserved. No open-source license has been granted.
