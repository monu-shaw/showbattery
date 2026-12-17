# ShowBattery

A native Android battery monitor that keeps the current battery percentage visible
in an ongoing lock-screen notification and can play a charging-threshold alarm.
The alarm can use the device's default tone, repeat custom text with text-to-speech,
or loop an MP3 selected from the device. A notification action stops the alarm.
Alarms stop automatically after one minute if they are not stopped sooner.

## Build

Open the project in Android Studio or build it with Gradle:

```shell
./gradlew :app:assembleDebug
```

The project targets Android 15 (API 35), with Android 8.0 (API 26) as its
minimum supported version. On Android 13 and later, grant notification
permission before enabling the monitor. The app does not poll battery state;
it listens for system battery-change broadcasts.