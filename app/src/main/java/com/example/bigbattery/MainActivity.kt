package com.example.bigbattery

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import java.io.IOException

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    BatterySettingsScreen()
                }
            }
        }
    }
}

@Composable
private fun BatterySettingsScreen() {
    val context = LocalContext.current
    val preferences = remember { PreferencesManager(context) }
    val alarmAudioController = remember { AlarmAudioController(context) }
    var serviceEnabled by remember { mutableStateOf(preferences.serviceEnabled) }
    var targetPercentage by remember {
        mutableIntStateOf(preferences.targetPercentage)
    }
    var alarmVolumePercent by remember {
        mutableIntStateOf(preferences.alarmVolumePercent)
    }
    var alarmMode by remember { mutableStateOf(preferences.alarmMode) }
    var alarmText by remember { mutableStateOf(preferences.alarmText) }
    var customAudioName by remember { mutableStateOf(preferences.customAudioName) }
    var testAlarmPlaying by remember { mutableStateOf(false) }

    DisposableEffect(alarmAudioController) {
        onDispose { alarmAudioController.stop() }
    }

    fun startMonitoring() {
        if (preferences.alarmMode == AlarmMode.TEXT_TO_SPEECH && preferences.alarmText.isBlank()) {
            Toast.makeText(context, "Enter the text for the spoken alarm.", Toast.LENGTH_LONG).show()
            return
        }
        if (preferences.alarmMode == AlarmMode.CUSTOM_AUDIO && preferences.customAudioUri.isNullOrBlank()) {
            Toast.makeText(context, "Choose an MP3 alarm sound first.", Toast.LENGTH_LONG).show()
            return
        }
        preferences.serviceEnabled = true
        serviceEnabled = true
        ContextCompat.startForegroundService(
            context,
            Intent(context, BatteryMonitorService::class.java),
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startMonitoring()
        } else {
            Toast.makeText(
                context,
                "Notification permission is required to show the battery monitor.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    val audioFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
                val displayName = context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                } ?: "Custom MP3 selected"
                preferences.customAudioUri = uri.toString()
                preferences.customAudioName = displayName
                customAudioName = displayName
            } catch (exception: SecurityException) {
                Log.e(TAG, "Unable to keep access to the selected alarm audio", exception)
                Toast.makeText(context, "Could not access that audio file.", Toast.LENGTH_LONG).show()
            } catch (exception: IllegalArgumentException) {
                Log.e(TAG, "Selected audio provider did not grant persistent access", exception)
                Toast.makeText(context, "Could not keep access to that audio file.", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun requestMonitoringStart() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startMonitoring()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Text("ShowBattery", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Keep your battery level visible on the lock screen and get an alarm while charging.",
            style = MaterialTheme.typography.bodyLarge,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Lock screen monitor", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (serviceEnabled) "Monitoring is on" else "Monitoring is off",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Switch(
                checked = serviceEnabled,
                onCheckedChange = { enabled ->
                    if (enabled) {
                        requestMonitoringStart()
                    } else {
                        preferences.serviceEnabled = false
                        serviceEnabled = false
                        context.stopService(
                            Intent(context, BatteryMonitorService::class.java),
                        )
                    }
                },
            )
        }

        Column {
            Text(
                "Alarm at $targetPercentage%",
                style = MaterialTheme.typography.titleMedium,
            )
            Slider(
                value = targetPercentage.toFloat(),
                onValueChange = { value ->
                    targetPercentage = value.toInt()
                    preferences.targetPercentage = targetPercentage
                },
                valueRange = 50f..100f,
                steps = 49,
            )
        }

        Column {
            Text(
                "Alarm volume: $alarmVolumePercent%",
                style = MaterialTheme.typography.titleMedium,
            )
            Slider(
                value = alarmVolumePercent.toFloat(),
                onValueChange = { value ->
                    alarmVolumePercent = value.toInt()
                    preferences.alarmVolumePercent = alarmVolumePercent
                },
                valueRange = 10f..100f,
                steps = 89,
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Alarm sound", style = MaterialTheme.typography.titleMedium)
            AlarmMode.entries.forEach { option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = alarmMode == option,
                        onClick = {
                            alarmMode = option
                            preferences.alarmMode = option
                        },
                    )
                    Text(
                        when (option) {
                            AlarmMode.DEFAULT_TONE -> "Default alarm tone"
                            AlarmMode.TEXT_TO_SPEECH -> "Speak custom text"
                            AlarmMode.CUSTOM_AUDIO -> "Use an MP3 file"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }

            when (alarmMode) {
                AlarmMode.DEFAULT_TONE -> Unit
                AlarmMode.TEXT_TO_SPEECH -> {
                    OutlinedTextField(
                        value = alarmText,
                        onValueChange = {
                            alarmText = it
                            preferences.alarmText = it
                        },
                        label = { Text("Text to speak") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                AlarmMode.CUSTOM_AUDIO -> {
                    Text(
                        customAudioName ?: "No MP3 selected",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = {
                            try {
                                audioFilePicker.launch(arrayOf("audio/*"))
                            } catch (exception: ActivityNotFoundException) {
                                Log.e(TAG, "No audio file picker is available", exception)
                                Toast.makeText(
                                    context,
                                    "No audio file picker is available.",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Choose MP3")
                    }
                }
            }
        }

        Button(
            onClick = {
                if (testAlarmPlaying) {
                    alarmAudioController.stop()
                    testAlarmPlaying = false
                } else {
                    try {
                        alarmAudioController.play(
                            alarmVolumePercent,
                            alarmMode,
                            alarmText,
                            preferences.customAudioUri,
                        )
                        testAlarmPlaying = true
                    } catch (exception: IOException) {
                        Log.e(TAG, "Unable to play test alarm", exception)
                        Toast.makeText(context, "Could not play the alarm sound.", Toast.LENGTH_LONG).show()
                    } catch (exception: IllegalArgumentException) {
                        Log.e(TAG, "Invalid test alarm configuration", exception)
                        Toast.makeText(context, "Could not play the alarm sound.", Toast.LENGTH_LONG).show()
                    } catch (exception: SecurityException) {
                        Log.e(TAG, "Permission denied while playing test alarm", exception)
                        Toast.makeText(context, "Could not play the alarm sound.", Toast.LENGTH_LONG).show()
                    } catch (exception: IllegalStateException) {
                        Log.e(TAG, "Test alarm player could not be started", exception)
                        Toast.makeText(context, "Could not play the alarm sound.", Toast.LENGTH_LONG).show()
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (testAlarmPlaying) "Stop Test Alarm" else "Test Alarm")
        }

        Spacer(modifier = Modifier.height(4.dp))

        Button(
            onClick = {
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}"),
                )
                try {
                    context.startActivity(intent)
                } catch (exception: ActivityNotFoundException) {
                    Log.e(TAG, "Battery optimization settings are unavailable", exception)
                    Toast.makeText(context, "Battery settings are unavailable.", Toast.LENGTH_LONG).show()
                } catch (exception: SecurityException) {
                    Log.e(TAG, "Battery optimization request was denied", exception)
                    Toast.makeText(context, "Could not open battery optimization settings.", Toast.LENGTH_LONG).show()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Disable battery optimization")
        }
    }
}

private const val TAG = "MainActivity"
