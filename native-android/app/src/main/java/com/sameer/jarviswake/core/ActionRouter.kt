package com.sameer.jarviswake.core

import java.util.Locale

/**
 * Routes explicit phone commands.
 * Ordinary questions and conversations are left for Gemini.
 */
object ActionRouter {

    data class Handlers(
        val weather: (String) -> Unit,
        val callContact: (String) -> Unit,
        val torch: (Boolean) -> Unit,
        val tellTime: () -> Unit,
        val tellDate: () -> Unit,
        val tellBattery: () -> Unit,
        val openWhatsApp: () -> Unit,
        val openYouTube: () -> Unit,
        val openInstagram: () -> Unit
    )

    fun dispatch(raw: String, handlers: Handlers): Boolean {
        val command = raw.trim().lowercase(Locale.ROOT)
        if (command.isBlank()) return false

        // Remove wake phrase before interpreting the actual command.
        val text = command.replace(
            Regex("^(?:hey\\s+)?jarvis[,:\\s]+"),
            ""
        ).trim()

        if (text.isBlank()) return false

        // TIME
        if (text.matches(
                Regex("^(?:time|time batao|tell me the time|what time is it|what's the time|kitne baje|abhi kitne baje|samay batao|समय बताओ|अभी कितने बजे हैं|कितने बजे हैं|टाइम बताओ)$")
            )
        ) {
            handlers.tellTime()
            return true
        }

        // DATE
        if (text.matches(
                Regex("^(?:date|date batao|today's date|what is the date|what's the date|aaj ki date|aaj ka din|tarikh batao|तारीख बताओ|आज की तारीख|आज कौन सा दिन है)$")
            )
        ) {
            handlers.tellDate()
            return true
        }

        // BATTERY
        if (text.matches(
                Regex("^(?:battery|battery status|battery kitni hai|battery percentage|check battery|बैटरी बताओ|बैटरी कितनी है|बैटरी चेक करो|चार्ज कितना है)$")
            )
        ) {
            handlers.tellBattery()
            return true
        }

        // APP LAUNCH: require an explicit launch/open verb.
        val appPatterns = listOf(
            Regex("^(?:open|launch|start|kholo|khol do|chalao)\\s+(?:the\\s+)?(whatsapp|व्हाट्सएप)$"),
            Regex("^(?:open|launch|start|kholo|khol do|chalao)\\s+(?:the\\s+)?(youtube|यूट्यूब)$"),
            Regex("^(?:open|launch|start|kholo|khol do|chalao)\\s+(?:the\\s+)?(instagram|इंस्टाग्राम)$"),
            Regex("^(whatsapp|व्हाट्सएप)\\s+(?:kholo|khol do|open karo)$"),
            Regex("^(youtube|यूट्यूब)\\s+(?:kholo|khol do|open karo)$"),
            Regex("^(instagram|इंस्टाग्राम)\\s+(?:kholo|khol do|open karo)$")
        )

        if (appPatterns[0].matches(text) ||
            appPatterns[3].matches(text)) {
            handlers.openWhatsApp()
            return true
        }

        if (appPatterns[1].matches(text) ||
            appPatterns[4].matches(text)) {
            handlers.openYouTube()
            return true
        }

        if (appPatterns[2].matches(text) ||
            appPatterns[5].matches(text)) {
            handlers.openInstagram()
            return true
        }

        // WEATHER: recognize weather requests, not general discussion.
        val weatherCity = Regex(
            "^(?:weather|mausam|मौसम)\\s+(?:in|of|mein|ka|ki|में|का|की)\\s+(.+)$"
        ).find(text)?.groupValues?.getOrNull(1)?.trim()

        val weatherRequest = text.matches(
            Regex("^(?:weather|weather today|weather now|current weather|mausam|mausam batao|mausam kaisa hai|aaj ka mausam|बारिश होगी क्या|बारिश होगी|मौसम बताओ|मौसम कैसा है|आज का मौसम)$")
        ) || weatherCity != null

        if (weatherRequest) {
            handlers.weather(weatherCity?.takeIf { it.isNotBlank() } ?: "Dombivli")
            return true
        }

        // Keep short confirmations for the service's pending-call handler.
        if (text in listOf(
                "call karo", "call kar do", "phone karo",
                "कॉल करो", "कॉल कर दो", "कॉल लगा दो"
            )
        ) return false

        // CALL: wake phrase has already been removed.
        val callName = Regex(
            "^(?:call|phone|dial|फोन लगाओ|कॉल करो|कॉल लगाओ)\\s+(.+)$"
        ).find(text)?.groupValues?.getOrNull(1)?.trim()

        if (callName != null) {
            if (callName.isNotBlank()) {
                handlers.callContact(callName)
                return true
            }
        }

        // TORCH: match complete commands only.
        val torchOff = setOf(
            "torch off", "turn off torch", "turn off the torch",
            "switch off torch", "flashlight off",
            "torch band karo", "torch band kar do",
            "flashlight band karo",
            "टॉर्च बंद करो", "टॉर्च बंद कर दो", "टॉर्च बुझा दो",
            "फ्लैशलाइट बंद करो", "फ्लैशलाइट बंद कर दो"
        )

        val torchOn = setOf(
            "torch on", "turn on torch", "turn on the torch",
            "switch on torch", "flashlight on",
            "torch chalu karo", "torch chalu kar do",
            "flashlight chalu karo",
            "टॉर्च चालू करो", "टॉर्च चालू कर दो", "टॉर्च जला दो",
            "फ्लैशलाइट चालू करो", "फ्लैशलाइट चालू कर दो"
        )

        when {
            text in torchOff -> {
                handlers.torch(false)
                return true
            }
            text in torchOn -> {
                handlers.torch(true)
                return true
            }
        }

        // Not a supported explicit command: let Gemini handle it.
        return false
    }
}
