package com.sameer.jarviswake.skills

enum class SkillRisk {
    SAFE,
    APPROVAL_REQUIRED,
    CONFIRM_EVERY_TIME
}

enum class SkillAction(val risk: SkillRisk) {
    SPEAK(SkillRisk.SAFE),
    GET_TIME(SkillRisk.SAFE),
    GET_DATE(SkillRisk.SAFE),
    GET_BATTERY(SkillRisk.SAFE),

    OPEN_APP(SkillRisk.APPROVAL_REQUIRED),
    OPEN_URL(SkillRisk.APPROVAL_REQUIRED),
    TOGGLE_TORCH(SkillRisk.APPROVAL_REQUIRED),

    TAKE_PHOTO(SkillRisk.CONFIRM_EVERY_TIME),
    INSTALL_APP(SkillRisk.CONFIRM_EVERY_TIME),
    SEND_WHATSAPP_MESSAGE(SkillRisk.CONFIRM_EVERY_TIME),
    MAKE_CALL(SkillRisk.CONFIRM_EVERY_TIME)
}

data class SkillStep(
    val action: SkillAction,
    val arguments: Map<String, String> = emptyMap()
)

data class SkillDefinition(
    val id: String,
    val name: String,
    val description: String,
    val steps: List<SkillStep>,
    val createdAt: Long = System.currentTimeMillis()
)
