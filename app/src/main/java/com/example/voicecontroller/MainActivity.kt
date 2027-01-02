package com.example.voicecontroller

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.IOException

class MainActivity : Activity(), RecognitionListener {

    private lateinit var statusView: TextView
    private var model: Model? = null
    private var speechService: SpeechService? = null

    companion object {
        private const val REQUEST_RECORD_AUDIO = 1001
        private const val SAMPLE_RATE = 16000.0f
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        statusView = TextView(this).apply {
            text = "VoiceController ready"
            textSize = 18f
            setPadding(36, 48, 36, 48)
        }

        val scrollView = ScrollView(this).apply {
            addView(statusView)
        }
        setContentView(scrollView)

        requestMicPermissionIfNeeded()
    }

    private fun requestMicPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val granted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestPermissions(
                    arrayOf(Manifest.permission.RECORD_AUDIO),
                    REQUEST_RECORD_AUDIO
                )
            } else {
                initVoskModel()
            }
        } else {
            initVoskModel()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_RECORD_AUDIO) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                initVoskModel()
            } else {
                statusView.text = "Microphone permission denied (enable in App info)"
            }
        }
    }

    private fun initVoskModel() {
        if (model != null) {
            startListening()
            return
        }

        statusView.text = "Unpacking Vosk model (first launch takes a bit)..."

        StorageService.unpack(
            this,
            "vosk-model-small-en-us-0.15",
            "model",
            { unpackedModel ->
                model = unpackedModel
                runOnUiThread {
                    statusView.text = "Model ready. Starting microphone..."
                }
                startListening()
            },
            { exception ->
                runOnUiThread {
                    statusView.text = "Failed to unpack model: ${exception.message}"
                }
            }
        )
    }

    private fun startListening() {
        val loadedModel = model ?: return
        try {
            val recognizer = Recognizer(loadedModel, SAMPLE_RATE)
            speechService?.stop()
            speechService = SpeechService(recognizer, SAMPLE_RATE).apply {
                startListening(this@MainActivity)
            }
            runOnUiThread {
                statusView.text = "Listening offline... speak now."
            }
        } catch (e: IOException) {
            runOnUiThread {
                statusView.text = "Recognizer error: ${e.message}"
            }
        }
    }

    override fun onPartialResult(hypothesis: String?) {
        val partial = extractJsonField(hypothesis, "partial")
        if (partial.isNotBlank()) {
            runOnUiThread {
                statusView.text = "Hearing: $partial"
            }
        }
    }

    override fun onResult(hypothesis: String?) {
        val text = extractJsonField(hypothesis, "text")
        if (text.isNotBlank()) {
            runOnUiThread {
                statusView.text = "Heard: $text"
            }
        }
    }

    override fun onFinalResult(hypothesis: String?) {
        val text = extractJsonField(hypothesis, "text")
        if (text.isNotBlank()) {
            runOnUiThread {
                statusView.text = "Final: $text"
            }
        }
    }

    override fun onError(exception: Exception?) {
        runOnUiThread {
            statusView.text = "Voice error: ${exception?.message ?: "unknown"}"
        }
    }

    override fun onTimeout() {
        runOnUiThread {
            statusView.text = "Listening timed out."
        }
    }

    private fun extractJsonField(json: String?, key: String): String {
        if (json.isNullOrBlank()) return ""
        return try {
            JSONObject(json).optString(key, "")
        } catch (_: Exception) {
            ""
        }
    }

    override fun onDestroy() {
        speechService?.stop()
        speechService?.shutdown()
        speechService = null
        model?.close()
        model = null
        super.onDestroy()
    }
}
