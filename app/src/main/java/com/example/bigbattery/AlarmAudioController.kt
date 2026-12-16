package com.example.bigbattery

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.IOException

class AlarmAudioController(context: Context) {
    private val applicationContext = context.applicationContext
    private val audioManager =
        applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var mediaPlayer: MediaPlayer? = null
    private var textToSpeech: TextToSpeech? = null
    private var speechGeneration = 0
    private var speechText: String? = null
    private var originalVolume: Int? = null

    val isPlaying: Boolean
        get() = mediaPlayer?.isPlaying == true || speechText != null

    @Throws(IOException::class)
    fun play(
        userVolumePercent: Int,
        alarmMode: AlarmMode,
        alarmText: String,
        customAudioUri: String?,
    ) {
        if (alarmMode == AlarmMode.TEXT_TO_SPEECH && alarmText.isBlank()) {
            throw IllegalArgumentException("Alarm text cannot be empty")
        }
        if (alarmMode == AlarmMode.CUSTOM_AUDIO && customAudioUri.isNullOrBlank()) {
            throw IllegalArgumentException("Select an MP3 alarm sound first")
        }

        stop()

        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        originalVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
        val targetVolume = if (maxVolume == 0) {
            0
        } else {
            (maxVolume * userVolumePercent.coerceIn(10, 100) / 100f).toInt()
                .coerceIn(1, maxVolume)
        }

        try {
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetVolume, 0)
        } catch (exception: SecurityException) {
            Log.w(TAG, "System policy prevented changing alarm volume", exception)
        }

        when (alarmMode) {
            AlarmMode.DEFAULT_TONE -> {
                val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: run {
                        restoreVolume()
                        throw IOException("No alarm sound is configured on this device")
                    }
                playAudio(alarmUri)
            }
            AlarmMode.CUSTOM_AUDIO -> playAudio(Uri.parse(customAudioUri))
            AlarmMode.TEXT_TO_SPEECH -> playSpeech(alarmText)
        }
    }

    fun stop() {
        speechGeneration++
        speechText = null
        textToSpeech?.let {
            it.stop()
            it.shutdown()
        }
        textToSpeech = null

        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            try {
                if (player.isPlaying) player.stop()
            } catch (exception: IllegalStateException) {
                Log.w(TAG, "Alarm player was already stopped", exception)
            } finally {
                player.release()
            }
        }
        restoreVolume()
    }

    private fun playAudio(uri: Uri) {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(alarmAudioAttributes())
            player.setDataSource(applicationContext, uri)
            player.isLooping = true
            player.prepare()
            player.start()
            mediaPlayer = player
        } catch (exception: IOException) {
            player.release()
            restoreVolume()
            throw exception
        } catch (exception: RuntimeException) {
            player.release()
            restoreVolume()
            throw exception
        }
    }

    private fun playSpeech(text: String) {
        val generation = ++speechGeneration
        speechText = text
        try {
            textToSpeech = TextToSpeech(applicationContext) { status ->
                mainHandler.post {
                    if (generation != speechGeneration) return@post
                    if (status != TextToSpeech.SUCCESS) {
                        Log.e(TAG, "Text-to-speech initialization failed with status $status")
                        failSpeech(generation)
                        return@post
                    }

                    val engine = textToSpeech ?: return@post
                    engine.setAudioAttributes(alarmAudioAttributes())
                    engine.setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) = Unit

                            override fun onDone(utteranceId: String?) {
                                mainHandler.post {
                                    speakText(engine, text, generation)
                                }
                            }

                            @Suppress("DEPRECATION")
                            override fun onError(utteranceId: String?) {
                                Log.e(TAG, "Text-to-speech playback failed")
                                mainHandler.post { failSpeech(generation) }
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                Log.e(TAG, "Text-to-speech playback failed with code $errorCode")
                                mainHandler.post { failSpeech(generation) }
                            }
                        },
                    )
                    speakText(engine, text, generation)
                }
            }
        } catch (exception: IllegalArgumentException) {
            failSpeech(generation)
            throw exception
        } catch (exception: SecurityException) {
            failSpeech(generation)
            throw exception
        } catch (exception: IllegalStateException) {
            failSpeech(generation)
            throw exception
        }
    }

    private fun failSpeech(generation: Int) {
        if (generation != speechGeneration) return
        speechText = null
        restoreVolume()
    }

    private fun speakText(engine: TextToSpeech, text: String, generation: Int) {
        if (generation != speechGeneration) return
        val result = engine.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "$TAG-$generation",
        )
        if (result == TextToSpeech.ERROR) {
            Log.e(TAG, "Text-to-speech engine rejected alarm text")
            speechText = null
            restoreVolume()
        }
    }

    private fun alarmAudioAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    private fun restoreVolume() {
        val savedVolume = originalVolume ?: return
        originalVolume = null
        try {
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
        } catch (exception: SecurityException) {
            Log.e(TAG, "System policy prevented restoring alarm volume", exception)
        }
    }

    companion object {
        private const val TAG = "AlarmAudioController"
    }
}
