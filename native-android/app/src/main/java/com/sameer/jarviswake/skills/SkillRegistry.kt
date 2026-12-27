package com.sameer.jarviswake.skills

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import com.sameer.jarviswake.security.SkillValidator
import com.sameer.jarviswake.security.SkillValidationResult

class SkillRegistry(context: Context) {

    private val prefs = context.getSharedPreferences(
        "jarvis_skill_registry",
        Context.MODE_PRIVATE
    )

    companion object {
        private const val REGISTRY_KEY = "skills_v1"
    }

    @Synchronized
    fun saveDraft(skill: SkillDefinition): SkillValidationResult {
        val validation = SkillValidator.validate(skill)
        if (!validation.valid) return validation

        val skills = readSkills()

        if (skills.has(skill.id)) {
            return SkillValidationResult(
                false,
                listOf("Skill ID already exists")
            )
        }

        skills.put(skill.id, toJson(skill))

        val saved = prefs.edit()
            .putString(REGISTRY_KEY, skills.toString())
            .commit()

        return if (saved) {
            SkillValidationResult(true, emptyList())
        } else {
            SkillValidationResult(false, listOf("Could not save skill"))
        }
    }

    @Synchronized
    fun getAll(): List<SkillDefinition> {
        val skills = readSkills()
        val result = mutableListOf<SkillDefinition>()

        val keys = skills.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            runCatching {
                result.add(fromJson(skills.getJSONObject(key)))
            }
        }

        return result
    }

    @Synchronized
    fun getById(id: String): SkillDefinition? {
        return runCatching {
            val json = readSkills().optJSONObject(id) ?: return null
            fromJson(json)
        }.getOrNull()
    }

    @Synchronized
    fun deleteDraft(id: String): Boolean {
        val skills = readSkills()
        if (!skills.has(id)) return false

        skills.remove(id)

        return prefs.edit()
            .putString(REGISTRY_KEY, skills.toString())
            .commit()
    }

    private fun readSkills(): JSONObject {
        val raw = prefs.getString(REGISTRY_KEY, "{}") ?: "{}"

        return runCatching {
            JSONObject(raw)
        }.getOrElse {
            JSONObject()
        }
    }

    private fun toJson(skill: SkillDefinition): JSONObject {
        val steps = JSONArray()

        skill.steps.forEach { step ->
            val args = JSONObject()
            step.arguments.forEach { (key, value) ->
                args.put(key, value)
            }

            steps.put(JSONObject().apply {
                put("action", step.action.name)
                put("arguments", args)
            })
        }

        return JSONObject().apply {
            put("id", skill.id)
            put("name", skill.name)
            put("description", skill.description)
            put("createdAt", skill.createdAt)
            put("steps", steps)
        }
    }

    private fun fromJson(json: JSONObject): SkillDefinition {
        val stepsJson = json.getJSONArray("steps")
        val steps = mutableListOf<SkillStep>()

        for (i in 0 until stepsJson.length()) {
            val item = stepsJson.getJSONObject(i)
            val action = SkillAction.valueOf(item.getString("action"))
            val argsJson = item.getJSONObject("arguments")
            val args = mutableMapOf<String, String>()

            val keys = argsJson.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                args[key] = argsJson.getString(key)
            }

            steps.add(SkillStep(action, args))
        }

        return SkillDefinition(
            id = json.getString("id"),
            name = json.getString("name"),
            description = json.getString("description"),
            steps = steps,
            createdAt = json.getLong("createdAt")
        )
    }
}
