package com.sameer.jarviswake.skills

import android.content.Context

enum class SkillApprovalStatus {
    NOT_FOUND,
    PENDING_APPROVAL,
    APPROVED
}

class ApprovalManager(
    context: Context,
    private val registry: SkillRegistry
) {
    private val prefs = context.getSharedPreferences(
        "jarvis_skill_approvals",
        Context.MODE_PRIVATE
    )

    companion object {
        private const val APPROVED_KEY = "approved_skill_ids"
        private const val PENDING_KEY = "pending_skill_ids"
    }

    @Synchronized
    fun requestApproval(skillId: String): Boolean {
        if (registry.getById(skillId) == null) return false

        val pending = prefs.getStringSet(PENDING_KEY, emptySet())
            ?.toMutableSet() ?: mutableSetOf()

        val approved = prefs.getStringSet(APPROVED_KEY, emptySet())
            ?.toMutableSet() ?: mutableSetOf()

        if (skillId in approved) return true

        pending.add(skillId)

        return prefs.edit()
            .putStringSet(PENDING_KEY, pending)
            .commit()
    }

    @Synchronized
    fun approve(skillId: String): Boolean {
        if (registry.getById(skillId) == null) return false

        val pending = prefs.getStringSet(PENDING_KEY, emptySet())
            ?.toMutableSet() ?: mutableSetOf()

        if (skillId !in pending) return false

        val approved = prefs.getStringSet(APPROVED_KEY, emptySet())
            ?.toMutableSet() ?: mutableSetOf()

        approved.add(skillId)
        pending.remove(skillId)

        return prefs.edit()
            .putStringSet(APPROVED_KEY, approved)
            .putStringSet(PENDING_KEY, pending)
            .commit()
    }

    @Synchronized
    fun revoke(skillId: String): Boolean {
        val approved = prefs.getStringSet(APPROVED_KEY, emptySet())
            ?.toMutableSet() ?: mutableSetOf()

        val pending = prefs.getStringSet(PENDING_KEY, emptySet())
            ?.toMutableSet() ?: mutableSetOf()

        approved.remove(skillId)
        pending.remove(skillId)

        return prefs.edit()
            .putStringSet(APPROVED_KEY, approved)
            .putStringSet(PENDING_KEY, pending)
            .commit()
    }

    fun getStatus(skillId: String): SkillApprovalStatus {
        if (registry.getById(skillId) == null) {
            return SkillApprovalStatus.NOT_FOUND
        }

        val approved = prefs.getStringSet(APPROVED_KEY, emptySet())
            ?: emptySet()

        return if (skillId in approved) {
            SkillApprovalStatus.APPROVED
        } else {
            SkillApprovalStatus.PENDING_APPROVAL
        }
    }

    fun isApproved(skillId: String): Boolean {
        return getStatus(skillId) == SkillApprovalStatus.APPROVED
    }

    fun requiresConfirmationEveryTime(skillId: String): Boolean {
        val skill = registry.getById(skillId) ?: return false

        return skill.steps.any {
            it.action.risk == SkillRisk.CONFIRM_EVERY_TIME
        }
    }
}
