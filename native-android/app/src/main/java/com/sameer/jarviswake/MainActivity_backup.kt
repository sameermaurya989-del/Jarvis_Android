
package com.sameer.jarviswake

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeech.Engine
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.Gravity
import android.graphics.Color
import com.openwakeword.OpenWakeWord
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {

    private lateinit var status: TextView
    private var detector: OpenWakeWord? = null
    private var tts: TextToSpeech? = null
    private var voiceReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        tts = TextToSpeech(this, this)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(30, 30, 30, 30)
            setBackgroundColor(Color.rgb(15, 20, 35))
        }

        val title = TextView(this).apply {
            text = "J.A.R.V.I.S"
            textSize = 30f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        status = TextView(this).apply {
            text = "JARVIS is ready"
            textSize = 17f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(10, 30, 10, 30)
        }

        val startButton = Button(this).apply {
            text = "START HEY JARVIS"
            setOnClickListener { startDetector() }
        }

        val testButton = Button(this).apply {
            text = "TEST VOICE"
            setOnClickListener {
                speak("Hello Sameer, main tumhara JARVIS hoon. Main taiyar hoon!")
            }
        }

        val stopButton = Button(this).apply {
            text = "STOP"
            setOnClickListener {
                detector?.stop()
                detector?.release()
                detector = null
                status.text = "JARVIS stopped"
            }
        }

        layout.addView(title)
        layout.addView(status)
        layout.addView(startButton)
        layout.addView(testButton)
        layout.addView(stopButton)

        setContentView(layout)
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val language = tts?.setLanguage(Locale("hi", "IN"))
            voiceReady = language != TextToSpeech.LANG_MISSING_DATA &&
                    language != TextToSpeech.LANG_NOT_SUPPORTED

            tts?.setSpeechRate(0.90f)
            tts?.setPitch(1.15f)

            if (voiceReady) {
                speak("Hello Sameer, main taiyar hoon!")
                status.text = "Voice ready"
            } else {
                status.text = "Hindi voice unavailable. Install Hindi voice data."
            }
        } else {
            status.text = "Voice initialization failed"
        }
    }

    private fun speak(message: String) {
        if (voiceReady) {
            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "JARVIS")
        }
    }

    private fun startDetector() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100)
            return
        }

        try {
            detector?.stop()
            detector?.release()

            detector = OpenWakeWord.Builder(this)
                .setModel(OpenWakeWord.BuiltInModel.HEY_JARVIS)
                .setThreshold(0.5f)
                .build()

            detector?.start { score ->
                runOnUiThread {
                    status.text = "HEY JARVIS DETECTED! Score: $score"
                    speak("Ji Sameer, main sun raha hoon!")
                }
            }

            status.text = "Listening for Hey JARVIS..."
            speak("JARVIS listening mode mein hai.")
        } catch (e: Exception) {
            status.text = "Error: ${e.message}"
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == 100 &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startDetector()
        } else {
            status.text = "Microphone permission required"
        }
    }

    override fun onDestroy() {
        detector?.stop()
        detector?.release()
        detector = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}
