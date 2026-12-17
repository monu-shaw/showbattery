# AGENTS.md - ShowBattery Android App

## Project Overview
Build a lightweight, battery-efficient native Android application in **Kotlin** that:
1. Displays the current battery percentage in **large, high-visibility text** on the Android lock screen using an ongoing Foreground Service notification with a custom `RemoteViews` layout.
2. Automatically updates the percentage and indicates charging status (`⚡`) in real time without polling.
3. Triggers an alarm when the charging battery reaches the user's target percentage, using the device's default alarm tone, repeated custom text-to-speech, or a user-selected audio file.
4. Stops alarm playback after one minute or when the user taps Stop alarm, whichever happens first, and restores the user's original alarm volume.
5. Provides a simple stop-icon action in the lock-screen notification while the alarm is ringing.

---

## Tech Stack & Environment
- **Language:** Kotlin (100%)
- **UI Framework:** Jetpack Compose for the main configuration screen (`MainActivity`); XML `RemoteViews` for the custom notification layout (required by Android OS).
- **Min SDK:** API 26 (Android 8.0)
- **Target SDK:** API 35 (Android 15)
- **Architecture:** Single-module, MVVM / Service-driven architecture. Keep dependencies minimal (no heavy third-party libraries required).

---

## Core Architecture & File Structure

```text
app/src/main/
├── AndroidManifest.xml
├── java/com/example/bigbattery/
│   ├── MainActivity.kt               # Compose settings, alarm mode/text, MP3 picker, and test alarm
│   ├── BatteryMonitorService.kt      # Foreground Service listening to battery broadcasts & managing alarm
│   ├── AlarmAudioController.kt       # Default/custom MediaPlayer audio, TTS, volume override/restoration
│   └── PreferencesManager.kt         # SharedPreferences settings, including alarm mode and selected audio URI
└── res/
    ├── layout/
    │   └── notification_battery.xml  # Custom RemoteViews layout with large TextView (36sp+)
    └── drawable/
        ├── ic_battery_stat.xml       # Monochrome status-bar icon
        └── ic_stop_alarm.xml         # Simple notification action icon
```

---

## Implementation Rules & Android Constraints

### 1. Permissions & Manifest (`AndroidManifest.xml`)
- Declare the following permissions:
  - `android.permission.FOREGROUND_SERVICE`
  - `android.permission.FOREGROUND_SERVICE_SPECIAL_USE` (Required for Android 14+ non-standard foreground services; include `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="Real-time lock screen battery monitor and charging threshold alarm" />`).
  - `android.permission.POST_NOTIFICATIONS` (Required for Android 13+).
  - `android.permission.WAKE_LOCK` (To ensure alarm audio starts reliably when screen is off).
  - `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` for the battery-optimization settings prompt.
- Register `BatteryMonitorService` with `android:foregroundServiceType="specialUse"` and `android:exported="false"`.
- Declare a `<queries>` intent for `android.intent.action.TTS_SERVICE` so Android 11+ can discover installed TTS engines.

### 2. Battery Monitoring (`BatteryMonitorService.kt`)
- **NEVER poll the battery** using loops, `Handler`, or `WorkManager`.
- Dynamically register a `BroadcastReceiver` for `Intent.ACTION_BATTERY_CHANGED` inside `onCreate()` of the Foreground Service and unregister it in `onDestroy()`.
- Extract percentage via: `(level * 100 / scale.toFloat()).toInt()`.
- Extract charging state via `BatteryManager.EXTRA_STATUS` (`BATTERY_STATUS_CHARGING` or `BATTERY_STATUS_FULL`).
- **Debouncing:** Track an `alarmTriggeredForCurrentChargeCycle: Boolean` flag so the alarm fires only once when hitting the target percentage. Reset this flag to `false` when the charger is unplugged or battery drops below `targetPercentage - 2`.

### 3. Lock Screen Notification (`notification_battery.xml` & `NotificationCompat`)
- **Notification Channel:** Create a channel with `NotificationManager.IMPORTANCE_LOW` so 1% updates never make a sound, vibrate, or wake the screen.
- **Lock Screen Visibility:** Explicitly set `.setVisibility(NotificationCompat.VISIBILITY_PUBLIC)` so Android does not hide the large text on a secure lock screen.
- **Alert Behavior:** Set `.setOnlyAlertOnce(true)` and `.setOngoing(true)`.
- **Custom Layout (`notification_battery.xml`):**
  - Use standard `LinearLayout` or `RelativeLayout` (ConstraintLayout is not supported in `RemoteViews`).
  - Use a `TextView` with `android:textSize="40sp"` and `android:textStyle="bold"` for maximum readability on the lock screen.
- **Stop Action:** When the alarm is ringing, attach a simple stop-icon `PendingIntent` action (`"Stop alarm"`) that sends `ACTION_DISMISS_ALARM` to `BatteryMonitorService`. It must stop audio, restore volume, and update the notification.

### 4. Alarm Audio (`AlarmAudioController.kt`)
- Target `AudioManager.STREAM_ALARM` so the alert bypasses Silent/Vibrate modes.
- Before playing:
  1. Save `originalVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)`.
  2. Calculate the target volume as a percentage of the maximum alarm volume and clamp it to a valid stream value.
  3. Wrap `audioManager.setStreamVolume(...)` in a `try/catch (e: SecurityException)` block in case strict Do Not Disturb mode blocks programmatic volume changes.
- Support three persisted modes: the system default alarm tone, custom text repeated through `TextToSpeech`, or a user-selected audio URI played in a looping `MediaPlayer`.
- Configure audio with `AudioAttributes.USAGE_ALARM`. Use the Storage Access Framework to choose audio and persist its read permission; do not request broad storage access.
- The Test Alarm button must preview the currently selected mode.
- Upon stop or service destruction, stop/release audio resources and restore `originalVolume`.
- Auto-stop alarm playback after one minute unless the user stops it sooner from the notification.

### 5. Main Configuration UI (`MainActivity.kt`)
- Keep the UI clean and functional with Jetpack Compose:
  - **Toggle Switch:** Start / Stop the lock screen battery monitor service.
  - **Permission Prompt:** Request `POST_NOTIFICATIONS` runtime permission on Android 13+ before starting the service, plus a button guiding users to disable battery optimization (`Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) so the OS doesn't kill the service.
  - **Target Charge Slider:** 50% to 100% (default: 80%).
  - **Alarm Volume Slider:** 10% to 100% (default: 80%), with a "Test Alarm" button.
  - **Alarm Sound:** Choose the default tone, enter custom text for TTS, or select an MP3/audio file.

---

## Verification Checklist for Agent
- [ ] Does the notification display large, unclipped text on the lock screen without waking the screen on 1% updates?
- [ ] Does the alarm trigger accurately at the configured percentage only while plugged in?
- [ ] Can users choose the default tone, enter TTS text, and select a custom audio file, with the choice retained after restarting the app?
- [ ] Does the notification's stop action silence the alarm and restore the prior system alarm volume?
- [ ] Does the app compile cleanly without deprecated API warnings on Target SDK 35?
