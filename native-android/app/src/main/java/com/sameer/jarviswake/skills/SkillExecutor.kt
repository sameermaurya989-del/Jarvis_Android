package com.sameer.jarviswake.skills

import com.sameer.jarviswake.security.SkillValidator

data class SkillExecutionResult(
    val success: Boolean,
    val message: String
)

class SkillExecutor(
    private val registry: SkillRegistry,
    private val approvals: ApprovalManager
) {

    fun execute(
        skillId: String,
        speak: (String) -> Unit
    ): SkillExecutionResult {

        if (!approvals.isApproved(skillId)) {
            return SkillExecutionResult(
                false,
                "Skill is not approved"
            )
        }

        val skill = registry.getById(skillId)
            ?: return SkillExecutionResult(
                false,
                "Skill not found"
            )

        val validation = SkillValidator.validate(skill)

        if (!validation.valid) {
            return SkillExecutionResult(
                false,
                validation.errors.joinToString()
            )
        }

        if (skill.steps.any { it.action != SkillAction.SPEAK }) {
            return SkillExecutionResult(
                false,
                "This version supports SPEAK actions only"
            )
        }

        val messages = skill.steps.map {
            it.arguments["text"]?.trim().orEmpty()
        }

        if (messages.any { it.isBlank() }) {
            return SkillExecutionResult(
                false,
                "Speech text is missing"
            )
        }

        return try {
            messages.forEach { message ->
                speak(message)
            }

            SkillExecutionResult(
                true,
                "Skill executed"
            )
        } catch (error: Exception) {
            SkillExecutionResult(
                false,
                "Execution failed: ${error.message ?: "Unknown error"}"
            )
        }
    }
}
