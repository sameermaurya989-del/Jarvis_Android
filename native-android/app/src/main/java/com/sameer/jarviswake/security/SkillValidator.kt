package com.sameer.jarviswake.security

import com.sameer.jarviswake.skills.SkillAction
import com.sameer.jarviswake.skills.SkillDefinition
import java.net.URI

data class SkillValidationResult(
    val valid: Boolean,
    val errors: List<String>
)

object SkillValidator {

    private const val MAX_STEPS = 10
    private const val MAX_TEXT_LENGTH = 500

    private val allowedPackages = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.instagram.android",
        "com.google.android.youtube",
        "com.android.chrome",
        "com.google.android.apps.maps"
    )

    fun validate(skill: SkillDefinition): SkillValidationResult {
        val errors = mutableListOf<String>()

        if (!skill.id.matches(Regex("^[a-zA-Z0-9_-]{1,40}$"))) {
            errors.add("Invalid skill ID")
        }

        if (skill.name.isBlank() || skill.name.length > 50) {
            errors.add("Skill name must be 1-50 characters")
        }

        if (skill.description.isBlank() || skill.description.length > 200) {
            errors.add("Description must be 1-200 characters")
        }

        if (skill.steps.isEmpty() || skill.steps.size > MAX_STEPS) {
            errors.add("A skill must contain 1-$MAX_STEPS steps")
        }

        skill.steps.forEachIndexed { index, step ->
            val prefix = "Step ${index + 1}: "

            if (step.arguments.any {
                    it.key.isBlank() ||
                    it.key.length > 40 ||
                    it.value.length > MAX_TEXT_LENGTH
                }) {
                errors.add(prefix + "Invalid or oversized argument")
                return@forEachIndexed
            }

            val allowedKeys = when (step.action) {
                SkillAction.SPEAK -> setOf("text")
                SkillAction.OPEN_APP -> setOf("packageName")
                SkillAction.OPEN_URL -> setOf("url")
                SkillAction.TOGGLE_TORCH -> setOf("enabled")
                SkillAction.SEND_WHATSAPP_MESSAGE ->
                    setOf("recipient", "message")
                SkillAction.MAKE_CALL -> setOf("phone")
                SkillAction.INSTALL_APP -> setOf("packageName")
                SkillAction.GET_TIME,
                SkillAction.GET_DATE,
                SkillAction.GET_BATTERY,
                SkillAction.TAKE_PHOTO -> emptySet()
            }

            if (!allowedKeys.containsAll(step.arguments.keys)) {
                errors.add(prefix + "Contains an unsupported argument")
                return@forEachIndexed
            }

            when (step.action) {
                SkillAction.SPEAK -> {
                    if (step.arguments["text"].isNullOrBlank()) {
                        errors.add(prefix + "Speech text is required")
                    }
                }

                SkillAction.OPEN_APP -> {
                    val pkg = step.arguments["packageName"]
                    if (pkg == null || pkg !in allowedPackages) {
                        errors.add(prefix + "App is not in the approved package list")
                    }
                }

                SkillAction.OPEN_URL -> {
                    val value = step.arguments["url"].orEmpty()
                    val safeUrl = runCatching {
                        val uri = URI(value)
                        uri.scheme.equals("https", ignoreCase = true) &&
                            !uri.host.isNullOrBlank() &&
                            uri.userInfo == null
                    }.getOrDefault(false)

                    if (!safeUrl) {
                        errors.add(prefix + "Only valid HTTPS URLs are allowed")
                    }
                }

                SkillAction.TOGGLE_TORCH -> {
                    if (step.arguments["enabled"] !in setOf("true", "false")) {
                        errors.add(prefix + "Torch state must be true or false")
                    }
                }

                SkillAction.SEND_WHATSAPP_MESSAGE -> {
                    if (step.arguments["recipient"].isNullOrBlank() ||
                        step.arguments["message"].isNullOrBlank()
                    ) {
                        errors.add(prefix + "Recipient and message are required")
                    }
                }

                SkillAction.MAKE_CALL -> {
                    val phone = step.arguments["phone"].orEmpty()
                    if (!phone.matches(Regex("^\\+?[0-9]{7,15}$"))) {
                        errors.add(prefix + "Invalid phone number")
                    }
                }

                SkillAction.INSTALL_APP -> {
                    val pkg = step.arguments["packageName"].orEmpty()
                    if (!pkg.matches(
                            Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
                        )
                    ) {
                        errors.add(prefix + "Invalid app package name")
                    }
                }

                SkillAction.GET_TIME,
                SkillAction.GET_DATE,
                SkillAction.GET_BATTERY,
                SkillAction.TAKE_PHOTO -> Unit
            }
        }

        return SkillValidationResult(
            valid = errors.isEmpty(),
            errors = errors
        )
    }
}
