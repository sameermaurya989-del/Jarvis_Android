package com.sameer.jarviswake

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.openwakeword.OpenWakeWord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.net.URLEncoder
import java.net.URL
import java.net.HttpURLConnection
import org.json.JSONObject
import org.json.JSONArray

class JarvisService : Service(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_START = "com.sameer.jarviswake.START"
        const val ACTION_STOP = "com.sameer.jarviswake.STOP"
        private const val CHANNEL_ID = "jarvis_mic_channel"
        private const val NOTIFICATION_ID = 101
    }

    private val handler = Handler(Looper.getMainLooper())
    private var detector: OpenWakeWord? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var elevenPlayer: MediaPlayer? = null
    private var speechInProgress = false
    private var pendingWakeRestart = false
    private var voiceReady = false
    private var waitingForCommand = false
    private var conversationMode = false
    private val conversationHistory = JSONArray()
    private var started = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e("JARVIS_WAKE", "Foreground start failed", e)
            stopSelf()
            return START_NOT_STICKY
        }

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Log.e("JARVIS_WAKE", "Microphone permission missing")
            stopSelf()
            return START_NOT_STICKY
        }

        acquireWakeLock()
        if (!started) {
            started = true
            if (voiceReady) {
                speak("JARVIS background listening mode mein hai.")
                handler.postDelayed({ startDetector() }, 1800)
            }
        }

        return START_NOT_STICKY
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            tts?.voices?.filter { it.locale.language == "hi" }?.forEach {
                android.util.Log.i(
                    "JARVIS_TTS",
                    "VOICE name=${it.name} locale=${it.locale} quality=${it.quality}"
                )
            }

            val language = tts?.setLanguage(Locale("hi", "IN"))
            voiceReady = language != TextToSpeech.LANG_MISSING_DATA &&
                language != TextToSpeech.LANG_NOT_SUPPORTED
            tts?.setSpeechRate(0.90f)
            tts?.setPitch(1.15f)

            if (started) {
                if (voiceReady) {
                    speak("JARVIS taiyar hai.")
                }
                handler.postDelayed({ startDetector() }, 1800)
            }
        }
    }

    private fun speak(message: String) {
        if (!voiceReady) return

        speechInProgress = true
        val apiKey = getSharedPreferences(
            "jarvis_settings", MODE_PRIVATE
        ).getString("elevenlabs_api_key", "")?.trim().orEmpty()

        if (apiKey.isBlank()) {
            speakShortAndroid(message)
            return
        }

        Thread {
            var connection: HttpURLConnection? = null
            var audioFile: java.io.File? = null
            try {
                val url = URL(
                    "https://api.elevenlabs.io/v1/text-to-speech/" +
                    "YYx6WrHzLbukbSCzywUG?output_format=mp3_44100_128"
                )
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 60000
                    doOutput = true
                    setRequestProperty("xi-api-key", apiKey)
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "audio/mpeg")
                }

                val payload = JSONObject().apply {
                    put("text", message)
                    put("model_id", "eleven_multilingual_v2")
                    put("voice_settings", JSONObject().apply {
                        put("stability", 0.45)
                        put("similarity_boost", 0.80)
                        put("style", 0.20)
                        put("use_speaker_boost", true)
                    })
                }

                connection.outputStream.use {
                    it.write(payload.toString().toByteArray(Charsets.UTF_8))
                }

                val code = connection.responseCode
                if (code !in 200..299) {
                    val error = connection.errorStream?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }.orEmpty()
                    Log.e("JARVIS_ELEVEN", "Short speech HTTP $code: $error")
                    throw IllegalStateException("ElevenLabs HTTP $code")
                }

                val audio = connection.inputStream.use { it.readBytes() }
                if (audio.isEmpty()) throw IllegalStateException("Empty audio")

                audioFile = java.io.File(
                    cacheDir, "jarvis_short_${System.currentTimeMillis()}.mp3"
                )
                audioFile.writeBytes(audio)
                val readyFile = audioFile

                handler.post {
                    try {
                        elevenPlayer?.release()
                        elevenPlayer = null

                        val player = MediaPlayer()
                        elevenPlayer = player

                        player.setOnPreparedListener { it.start() }
                        player.setOnCompletionListener {
                            it.release()
                            if (elevenPlayer === it) elevenPlayer = null
                            readyFile.delete()
                            finishShortSpeech()
                        }
                        player.setOnErrorListener { mp, what, extra ->
                            Log.e("JARVIS_ELEVEN", "Short playback error $what/$extra")
                            mp.release()
                            if (elevenPlayer === mp) elevenPlayer = null
                            readyFile.delete()
                            speakShortAndroid(message)
                            true
                        }

                        player.setDataSource(readyFile.absolutePath)
                        player.prepareAsync()
                    } catch (e: Exception) {
                        Log.e("JARVIS_ELEVEN", "Short player setup failed", e)
                        readyFile.delete()
                        speakShortAndroid(message)
                    }
                }
            } catch (e: Exception) {
                Log.e("JARVIS_ELEVEN", "Short speech request failed", e)
                audioFile?.delete()
                handler.post { speakShortAndroid(message) }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun speakShortAndroid(message: String) {
        if (!voiceReady || tts == null) {
            finishShortSpeech()
            return
        }

        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "JARVIS_SHORT") {
                        handler.post { finishShortSpeech() }
                    }
                }

                override fun onError(utteranceId: String?) {
                    if (utteranceId == "JARVIS_SHORT") {
                        handler.post { finishShortSpeech() }
                    }
                }
            }
        )
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "JARVIS_SHORT")
    }

    private fun finishShortSpeech() {
        speechInProgress = false
        if (pendingWakeRestart && started) {
            pendingWakeRestart = false
            restartWake()
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "JARVIS:WakeLock"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }
        Log.d("JARVIS_WAKE", "Wake lock acquired")
    }

    private fun startDetector() {
        if (speechInProgress) {
            handler.postDelayed({ startDetector() }, 300)
            return
        }
        if (waitingForCommand || detector != null) return

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return
        }

        try {
            detector?.stop()
            detector?.release()

            detector = OpenWakeWord.Builder(this)
                .setModel(OpenWakeWord.BuiltInModel.HEY_JARVIS)
                .setThreshold(0.1f)
                .build()

            detector?.start { score ->
                Log.d("JARVIS_WAKE", "Background wake score=$score")

                handler.post {
                    if (!waitingForCommand) {
                        waitingForCommand = true

                        detector?.stop()
                        detector?.release()
                        detector = null

                        speak("Ji Sameer, apna command boliye!")
                        handler.postDelayed({ startCommandListening() }, 1600)
                    }
                }
            }

            Log.d("JARVIS_WAKE", "Background detector started")
        } catch (e: Exception) {
            Log.e("JARVIS_WAKE", "Detector error", e)
            handler.postDelayed({ startDetector() }, 4000)
        }
    }

    private fun startCommandListening() {
        if (speechInProgress) {
            handler.postDelayed({ startCommandListening() }, 300)
            return
        }
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                speak("Speech recognition available nahi hai.")
                restartWake()
                return
            }

            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this)

            recognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    Log.d("JARVIS_WAKE", "Ready for command")
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    Log.e("JARVIS_WAKE", "Speech error=$error")
                    conversationMode = false
                    speak("Dobara boliye Sameer.")
                    restartWake()
                }

                override fun onResults(results: Bundle?) {
                    val commands = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )
                    val command = commands?.firstOrNull()

                    if (command.isNullOrBlank()) {
                        conversationMode = false
                        speak("Command samajh nahi aaya.")
                        restartWake()
                    } else {
                        Log.d("JARVIS_WAKE", "Command=$command")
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
            Log.e("JARVIS_WAKE", "Recognition start failed", e)
            restartWake()
        }
    }

    private fun executeCommand(raw: String) {
        conversationMode = false
        val command = raw.lowercase(Locale.ROOT)

        when {
            command.contains("time") || command.contains("समय") ||
            command.contains("टाइम") || command.contains("kitne baje") ||
            command.contains("कितने बजे") || command.contains("samay") -> {
                val time = SimpleDateFormat(
                    "hh:mm a", Locale("hi", "IN")
                ).format(Date())
                speak("Abhi samay hai $time")
                restartWake()
            }

            command.contains("date") || command.contains("तारीख") ||
            command.contains("tarikh") || command.contains("आज कौन सा दिन") -> {
                val date = SimpleDateFormat(
                    "EEEE, dd MMMM yyyy", Locale("hi", "IN")
                ).format(Date())
                speak("Aaj $date hai")
                restartWake()
            }

            command.contains("battery") || command.contains("charging") ||
            command.contains("बैटरी") || command.contains("चार्ज") -> {
                val battery = getSystemService(BATTERY_SERVICE) as BatteryManager
                val level = battery.getIntProperty(
                    BatteryManager.BATTERY_PROPERTY_CAPACITY
                )
                val info = registerReceiver(
                    null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)
                )
                val state = info?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = state == BatteryManager.BATTERY_STATUS_CHARGING ||
                    state == BatteryManager.BATTERY_STATUS_FULL

                speak("Battery $level percent hai. " +
                    if (charging) "Phone charging par hai."
                    else "Phone charging par nahi hai.")
                restartWake()
            }

            command.contains("whatsapp") || command.contains("व्हाट्सएप") -> {
                launchPackage("com.whatsapp", "com.whatsapp.w4b", "WhatsApp")
            }

            command.contains("youtube") || command.contains("यूट्यूब") -> {
                openWebsite("https://www.youtube.com", "YouTube")
            }

            command.contains("instagram") || command.contains("इंस्टाग्राम") -> {
                launchPackage("com.instagram.android", null, "Instagram")
            }

            command.contains("hello") || command.contains("हेलो") -> {
                speak("Hello Sameer, main tumhara JARVIS hoon!")
                restartWake()
            }

            command.contains("band ho jao") || command.contains("close jarvis") -> {
                speak("Alvida Sameer!")
                handler.postDelayed({ stopSelf() }, 1200)
            }

            else -> {
                askGemini(command)
            }
        }
    }


    private fun askGemini(question: String) {
        val apiKey = getSharedPreferences(
            "jarvis_settings",
            MODE_PRIVATE
        ).getString("gemini_api_key", "")?.trim().orEmpty()

        if (apiKey.isEmpty()) {
            speak("Sameer, pehle app mein Gemini API key save kijiye.")
            restartWake()
            return
        }

        Thread {
            var connection: HttpURLConnection? = null
            try {
                val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
                val url = URL(
                    "https://generativelanguage.googleapis.com/v1beta/" +
                    "models/gemini-flash-lite-latest:generateContent?key=$encodedKey"
                )

                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 30000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }

                val prompt = """
                    Tum Sameer ke personal Hindi/Hinglish voice assistant JARVIS ho.
                    Sawaal ka seedha, sahi aur aasaan Hindi ya Hinglish mein jawab do.
                    Jawab bolkar sunaya jayega, isliye unnecessary formatting mat do.
                    User ka sawaal: $question
                """.trimIndent()

                val payload = JSONObject().apply {
                    val requestContents = JSONArray(conversationHistory.toString())
                    requestContents.put(JSONObject().apply {
                        put("role", "user")
                        put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    })
                    put("contents", requestContents)
                    put(
                        "generationConfig",
                        JSONObject().apply {
                            put("temperature", 0.7)
                            put("maxOutputTokens", 512)
                        }
                    )
                }

                connection.outputStream.use {
                    it.write(payload.toString().toByteArray(Charsets.UTF_8))
                }

                val code = connection.responseCode
                val stream = if (code in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val body = stream?.use {
                    it.readBytes().toString(Charsets.UTF_8)
                }.orEmpty()

                if (code !in 200..299) {
                    Log.e("JARVIS_GEMINI", "Gemini HTTP error: $code")
                    throw IllegalStateException("Gemini request failed: HTTP $code")
                }

                val json = JSONObject(body)
                val answer = json
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()

                if (answer.isBlank()) {
                    throw IllegalStateException("Empty Gemini response")
                }

                handler.post {
                    conversationHistory.put(JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(JSONObject().put("text", question)))
                    })
                    conversationHistory.put(JSONObject().apply {
                        put("role", "model")
                        put("parts", JSONArray().put(JSONObject().put("text", answer)))
                    })
                    while (conversationHistory.length() > 12) {
                        conversationHistory.remove(0)
                    }
                    speakGeminiAnswer(answer)
                }

            } catch (e: Exception) {
                Log.e("JARVIS_GEMINI", "Gemini request failed", e)
                handler.post {
                    speak("Maaf kijiye Sameer, Gemini se jawab nahi mil paya.")
                    restartWake()
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }


    private fun speakGeminiAnswer(answer: String) {
        conversationMode = true
        val apiKey = getSharedPreferences(
            "jarvis_settings", MODE_PRIVATE
        ).getString("elevenlabs_api_key", "")?.trim().orEmpty()

        if (apiKey.isBlank()) {
            speakGeminiAnswerAndroid(answer)
            return
        }

        Thread {
            var connection: HttpURLConnection? = null
            var audioFile: java.io.File? = null
            try {
                val url = URL(
                    "https://api.elevenlabs.io/v1/text-to-speech/" +
                    "YYx6WrHzLbukbSCzywUG?output_format=mp3_44100_128"
                )
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 20000
                    readTimeout = 60000
                    doOutput = true
                    setRequestProperty("xi-api-key", apiKey)
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "audio/mpeg")
                }

                val payload = JSONObject().apply {
                    put("text", answer)
                    put("model_id", "eleven_multilingual_v2")
                    put("voice_settings", JSONObject().apply {
                        put("stability", 0.45)
                        put("similarity_boost", 0.80)
                        put("style", 0.20)
                        put("use_speaker_boost", true)
                    })
                }
                connection.outputStream.use {
                    it.write(payload.toString().toByteArray(Charsets.UTF_8))
                }

                val code = connection.responseCode
                if (code !in 200..299) {
                    val error = connection.errorStream?.use {
                        it.readBytes().toString(Charsets.UTF_8)
                    }.orEmpty()
                    Log.e("JARVIS_ELEVEN", "HTTP $code: $error")
                    throw IllegalStateException("ElevenLabs HTTP $code")
                }

                val audio = connection.inputStream.use { it.readBytes() }
                if (audio.isEmpty()) throw IllegalStateException("Empty audio")

                audioFile = java.io.File(
                    cacheDir, "jarvis_voice_${System.currentTimeMillis()}.mp3"
                )
                audioFile.writeBytes(audio)
                val readyFile = audioFile

                handler.post {
                    try {
                        elevenPlayer?.release()
                        elevenPlayer = null
                        val player = MediaPlayer()
                        elevenPlayer = player

                        player.setOnPreparedListener { it.start() }
                        player.setOnCompletionListener {
                            it.release()
                            if (elevenPlayer === it) elevenPlayer = null
                            readyFile.delete()
                            handler.postDelayed({
                                if (conversationMode && started) startCommandListening()
                            }, 700)
                        }
                        player.setOnErrorListener { mp, what, extra ->
                            Log.e("JARVIS_ELEVEN", "Playback error $what/$extra")
                            mp.release()
                            if (elevenPlayer === mp) elevenPlayer = null
                            readyFile.delete()
                            speakGeminiAnswerAndroid(answer)
                            true
                        }
                        player.setDataSource(readyFile.absolutePath)
                        player.prepareAsync()
                    } catch (e: Exception) {
                        Log.e("JARVIS_ELEVEN", "Player setup failed", e)
                        readyFile.delete()
                        speakGeminiAnswerAndroid(answer)
                    }
                }
            } catch (e: Exception) {
                Log.e("JARVIS_ELEVEN", "Request failed", e)
                audioFile?.delete()
                handler.post { speakGeminiAnswerAndroid(answer) }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun speakGeminiAnswerAndroid(answer: String) {
        if (!voiceReady || tts == null) {
            speak(answer)
            handler.postDelayed({
                if (conversationMode && started) startCommandListening()
            }, 1200)
            return
        }

        tts?.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "JARVIS_GEMINI") {
                        handler.postDelayed({
                            if (conversationMode && started) startCommandListening()
                        }, 700)
                    }
                }
                override fun onError(utteranceId: String?) {
                    if (utteranceId == "JARVIS_GEMINI") {
                        handler.post {
                            conversationMode = false
                            restartWake()
                        }
                    }
                }
            }
        )
        tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "JARVIS_GEMINI")
    }

    private fun launchPackage(
        primary: String,
        alternate: String?,
        name: String
    ) {
        try {
            val intent = packageManager.getLaunchIntentForPackage(primary)
                ?: alternate?.let {
                    packageManager.getLaunchIntentForPackage(it)
                }

            if (intent == null) {
                speak("$name phone mein install nahi hai.")
                restartWake()
                return
            }

            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            speak("$name khol raha hoon!")
            startActivity(intent)
            restartWake()
        } catch (e: Exception) {
            Log.e("JARVIS_WAKE", "$name launch failed", e)
            speak("$name abhi nahi khul pa raha hai.")
            restartWake()
        }
    }

    private fun openWebsite(url: String, name: String) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            speak("$name khol raha hoon!")
            startActivity(intent)
            restartWake()
        } catch (e: Exception) {
            Log.e("JARVIS_WAKE", "Website launch failed", e)
            speak("$name nahi khul pa raha hai.")
            restartWake()
        }
    }

    private fun restartWake() {
        if (speechInProgress) {
            pendingWakeRestart = true
            return
        }

        handler.removeCallbacksAndMessages(null)

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        detector?.stop()
        detector?.release()
        detector = null

        handler.postDelayed({
            waitingForCommand = false
            startDetector()
        }, 2500)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "JARVIS microphone service",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    private fun buildNotification(): android.app.Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("JARVIS is listening")
            .setContentText("Wake word detection is active")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)

        detector?.stop()
        detector?.release()
        detector = null

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        elevenPlayer?.release()
        elevenPlayer = null
        tts?.stop()
        tts?.shutdown()
        tts = null

        started = false
        if (wakeLock?.isHeld == true) wakeLock?.release()
        wakeLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
