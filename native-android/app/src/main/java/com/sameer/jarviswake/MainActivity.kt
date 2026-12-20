package com.sameer.jarviswake

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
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
    private var recognizer: SpeechRecognizer? = null

    private var voiceReady = false
    private var waitingForCommand = false

    private val handler = Handler(Looper.getMainLooper())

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
            setOnClickListener {
                startDetector()
            }
        }

        val testButton = Button(this).apply {
            text = "TEST VOICE"
            setOnClickListener {
                speak("Hello Sameer, main tumhara JARVIS hoon!")
            }
        }

        val stopButton = Button(this).apply {
            text = "STOP"
            setOnClickListener {
                stopAll()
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

            voiceReady =
                language != TextToSpeech.LANG_MISSING_DATA &&
                language != TextToSpeech.LANG_NOT_SUPPORTED

            tts?.setSpeechRate(0.90f)
            tts?.setPitch(1.15f)

            if (voiceReady) {
                status.text = "Voice ready"
                speak("Hello Sameer, main taiyar hoon!")
            } else {
                status.text = "Hindi voice unavailable"
            }
        } else {
            status.text = "Voice initialization failed"
        }
    }

    private fun speak(message: String) {
        if (voiceReady) {
            tts?.speak(
                message,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "JARVIS"
            )
        }
    }

    private fun startDetector() {
        Log.d("JARVIS_WAKE", "startDetector entered")

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {

            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                100
            )
            return
        }

        if (waitingForCommand) return

        try {
            detector?.stop()
            detector?.release()
            detector = null

            detector = OpenWakeWord.Builder(this)
                .setModel(OpenWakeWord.BuiltInModel.HEY_JARVIS)
                .setThreshold(0.1f)
                .build()

            Log.d("JARVIS_WAKE", "Detector built successfully")
            Log.d("JARVIS_WAKE", "Calling detector.start()")
            detector?.start { score ->
                Log.d("JARVIS_WAKE", "Wake callback score=$score")

                runOnUiThread {

                    if (!waitingForCommand) {

                        waitingForCommand = true

                        detector?.stop()
                        detector?.release()
                        detector = null

                        status.text = "JARVIS activated!"

                        speak("Ji Sameer, apna command boliye!")

                        handler.postDelayed({
                            startCommandListening()
                        }, 1500)
                    }
                }
            }

            Log.d("JARVIS_WAKE", "Listening status set")
            status.text = "Listening for Hey JARVIS..."
            speak("JARVIS listening mode mein hai.")

        } catch (e: Exception) {
            Log.e("JARVIS_WAKE", "Detector error", e)
            status.text = "Error: ${e.message}"
        }
    }

    private fun startCommandListening() {

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "Speech recognition unavailable"
            speak("Speech recognition available nahi hai.")
            restartWake()
            return
        }

        try {
            recognizer?.destroy()

            recognizer = SpeechRecognizer.createSpeechRecognizer(this)

            recognizer?.setRecognitionListener(object : RecognitionListener {

                override fun onReadyForSpeech(params: Bundle?) {
                    status.text = "Boliye Sameer, main sun raha hoon!"
                }

                override fun onBeginningOfSpeech() {
                    status.text = "Listening to command..."
                }

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    status.text = "Processing command..."
                }

                override fun onError(error: Int) {
                    status.text = "Command not recognized. Try again."
                    speak("Maaf kijiye, dobara boliye.")
                    restartWake()
                }

                override fun onResults(results: Bundle?) {

                    val commands = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )

                    val command = commands?.firstOrNull()

                    if (command.isNullOrBlank()) {
                        speak("Command samajh nahi aaya.")
                        restartWake()
                    } else {
                        status.text = "Command: $command"
                        executeCommand(command)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {}

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }

            recognizer?.startListening(intent)

        } catch (e: Exception) {
            status.text = "Recognition error: ${e.message}"
            restartWake()
        }
    }

    private fun executeCommand(rawCommand: String) {

        val command = rawCommand.lowercase(Locale.ROOT)

        when {

            command.contains("youtube") ||
            command.contains("यूट्यूब") -> {
                openWebsite("https://www.youtube.com", "YouTube khol raha hoon!")
            }

            command.contains("whatsapp") ||
            command.contains("व्हाट्सएप") -> {
                openWebsite("https://www.whatsapp.com", "WhatsApp khol raha hoon!")
            }

            command.contains("instagram") ||
            command.contains("इंस्टाग्राम") -> {
                openWebsite("https://www.instagram.com", "Instagram khol raha hoon!")
            }

            command.contains("chrome") ||
            command.contains("क्रोम") -> {
                openWebsite("https://www.google.com", "Chrome ke liye Google khol raha hoon!")
            }

            command.contains("google") ||
            command.contains("गूगल") -> {
                openWebsite("https://www.google.com", "Google khol raha hoon!")
            }

            command.contains("hello") ||
            command.contains("हेलो") -> {
                speak("Hello Sameer, main tumhara JARVIS hoon!")
                restartWake()
            }

            command.contains("band ho jao") ||
            command.contains("close jarvis") -> {
                speak("Alvida Sameer!")
                handler.postDelayed({
                    stopAll()
                    finish()
                }, 1200)
            }

            else -> {
                speak("Maaf kijiye Sameer, ye command abhi mere paas nahi hai.")
                restartWake()
            }
        }
    }

    private fun openWebsite(url: String, message: String) {

        try {
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse(url)
            )

            startActivity(intent)
            speak(message)

            restartWake()

        } catch (e: Exception) {
            status.text = "Unable to open app: ${e.message}"
            speak("App open nahi ho pa raha hai.")
            restartWake()
        }
    }

    private fun restartWake() {

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        handler.postDelayed({

            waitingForCommand = false
            startDetector()

        }, 2500)
    }

    private fun stopAll() {

        handler.removeCallbacksAndMessages(null)

        waitingForCommand = false

        detector?.stop()
        detector?.release()
        detector = null

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == 100 &&
            grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED) {

            startDetector()

        } else {
            status.text = "Microphone permission required"
        }
    }

    override fun onDestroy() {
        stopAll()

        tts?.stop()
        tts?.shutdown()
        tts = null

        super.onDestroy()
    }
}
