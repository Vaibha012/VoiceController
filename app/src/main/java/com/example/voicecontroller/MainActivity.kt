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
import java.util.Locale

class MainActivity : Activity(), RecognitionListener {

    private lateinit var statusView: TextView
    private lateinit var scrollView: ScrollView
    private var model: Model? = null
    private var speechService: SpeechService? = null
    private var isListening = false
    private val logs = mutableListOf<String>()

    companion object {
        private const val REQUEST_RECORD_AUDIO = 1001
        private const val SAMPLE_RATE = 16000.0f
        private const val MAX_LINES = 40
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        statusView = TextView(this).apply {
            text = "VoiceController ready"
            textSize = 18f
            setPadding(36, 48, 36, 48)
        }

        scrollView = ScrollView(this).apply {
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
                appendLog("Microphone permission denied (enable in App info)")
            }
        }
    }

    private fun initVoskModel() {
        if (model != null) {
            startListening()
            return
        }

        appendLog("Unpacking Vosk model...")

        StorageService.unpack(
            this,
            "vosk-model-small-en-us-0.15",
            "model",
            { unpackedModel ->
                model = unpackedModel
                runOnUiThread {
                    appendLog("Model ready. Starting microphone...")
                }
                startListening()
            },
            { exception ->
                runOnUiThread {
                    appendLog("Failed to unpack model: ${exception.message}")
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
            isListening = true
            runOnUiThread {
                appendLog("Listening offline... say: clear, status, stop, or start")
            }
        } catch (e: IOException) {
            isListening = false
            runOnUiThread {
                appendLog("Recognizer error: ${e.message}")
            }
        }
    }

    private fun stopListening() {
        speechService?.stop()
        isListening = false
        appendLog("Action: Stopped listening (say 'start' or reopen to resume)")
    }

    private fun handleCommand(rawText: String) {
        val normalized = rawText.trim().lowercase(Locale.US)
        if (normalized.isEmpty()) return

        appendLog("Heard: $normalized")

        when {
            normalized == "clear" || normalized.endsWith(" clear") -> {
                logs.clear()
                appendLog("Action: Screen cleared")
            }
            normalized == "status" || normalized.contains("status") -> {
                val state = if (isListening) "ACTIVE" else "PAUSED"
                appendLog("Action: Status -> Mic $state, Model loaded")
            }
            normalized == "stop" || normalized.endsWith(" stop") -> {
                stopListening()
            }
            normalized == "start" || normalized == "listen" -> {
                if (!isListening) {
                    startListening()
                } else {
                    appendLog("Action: Already listening")
                }
            }
        }
    }

    override fun onPartialResult(hypothesis: String?) {
        val partial = extractJsonField(hypothesis, "partial")
        if (partial.isNotBlank()) {
            runOnUiThread {
                val base = logs.joinToString("\n")
                statusView.text = if (base.isEmpty()) "Hearing: $partial" else "$base\n\nHearing: $partial"
            }
        }
    }

    override fun onResult(hypothesis: String?) {
        val text = extractJsonField(hypothesis, "text")
        if (text.isNotBlank()) {
            runOnUiThread {
                handleCommand(text)
            }
        }
    }

    override fun onFinalResult(hypothesis: String?) {
        val text = extractJsonField(hypothesis, "text")
        if (text.isNotBlank()) {
            runOnUiThread {
                handleCommand(text)
            }
        }
    }

    override fun onError(exception: Exception?) {
        runOnUiThread {
            appendLog("Voice error: ${exception?.message ?: "unknown"}")
        }
    }

    override fun onTimeout() {
        runOnUiThread {
            isListening = false
            appendLog("Listening timed out.")
        }
    }

    private fun appendLog(line: String) {
        logs.add(line)
        while (logs.size > MAX_LINES) {
            logs.removeAt(0)
        }
        statusView.text = logs.joinToString("\n")
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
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
        isListening = false
        super.onDestroy()
    }
}
