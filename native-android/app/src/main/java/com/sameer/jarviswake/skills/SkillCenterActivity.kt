package com.sameer.jarviswake.skills

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class SkillCenterActivity : Activity() {

    private lateinit var registry: SkillRegistry
    private lateinit var approvals: ApprovalManager
    private lateinit var content: LinearLayout

    private fun addText(text: String, size: Float = 16f) {
        content.addView(TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.WHITE)
            setPadding(12, 12, 12, 12)
        })
    }

    private fun addButton(label: String, action: () -> Unit) {
        content.addView(Button(this).apply {
            text = label
            setOnClickListener { action() }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        registry = SkillRegistry(this)
        approvals = ApprovalManager(this, registry)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(22, 28, 38))
            setPadding(16, 16, 16, 16)
        }

        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)

        showDashboard()
    }

    private fun showDashboard() {
        content.removeAllViews()

        addText("JARVIS SKILLS CENTER", 24f)
        addText("Create, review and manage your skills.")

        addButton("CREATE NEW SKILL") {
            showCreateSkill()
        }

        addButton("REFRESH SKILLS") {
            showDashboard()
        }

        val skills = registry.getAll()

        addText("MY SKILLS (${skills.size})", 20f)

        if (skills.isEmpty()) {
            addText("Abhi koi skill nahi bani hai.")
        }

        skills.forEach { skill ->
            val status = approvals.getStatus(skill.id)

            addText(
                "${skill.name}\n${skill.description}\nStatus: $status"
            )

            if (status == SkillApprovalStatus.PENDING_APPROVAL) {
                addButton("APPROVE: ${skill.name}") {
                    if (approvals.approve(skill.id)) {
                        Toast.makeText(this, "Skill approved", Toast.LENGTH_SHORT).show()
                    }
                    showDashboard()
                }

                addButton("REJECT: ${skill.name}") {
                    approvals.revoke(skill.id)
                    registry.deleteDraft(skill.id)
                    Toast.makeText(this, "Skill rejected", Toast.LENGTH_SHORT).show()
                    showDashboard()
                }
            }

            if (status == SkillApprovalStatus.APPROVED) {
                addButton("REVOKE: ${skill.name}") {
                    approvals.revoke(skill.id)
                    Toast.makeText(this, "Approval revoked", Toast.LENGTH_SHORT).show()
                    showDashboard()
                }
            }

            if (status == SkillApprovalStatus.NOT_FOUND) {
                addButton("REQUEST APPROVAL: ${skill.name}") {
                    approvals.requestApproval(skill.id)
                    showDashboard()
                }
            }
        }

        addText(
            "SECURITY: Approval does not execute a skill. " +
            "Sensitive actions will require separate confirmation.",
            13f
        )

        addButton("CLOSE") { finish() }
    }

    private fun showCreateSkill() {
        content.removeAllViews()

        addText("CREATE A SAFE SKILL", 22f)

        val nameInput = EditText(this).apply {
            hint = "Skill name"
            setSingleLine()
        }

        val descriptionInput = EditText(this).apply {
            hint = "Skill description"
        }

        val speechInput = EditText(this).apply {
            hint = "What should JARVIS say?"
        }

        content.addView(nameInput)
        content.addView(descriptionInput)
        content.addView(speechInput)

        addButton("SAVE SKILL DRAFT") {
            val name = nameInput.text.toString().trim()
            val description = descriptionInput.text.toString().trim()
            val speech = speechInput.text.toString().trim()

            if (name.isBlank() || description.isBlank() || speech.isBlank()) {
                Toast.makeText(this, "Fill all fields", Toast.LENGTH_SHORT).show()
                return@addButton
            }

            val id = "skill_" + System.currentTimeMillis()

            val skill = SkillDefinition(
                id = id,
                name = name,
                description = description,
                steps = listOf(
                    SkillStep(
                        SkillAction.SPEAK,
                        mapOf("text" to speech)
                    )
                )
            )

            val result = registry.saveDraft(skill)

            if (result.valid && approvals.requestApproval(id)) {
                Toast.makeText(
                    this,
                    "Skill draft saved. Approval pending.",
                    Toast.LENGTH_LONG
                ).show()
                showDashboard()
            } else {
                Toast.makeText(
                    this,
                    result.errors.joinToString(),
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        addButton("BACK") { showDashboard() }
    }
}
