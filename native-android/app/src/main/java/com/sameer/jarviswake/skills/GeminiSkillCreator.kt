package com.sameer.jarviswake.skills

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class GeminiSkillDraft(
    val name: String,
    val description: String,
    val speechText: String
)

class GeminiSkillCreator(private val context: Context) {

    fun generate(
        requirement: String,
        callback: (GeminiSkillDraft?, String?) -> Unit
    ) {
        Thread {
            var connection: HttpURLConnection? = null

            try {
                val apiKey = context
                    .getSharedPreferences("jarvis_settings", Context.MODE_PRIVATE)
                    .getString("gemini_api_key", "")
                    .orEmpty()

                if (apiKey.isBlank()) {
                    throw Exception("Gemini API key saved nahi hai.")
                }

                val prompt = """
                    Create one safe JARVIS skill based on this user request:
                    $requirement

                    Return ONLY a valid JSON object with exactly these keys:
                    {
                      "name": "short skill name",
                      "description": "short description",
                      "speechText": "what JARVIS should speak"
                    }

                    STRICT RULES:
                    - This skill is SPEAK ONLY.
                    - Never create code, commands, scripts or executable instructions.
                    - Never create phone calls, messages, app launches, URLs,
                      camera actions, torch actions or installation actions.
                    - Do not include any action other than speaking.
                    - Keep name under 50 characters.
                    - Keep description under 200 characters.
                    - Keep speechText under 500 characters.
                    - Return JSON only, without Markdown fences.
                """.trimIndent()

                val requestBody = JSONObject()
                    .put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put("text", prompt)
                                )
                            )
                        )
                    )
                    .put(
                        "generationConfig",
                        JSONObject()
                            .put("temperature", 0.2)
                            .put("maxOutputTokens", 400)
                    )

                connection = URL(
                    "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent?key=$apiKey"
                ).openConnection() as HttpURLConnection

                connection.requestMethod = "POST"
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.doOutput = true
                connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
                )

                connection.outputStream.use {
                    it.write(requestBody.toString().toByteArray(Charsets.UTF_8))
                }

                val responseCode = connection.responseCode
                val responseStream =
                    if (responseCode in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val responseText = responseStream.bufferedReader().use {
                    it.readText()
                }

                if (responseCode !in 200..299) {
                    throw Exception("Gemini API error. HTTP $responseCode")
                }

                val response = JSONObject(responseText)
                val generatedText = response
                    .getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()
                    .replace(Regex("^```(?:json)?\\s*", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("\\s*```$"), "")
                    .trim()

                val json = JSONObject(generatedText)

                val draft = GeminiSkillDraft(
                    name = json.getString("name").trim(),
                    description = json.getString("description").trim(),
                    speechText = json.getString("speechText").trim()
                )

                if (
                    draft.name.isBlank() ||
                    draft.name.length > 50 ||
                    draft.description.isBlank() ||
                    draft.description.length > 200 ||
                    draft.speechText.isBlank() ||
                    draft.speechText.length > 500
                ) {
                    throw Exception("Gemini ne invalid skill draft diya.")
                }

                android.os.Handler(context.mainLooper).post {
                    callback(draft, null)
                }

            } catch (error: Exception) {
                android.os.Handler(context.mainLooper).post {
                    callback(
                        null,
                        error.message ?: "Gemini se skill nahi ban paayi."
                    )
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }
}
