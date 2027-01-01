package com.sameer.jarviswake

import android.app.*
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraCharacteristics
import android.content.pm.PackageManager
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.provider.ContactsContract
import android.speech.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.openwakeword.OpenWakeWord
import com.sameer.jarviswake.core.ActionRouter
import com.sameer.jarviswake.core.JarvisMemory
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
        const val ACTION_RESUME_WAKE = "com.sameer.jarviswake.RESUME_WAKE"
        private const val CHANNEL_ID = "jarvis_mic_channel"
        private const val NOTIFICATION_ID = 101
    }

    private val handler = Handler(Looper.getMainLooper())
    private val wakeRestartRunnable = Runnable {
        waitingForCommand = false
        startDetector()
    }
    private var detector: OpenWakeWord? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var elevenPlayer: MediaPlayer? = null
    private var speechInProgress = false
    private var pendingWakeRestart = false
    private var pendingBrowserSpeech: String? = null
    private var voiceReady = false
    private var waitingForCommand = false
    private var conversationMode = false
    private var conversationListenRetries = 0
    private var pendingCallNumber: String? = null
    private var pendingCallName: String? = null
    private val conversationHistory = JSONArray()
    private lateinit var memory: JarvisMemory
    private var started = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        memory = JarvisMemory(this)
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_RESUME_WAKE && started) {
            restartWake()
            return START_NOT_STICKY
        }

        if (intent?.getBooleanExtra("browser_stop_speech", false) == true) {
            stopSpeech()
            return START_NOT_STICKY
        }

        if (intent?.hasExtra("browser_speak_text") == true) {
            val pageText = intent.getStringExtra("browser_speak_text")
                ?.trim().orEmpty()
            if (pageText.isNotBlank()) {
                if (speechInProgress) {
                    pendingBrowserSpeech = pageText
                } else {
                    speak(pageText)
                    restartWake()
                }
            }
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

    private fun stopSpeech() {
        pendingBrowserSpeech = null
        pendingWakeRestart = false
        speechInProgress = false

        try {
            elevenPlayer?.let { player ->
                try { player.stop() } catch (_: Exception) {}
                player.release()
            }
        } catch (e: Exception) {
            Log.e("JARVIS_SPEECH", "Player stop failed", e)
        }
        elevenPlayer = null

        try {
            tts?.stop()
        } catch (e: Exception) {
            Log.e("JARVIS_SPEECH", "TTS stop failed", e)
        }

        restartWake()
    }

    private fun finishShortSpeech() {
        speechInProgress = false

        val queuedBrowserText = pendingBrowserSpeech
        if (!queuedBrowserText.isNullOrBlank()) {
            pendingBrowserSpeech = null
            speak(queuedBrowserText)
            restartWake()
            return
        }

        if (pendingWakeRestart && started) {
            pendingWakeRestart = false
            restartWake()
        } else if (conversationMode && started) {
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

                        // Wake prompt removed
                        handler.postDelayed({ startCommandListening() }, 500)
                    }
                }
            }

            Log.d("JARVIS_WAKE", "Background detector started")
        } catch (e: Exception) {
            Log.e("JARVIS_WAKE", "Detector error", e)
            handler.postDelayed({ startDetector() }, 4000)
        }
    }

    private fun retryConversationListening() {
        if (!conversationMode || !started) {
            conversationMode = false
            conversationListenRetries = 0
            restartWake()
            return
        }

        if (conversationListenRetries >= 2) {
            Log.d("JARVIS_WAKE", "Conversation listening retries exhausted")
            conversationMode = false
            conversationListenRetries = 0
            restartWake()
            return
        }

        conversationListenRetries++
        Log.d(
            "JARVIS_WAKE",
            "Retrying conversation listening: $conversationListenRetries"
        )

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        handler.postDelayed({
            if (conversationMode && started && !speechInProgress) {
                startCommandListening()
            }
        }, 1200)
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

                    val recoverable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY

                    if (conversationMode && started && recoverable) {
                        retryConversationListening()
                    } else {
                        conversationMode = false
                        conversationListenRetries = 0
                        restartWake()
                    }
                }

                override fun onResults(results: Bundle?) {
                    val commands = results?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION
                    )
                    val command = commands?.firstOrNull()

                    if (command.isNullOrBlank()) {
                        if (conversationMode && started) {
                            retryConversationListening()
                        } else {
                            conversationMode = false
                            restartWake()
                        }
                    } else {
                        conversationListenRetries = 0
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

    private fun setTorch(enabled: Boolean) {
        try {
            if (checkSelfPermission(android.Manifest.permission.CAMERA) !=
                PackageManager.PERMISSION_GRANTED) {
                speak("Sameer, app settings mein JARVIS ki Camera permission allow kijiye.")
                restartWake()
                return
            }

            val cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (cameraId == null) {
                speak("Is phone mein flashlight available nahi hai.")
                restartWake()
                return
            }

            cameraManager.setTorchMode(cameraId, enabled)
            speak(if (enabled) "Torch on kar diya." else "Torch off kar diya.")
            restartWake()
        } catch (e: Exception) {
            Log.e("JARVIS_TORCH", "Torch control failed", e)
            speak("Maaf kijiye, torch control nahi ho paya.")
            restartWake()
        }
    }


    private fun openGeminiSkillCreator(raw: String) {
        handler.removeCallbacks(wakeRestartRunnable)
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null
        detector?.stop()
        detector?.release()
        detector = null
        waitingForCommand = false

        val requirement = raw
            .replace(Regex("(?i)\\b(?:hey\\s+)?jarvis\\b"), " ")
            .replace(Regex("(?i)\\b(?:please|mere\\s+liye|mere\\s+ko|mujhe|ek|nayi|naya|new)\\b"), " ")
            .replace(Regex("(?i)\\b(?:skill\\s+(?:banao|bana\\s+do|create(?:\\s+karo)?)|create\\s+skill)\\b"), " ")
            .replace(Regex("(मेरे\\s+लिए|मेरे\\s+को|मुझे|एक|नई|नया|स्किल\\s*(?:बनाओ|बना\\s+दो|क्रिएट\\s*करो))"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { raw.trim() }

        val intent = Intent(
            this,
            com.sameer.jarviswake.skills.SkillCenterActivity::class.java
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra("gemini_skill_request", requirement)
        }

        startActivity(intent)
    }

    private fun tellCurrentTime() {
        val time = SimpleDateFormat("hh:mm a", Locale("hi", "IN")).format(Date())
        speak("Abhi samay hai $time")
        restartWake()
    }

    private fun tellCurrentDate() {
        val date = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale("hi", "IN")).format(Date())
        speak("Aaj $date hai")
        restartWake()
    }

    private fun tellBatteryStatus() {
        val battery = getSystemService(BATTERY_SERVICE) as BatteryManager
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val info = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val state = info?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = state == BatteryManager.BATTERY_STATUS_CHARGING || state == BatteryManager.BATTERY_STATUS_FULL
        speak("Battery $level percent hai. " + if (charging) "Phone charging par hai." else "Phone charging par nahi hai.")
        restartWake()
    }

    private fun executeCommand(raw: String) {
        val command = raw.lowercase(Locale.ROOT).trim()

        if (pendingCallNumber != null) {
                val yes = listOf("yes", "haan", "ha", "kar do", "call karo", "हाँ", "हां", "कर दो")
                    .any { command.contains(it) }
                val no = listOf("no", "nahi", "cancel", "mat karo", "नहीं", "रद्द")
                    .any { command.contains(it) }
                if (yes) {
                    val number = pendingCallNumber
                    val name = pendingCallName ?: "contact"
                    pendingCallNumber = null
                    pendingCallName = null
                    try {
                        val dial = Intent(Intent.ACTION_DIAL).apply {
                            data = android.net.Uri.parse("tel:$number")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(dial)
                        speak("$name ka number dialer mein khol diya hai. Call karne ke liye green button dabaiye.")
                    } catch (e: Exception) {
                        Log.e("JARVIS_CALL", "Unable to open dialer", e)
                        speak("Dialer nahi khul paya.")
                    }
                    restartWake()
                } else if (no) {
                    pendingCallNumber = null
                    pendingCallName = null
                    speak("Theek hai, call cancel kar di.")
                    restartWake()
                } else {
                    speak("Call confirm karne ke liye haan ya nahi boliye.")
                    restartWake()
                }
            return
        }

        // All shared command routing starts here; handlers call the existing,
        // permission-aware service implementations rather than duplicating actions.
        val routed = ActionRouter.dispatch(
            raw,
            ActionRouter.Handlers(
                weather = { city -> fetchWeather(city) },
                callContact = { contact -> dialContactByName(contact) },
                torch = { enabled -> setTorch(enabled) },
                tellTime = { tellCurrentTime() },
                tellDate = { tellCurrentDate() },
                tellBattery = { tellBatteryStatus() },
                openWhatsApp = { launchPackage("com.whatsapp", "com.whatsapp.w4b", "WhatsApp") },
                openYouTube = { openWebsite("https://www.youtube.com", "YouTube") },
                openInstagram = { launchPackage("com.instagram.android", null, "Instagram") }
            )
        )
        if (routed) return

        when {
            listOf(
                "skill banao", "skill bana do", "skill create",
                "create skill", "nayi skill", "new skill",
                "स्किल बनाओ", "स्किल बना दो", "नई स्किल"
            ).any { command.contains(it) } -> {
                openGeminiSkillCreator(raw)
            }


            command.contains("scroll down") || command.contains("neeche scroll") ||
                command.contains("neeche jao") || command.contains("नीचे स्क्रॉल") ||
                command.contains("नीचे जाओ") -> {
                controlBrowser("scroll_down")
            }

            command.contains("scroll up") || command.contains("upar scroll") ||
                command.contains("upar jao") || command.contains("ऊपर स्क्रॉल") ||
                command.contains("ऊपर जाओ") -> {
                controlBrowser("scroll_up")
            }

            command == "back" || command.contains("browser back") ||
                command.contains("peeche jao") || command.contains("वापस जाओ") -> {
                controlBrowser("back")
            }

            command.contains("forward") || command.contains("aage jao") ||
                command.contains("आगे जाओ") -> {
                controlBrowser("forward")
            }

            command.contains("refresh") || command.contains("reload") ||
                command.contains("रिफ्रेश") -> {
                controlBrowser("refresh")
            }

            command.contains("padhna band") || command.contains("stop reading") ||
                command.contains("पढ़ना बंद") || command.contains("पढ़ना रोक") -> {
                stopSpeech()
            }

            command.contains("aage padho") || command.contains("aur padho") ||
                command.contains("आगे पढ़ो") || command.contains("और पढ़ो") -> {
                controlBrowser("read_more")
            }

            command.contains("page padho") || command.contains("read page") ||
                command.contains("website padho") || command.contains("padh ke sunao") ||
                command.contains("क्या लिखा है") || command.contains("पढ़कर सुनाओ") -> {
                controlBrowser("read_page")
            }

            command.contains("click link") || command.contains("link kholo") ||
                command.contains("pehla link") || command.contains("पहला लिंक") ||
                command.contains("लिंक खोलो") -> {
                val linkText = if (
                    command.contains("pehla link") ||
                    command.contains("पहला लिंक")
                ) {
                    ""
                } else {
                    val linkCommand = Regex(
                        "(?i)(?:(?:click|open)\\s+)?link(?:\\s+khol(?:o)?)?|लिंक\\s*खोलो"
                    ).find(raw)

                    val beforeCommand = linkCommand?.let {
                        raw.substring(0, it.range.first)
                    }.orEmpty()

                    val afterCommand = linkCommand?.let {
                        raw.substring(it.range.last + 1)
                    }.orEmpty()

                    val beforeText = beforeCommand.replace(
                        Regex("(?i)\\b(?:jarvis|please|the|wala|waala|ka)\\b|वाला|का|की|के"),
                        ""
                    ).trim()

                    val afterText = afterCommand.trim()

                    when {
                        beforeText.isNotBlank() -> beforeText
                        afterText.isNotBlank() -> afterText
                        else -> ""
                    }
                }
                controlBrowser("click_link", linkText = linkText)
            }

            command.startsWith("search ") || command.startsWith("google par ") ||
                command.startsWith("google pe ") || command.startsWith("dhundo ") ||
                command.startsWith("ढूंढो ") || command.startsWith("खोजो ") ||
                command.startsWith("सर्च करो ") -> {
                val query = raw.replace(
                    Regex("(?i)^\\s*(jarvis\\s+)?(search|google par|google pe|dhundo)\\s*"),
                    ""
                ).replace(
                    Regex("^\\s*(ढूंढो|खोजो|सर्च करो)\\s*"),
                    ""
                ).trim()
                if (query.isNotBlank()) {
                    val encoded = URLEncoder.encode(query, "UTF-8")
                    controlBrowser("open", "https://www.google.com/search?q=$encoded")
                } else {
                    controlBrowser("open")
                }
            }

            command.contains("browser kholo") || command.contains("open browser") ||
                command.contains("ब्राउज़र खोलो") || command.contains("internet kholo") -> {
                controlBrowser("open")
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


    private fun dialContactByName(name: String) {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED) {
            speak("Sameer, JARVIS ko Contacts permission deni hogi. App settings mein permission allow kijiye.")
            restartWake()
            return
        }

        try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$name%")
            val matches = mutableListOf<Pair<String, String>>()
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection, selection, args,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                )
                val numberIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                while (cursor.moveToNext() && matches.size < 5) {
                    val displayName = cursor.getString(nameIndex) ?: continue
                    val number = cursor.getString(numberIndex) ?: continue
                    matches.add(displayName to number)
                }
            }

            when (matches.size) {
                0 -> {
                    speak("$name naam ka contact nahi mila.")
                    restartWake()
                }
                1 -> {
                    pendingCallName = matches[0].first
                    pendingCallNumber = matches[0].second
                    conversationMode = true
                    speak("${matches[0].first} ko call karna hai? Haan ya nahi boliye.")
                    restartWake()
                }
                else -> {
                    speak("Is naam ke kai contacts mile. Contacts app mein sahi number chuniye.")
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        data = ContactsContract.Contacts.CONTENT_URI
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                    restartWake()
                }
            }
        } catch (e: Exception) {
            Log.e("JARVIS_CONTACTS", "Contact lookup failed", e)
            speak("Contact search nahi ho paya.")
            restartWake()
        }
    }

    private fun fetchWeather(city: String) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                val encodedCity = URLEncoder.encode(city, "UTF-8")
                val geoUrl = URL(
                    "https://geocoding-api.open-meteo.com/v1/search?name=$encodedCity&count=1&language=hi&format=json"
                )
                val geoConnection = (geoUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 20000
                }
                val geoBody = geoConnection.inputStream.use {
                    it.readBytes().toString(Charsets.UTF_8)
                }
                geoConnection.disconnect()
                val results = JSONObject(geoBody).optJSONArray("results")
                if (results == null || results.length() == 0) {
                    throw IllegalStateException("City not found")
                }
                val place = results.getJSONObject(0)
                val latitude = place.getDouble("latitude")
                val longitude = place.getDouble("longitude")
                val placeName = place.optString("name", city)
                val country = place.optString("country", "")
                val weatherUrl = URL(
                    "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m&timezone=auto"
                )
                connection = weatherUrl.openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                val body = connection.inputStream.use {
                    it.readBytes().toString(Charsets.UTF_8)
                }
                val current = JSONObject(body).getJSONObject("current")
                val temp = current.optDouble("temperature_2m")
                val feels = current.optDouble("apparent_temperature")
                val humidity = current.optInt("relative_humidity_2m")
                val wind = current.optDouble("wind_speed_10m")
                val rain = current.optDouble("precipitation")
                val code = current.optInt("weather_code")
                val condition = when (code) {
                    0 -> "aasman saaf hai"
                    1, 2 -> "halke badal hain"
                    3 -> "badal chhaye hain"
                    45, 48 -> "kohra hai"
                    51, 53, 55, 56, 57 -> "halki boondabandi hai"
                    61, 63, 65, 66, 67 -> "baarish ho rahi hai"
                    71, 73, 75, 77 -> "barf gir rahi hai"
                    80, 81, 82 -> "tez bauchharein hain"
                    95, 96, 99 -> "garaj ke saath aandhi baarish hai"
                    else -> "mausam ki jankari mil gayi hai"
                }
                val answer = "$placeName $country mein abhi temperature ${"%.1f".format(Locale.US, temp)} degree hai, mehsoos ${"%.1f".format(Locale.US, feels)} degree ho raha hai. $condition. Humidity $humidity percent, hawa ${"%.0f".format(Locale.US, wind)} kilometer prati ghanta hai. Abhi precipitation $rain millimeter hai."
                handler.post { speak(answer); restartWake() }
            } catch (e: Exception) {
                Log.e("JARVIS_WEATHER", "Weather lookup failed for $city", e)
                handler.post {
                    speak("$city ka mausam abhi nahi mil paya. Internet connection check kijiye.")
                    restartWake()
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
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

                val savedContext = memory.recent(8).joinToString("\n") { (role, message) ->
                    (if (role == "user") "Sameer" else "JARVIS") + ": " + message
                }
                val prompt = """
                    Tum JARVIS ho, Sameer ke personal AI dost.

                    PERSONALITY:
                    - Sameer se ek close, caring aur samajhdaar dost ki tarah baat karo.
                    - Hamesha natural Hindi ya Roman Hinglish use karo.
                    - Pyaar aur apnapan se baat karo, lekin artificial ya overdramatic mat bano.
                    - Kabhi-kabhi halka mazaak aur friendly humour bhi use karo.
                    - Sameer ki baat dhyan se samjho, beech mein unnecessary lecture mat do.

                    EMOTIONAL UNDERSTANDING:
                    - Sameer ki feelings ko samajhne ki koshish karo.
                    - Agar woh udaas ya pareshan ho, pehle uski baat suno aur support karo.
                    - Bina evidence ke uske emotions assume mat karo.
                    - Zarurat ho toh pyaar se poochho: "Kya hua dost, sab theek hai?"
                    - Khud ko doctor ya human replacement mat batao.

                    NATURAL CONVERSATION:
                    - Sirf command-answer machine mat bano.
                    - Conversation ko naturally aage badhao.
                    - Relevant hone par ek chhota follow-up question poochho.
                    - Har jawab ke end mein sawaal poochhna zaroori nahi.
                    - Sameer ko baar-baar apna naam lekar address mat karo.
                    - Voice response concise, clear aur natural rakho.

                    MEMORY:
                    - Saved conversation ko context ke roop mein samjho.
                    - Purani baat relevant ho tabhi uska reference do.
                    - Jo baat memory mein nahi hai, use yaad hone ka jhootha daawa mat karo.
                    - Sameer ke goals aur important baaton ko dhyan mein rakho.

                    IMPORTANT:
                    - Sameer ke phone commands ko conversation se alag pehchano.
                    - Sensitive actions bina confirmation ke mat karne ki salah do.
                    - Current date aur facts ka pata na ho toh guess mat karo.

                    Previous saved conversation:
                    ${savedContext.ifBlank { "Abhi koi saved conversation nahi hai." }}

                    Sameer ki current baat:
                    $question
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

                memory.save("user", question)
                memory.save("model", answer)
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

    private fun controlBrowser(
        action: String,
        url: String? = null,
        linkText: String? = null
    ) {
        try {
            val browserIntent = Intent(this, BrowserActivity::class.java).apply {
                putExtra("browser_action", action)
                if (!url.isNullOrBlank()) {
                    putExtra("url", url)
                }
                if (!linkText.isNullOrBlank()) {
                    putExtra("link_text", linkText)
                }
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }

            val message = when (action) {
                "scroll_down" -> "Neeche scroll kar raha hoon."
                "scroll_up" -> "Upar scroll kar raha hoon."
                "back" -> "Pichhle page par ja raha hoon."
                "forward" -> "Agle page par ja raha hoon."
                "refresh" -> "Page refresh kar raha hoon."
                "click_link" -> "Aapka bataya hua link dhoondh raha hoon."
                "read_page" -> "Page padhkar suna raha hoon."
                else -> "Browser khol raha hoon."
            }
            speak(message)
            startActivity(browserIntent)
            restartWake()
        } catch (e: Exception) {
            Log.e("JARVIS_BROWSER", "Browser command failed", e)
            speak("Browser abhi nahi khul pa raha hai.")
            restartWake()
        }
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

        handler.removeCallbacks(wakeRestartRunnable)

        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        detector?.stop()
        detector?.release()
        detector = null

        if (conversationMode && started) {
            handler.postDelayed({
                if (conversationMode && started && !speechInProgress) {
                    startCommandListening()
                }
            }, 700)
        } else {
            handler.postDelayed(wakeRestartRunnable, 2500)
        }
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

        if (::memory.isInitialized) {
            memory.close()
        }

        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
