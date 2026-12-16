package com.example.bigbattery

import android.content.Context

class PreferencesManager(context: Context) {
    private val preferences =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    var targetPercentage: Int
        get() = preferences.getInt(KEY_TARGET_PERCENTAGE, DEFAULT_TARGET_PERCENTAGE)
        set(value) {
            preferences.edit().putInt(KEY_TARGET_PERCENTAGE, value.coerceIn(50, 100)).apply()
        }

    var alarmVolumePercent: Int
        get() = preferences.getInt(KEY_ALARM_VOLUME_PERCENT, DEFAULT_ALARM_VOLUME_PERCENT)
        set(value) {
            preferences.edit().putInt(KEY_ALARM_VOLUME_PERCENT, value.coerceIn(10, 100)).apply()
        }

    var serviceEnabled: Boolean
        get() = preferences.getBoolean(KEY_SERVICE_ENABLED, false)
        set(value) {
            preferences.edit().putBoolean(KEY_SERVICE_ENABLED, value).apply()
        }

    var alarmMode: AlarmMode
        get() = AlarmMode.fromStorageValue(preferences.getString(KEY_ALARM_MODE, null))
        set(value) {
            preferences.edit().putString(KEY_ALARM_MODE, value.storageValue).apply()
        }

    var alarmText: String
        get() = preferences.getString(KEY_ALARM_TEXT, DEFAULT_ALARM_TEXT) ?: DEFAULT_ALARM_TEXT
        set(value) {
            preferences.edit().putString(KEY_ALARM_TEXT, value).apply()
        }

    var customAudioUri: String?
        get() = preferences.getString(KEY_CUSTOM_AUDIO_URI, null)
        set(value) {
            preferences.edit().putString(KEY_CUSTOM_AUDIO_URI, value).apply()
        }

    var customAudioName: String?
        get() = preferences.getString(KEY_CUSTOM_AUDIO_NAME, null)
        set(value) {
            preferences.edit().putString(KEY_CUSTOM_AUDIO_NAME, value).apply()
        }

    companion object {
        const val DEFAULT_TARGET_PERCENTAGE = 80
        const val DEFAULT_ALARM_VOLUME_PERCENT = 80
        const val DEFAULT_ALARM_TEXT = "Battery charging target reached."

        private const val PREFERENCES_NAME = "battery_monitor_preferences"
        private const val KEY_TARGET_PERCENTAGE = "target_percentage"
        private const val KEY_ALARM_VOLUME_PERCENT = "alarm_volume_percent"
        private const val KEY_SERVICE_ENABLED = "service_enabled"
        private const val KEY_ALARM_MODE = "alarm_mode"
        private const val KEY_ALARM_TEXT = "alarm_text"
        private const val KEY_CUSTOM_AUDIO_URI = "custom_audio_uri"
        private const val KEY_CUSTOM_AUDIO_NAME = "custom_audio_name"
    }
}

enum class AlarmMode(val storageValue: String) {
    DEFAULT_TONE("default"),
    TEXT_TO_SPEECH("text_to_speech"),
    CUSTOM_AUDIO("custom_audio");

    companion object {
        fun fromStorageValue(value: String?): AlarmMode =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT_TONE
    }
}
