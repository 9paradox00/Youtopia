package io.github.youtopia.tv

import android.Manifest
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.RequiresPermission
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine

/** What the phone's microphone hears, the way a TV takes it, see [FullLink.speak]. Until it's cancelled. */
@RequiresPermission(Manifest.permission.RECORD_AUDIO)
fun microphone(): Flow<ByteArray> = flow {
    val least = AudioRecord.getMinBufferSize(VOICE_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val recorder = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, VOICE_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, VOICE_HZ),
    )
    try {
        if (recorder.state != AudioRecord.STATE_INITIALIZED) throw IOException("No microphone")
        recorder.startRecording()
        val part = ByteArray(VOICE_HZ / 10)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = recorder.read(part, 0, part.size)
            if (count < 0) throw IOException("The microphone has stopped: $count")
            emit(part.copyOf(count))
        }
    } finally {
        recorder.release()
    }
}.flowOn(Dispatchers.IO)

/** How loud it is, from 0 to 1. */
fun loudness(sound: ByteArray): Float {
    var peak = 0
    for (at in 0..<sound.size - 1 step 2) {
        val sample = (sound[at].toInt() and 0xff) or (sound[at + 1].toInt() shl 8)
        peak = maxOf(peak, kotlin.math.abs(sample))
    }
    return (peak / 12_000f).coerceAtMost(1f)
}

/**
 * What's said to the phone, as text, by the service for it that the phone has. On the main thread only.
 *
 * @param onLoudness from 0 to 1
 * @return null if nothing was understood
 */
@RequiresPermission(Manifest.permission.RECORD_AUDIO)
suspend fun recognizeSpeech(context: Context, onLoudness: (Float) -> Unit): String? {
    val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
    try {
        return suspendCancellableCoroutine { waiting ->
            fun finish(text: String?) {
                if (waiting.isActive) waiting.resume(text?.trim()?.ifEmpty { null })
            }
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle) = finish(results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
                override fun onError(error: Int) {
                    Log.w("Voice", "Not understood: $error")
                    finish(null)
                }
                // The documentation gives no range. It's up to about 10 in loud speech.
                override fun onRmsChanged(rmsdB: Float) = onLoudness((rmsdB / 10).coerceIn(0f, 1f))
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = onLoudness(0f)
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            recognizer.startListening(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH),
            )
        }
    } finally {
        recognizer.destroy()
    }
}
