package com.sameer.jarviswake

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import java.util.Date
import java.text.SimpleDateFormat
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Button
import android.widget.EditText
import android.text.InputType
import android.widget.LinearLayout
import android.widget.TextView
import android.view.Gravity
import android.graphics.Color
import android.media.AudioRecord
import android.media.AudioFormat
import android.media.MediaRecorder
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

        val keyInput = EditText(this).apply {
            hint = "Paste Gemini API Key"
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setText(
                getSharedPreferences("jarvis_settings", MODE_PRIVATE)
                    .getString("gemini_api_key", "")
            )
        }

        val saveKeyButton = Button(this).apply {
            text = "SAVE GEMINI API KEY"
            setOnClickListener {
                val key = keyInput.text.toString().trim()
                if (key.isEmpty()) {
                    status.text = "Please enter Gemini API key"
                } else {
                    getSharedPreferences("jarvis_settings", MODE_PRIVATE)
                        .edit()
                        .putString("gemini_api_key", key)
                        .apply()
                    status.text = "Gemini API key saved on this phone"
                }
            }
        }


        val elevenKeyInput = EditText(this).apply {
            hint = "Paste ElevenLabs API Key"
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setText(
                getSharedPreferences("jarvis_settings", MODE_PRIVATE)
                    .getString("elevenlabs_api_key", "")
            )
        }

        val saveElevenKeyButton = Button(this).apply {
            text = "SAVE ELEVENLABS API KEY"
            setOnClickListener {
                val key = elevenKeyInput.text.toString().trim()
                if (key.isEmpty()) {
                    status.text = "Please enter ElevenLabs API key"
                } else {
                    getSharedPreferences("jarvis_settings", MODE_PRIVATE)
                        .edit()
                        .putString("elevenlabs_api_key", key)
                        .apply()
                    status.text = "ElevenLabs API key saved on this phone"
                }
            }
        }

        val startButton = Button(this).apply {
            text = "START HEY JARVIS"
            setOnClickListener {
                startDetector()
            }
        }

        val micButton = Button(this).apply {
            text = "MIC TEST (2 SECONDS)"
            setOnClickListener { startMicTest() }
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
                stopService(Intent(this@MainActivity, JarvisService::class.java))
                status.text = "JARVIS stopped"
            }
        }

        val skillsButton = Button(this).apply {
            text = "SKILLS CENTER"
            setOnClickListener {
                startActivity(
                    Intent(
                        this@MainActivity,
                        com.sameer.jarviswake.skills.SkillCenterActivity::class.java
                    )
                )
            }
        }

        layout.addView(title)
        layout.addView(status)
        layout.addView(keyInput)
        layout.addView(saveKeyButton)
        layout.addView(elevenKeyInput)
        layout.addView(saveElevenKeyButton)
        layout.addView(startButton)
        layout.addView(micButton)
        layout.addView(testButton)
        layout.addView(stopButton)
        layout.addView(skillsButton)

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
                handler.postDelayed({
                    startDetector()
                }, 2500)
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
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(Manifest.permission.RECORD_AUDIO),
                100
            )
            return
        }

        if (checkSelfPermission(Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(Manifest.permission.CAMERA),
                101
            )
            return
        }

        if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
            != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                arrayOf(Manifest.permission.READ_CONTACTS),
                102
            )
            return
        }

        startJarvisService()
    }

    private fun startJarvisService() {
        try {
            val serviceIntent = Intent(this@MainActivity, JarvisService::class.java)
                .setAction(JarvisService.ACTION_START)

            startForegroundService(serviceIntent)
            status.text = "JARVIS background listening service started"
        } catch (e: Exception) {
            Log.e("JARVIS_WAKE", "Service start failed", e)
            status.text = "Service error: ${e.message}"
        }
    }

    private fun startMicTest() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED) {
            status.text = "Microphone permission required"
            return
        }

        detector?.stop()
        detector?.release()
        detector = null
        waitingForCommand = false

        status.text = "MIC TEST: Speak Hello JARVIS now!"

        Thread {
            var recorder: AudioRecord? = null
            var total = 0L
            var samples = 0L

            try {
                val rate = 16000
                val minSize = AudioRecord.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )

                if (minSize <= 0) {
                    throw IllegalStateException("Invalid microphone buffer: $minSize")
                }

                recorder = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minSize, 4096)
                )

                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    throw IllegalStateException("AudioRecord initialization failed")
                }

                recorder.startRecording()
                val buffer = ShortArray(1024)
                val endTime = System.currentTimeMillis() + 2000

                while (System.currentTimeMillis() < endTime) {
                    val count = recorder.read(buffer, 0, buffer.size)
                    if (count > 0) {
                        for (i in 0 until count) {
                            val value = buffer[i].toLong()
                            total += value * value
                        }
                        samples += count
                    }
                }

                val rms = if (samples > 0) {
                    kotlin.math.sqrt(total.toDouble() / samples).toInt()
                } else 0

                runOnUiThread {
                    status.text = "MIC RMS: $rms | " +
                        if (rms > 200) "Audio detected" else "Very low/no audio"
                }

            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "MIC TEST ERROR: ${e.message}"
                }
            } finally {
                try {
                    recorder?.stop()
                } catch (_: Exception) {}
                recorder?.release()

                handler.postDelayed({
                    startDetector()
                }, 1500)
            }
        }.start()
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

            
            command.contains("time") ||
            command.contains("समय") ||
            command.contains("टाइम") ||
            command.contains("kitne baje") ||
            command.contains("कितने बजे") ||
            command.contains("samay") -> {
                val time = SimpleDateFormat("hh:mm a", Locale("hi", "IN")).format(Date())
                speak("Abhi samay hai $time")
                restartWake()
            }

            command.contains("date") ||
            command.contains("तारीख") ||
            command.contains("tarikh") ||
            command.contains("आज कौन सा दिन") -> {
                val date = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale("hi", "IN")).format(Date())
                speak("Aaj $date hai")
                restartWake()
            }

            command.contains("battery") ||
            command.contains("charging") ||
            command.contains("बैटरी") ||
            command.contains("चार्ज") -> {
                val battery = getSystemService(BATTERY_SERVICE) as BatteryManager
                val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val info = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val state = info?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = state == BatteryManager.BATTERY_STATUS_CHARGING ||
                    state == BatteryManager.BATTERY_STATUS_FULL

                speak("Battery $level percent hai. " +
                    if (charging) "Phone charging par hai." else "Phone charging par nahi hai.")
                restartWake()
            }

            command.contains("youtube") ||
            command.contains("यूट्यूब") -> {
                openWebsite("https://www.youtube.com", "YouTube khol raha hoon!")
            }

            command.contains("whatsapp") ||
            command.contains("व्हाट्सएप") -> {
                openWhatsApp()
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

    private fun openWhatsApp() {
        try {
            val intent = packageManager.getLaunchIntentForPackage("com.whatsapp")
                ?: packageManager.getLaunchIntentForPackage("com.whatsapp.w4b")

            if (intent != null) {
                speak("WhatsApp khol raha hoon!")
                startActivity(intent)
            } else {
                speak("WhatsApp phone mein install nahi hai.")
            }
            restartWake()
        } catch (e: Exception) {
            Log.e("JARVIS_WAKE", "WhatsApp launch failed", e)
            speak("WhatsApp nahi khul pa raha hai.")
            restartWake()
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

        if (requestCode == 100) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
                startDetector()
            } else {
                status.text = "Microphone permission required"
            }
        } else if (requestCode == 101) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED) {
                // Camera permission is optional; continue with contacts setup.
                if (checkSelfPermission(Manifest.permission.READ_CONTACTS)
                    != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(
                        arrayOf(Manifest.permission.READ_CONTACTS),
                        102
                    )
                } else {
                    startJarvisService()
                }
            } else {
                status.text = "Microphone permission required"
            }
        } else if (requestCode == 102) {
            // Contacts are optional; JARVIS can still run if access is denied.
            startJarvisService()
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
