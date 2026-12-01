package com.android.alftendev.utils

import android.content.Context
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.android.alftendev.R
import com.android.alftendev.models.NotificationFilterRule
import com.android.alftendev.models.Notifications
import com.android.alftendev.models.RuleAction
import com.android.alftendev.models.RuleField
import com.android.alftendev.models.RuleMatchType
import com.google.android.material.dialog.MaterialAlertDialogBuilder

object FilterRuleDialogHelper {

    fun showCreateFromNotificationDialog(
        context: Context,
        notification: Notifications,
        onSaved: (() -> Unit)? = null
    ) {
        val defaultField = when {
            !notification.subText.isNullOrBlank() -> RuleField.SUB_TEXT
            notification.text.isNotBlank() -> RuleField.TEXT
            !notification.channelId.isNullOrBlank() -> RuleField.CHANNEL_ID
            !notification.category.isNullOrBlank() -> RuleField.CATEGORY
            else -> RuleField.TITLE
        }

        val defaultPattern = when (defaultField) {
            RuleField.SUB_TEXT -> notification.subText.orEmpty()
            RuleField.TEXT -> notification.text
            RuleField.CHANNEL_ID -> notification.channelId.orEmpty()
            RuleField.CATEGORY -> notification.category.orEmpty()
            else -> notification.title
        }

        val appLabel = notification.packageName.target.name?.takeIf { it.isNotBlank() }
            ?: notification.packageName.target.pkg.substringAfterLast('.')

        val prefill = NotificationFilterRule(
            name = "$appLabel: ${defaultPattern.take(24)}",
            packageName = notification.packageName.target.pkg,
            field = defaultField,
            matchType = RuleMatchType.CONTAINS,
            pattern = defaultPattern,
            action = RuleAction.KEEP_FIRST_IGNORE_REPEAT,
            windowMinutes = 15,
            enabled = true
        )

        showRuleEditorDialog(
            context = context,
            existingRule = prefill,
            isNew = true,
            sourceNotification = notification,
            onSaved = onSaved
        )
    }

    fun showRuleEditorDialog(
        context: Context,
        existingRule: NotificationFilterRule? = null,
        isNew: Boolean = existingRule == null,
        sourceNotification: Notifications? = null,
        onSaved: (() -> Unit)? = null
    ) {
        val paddingPx = (20 * context.resources.displayMetrics.density).toInt()
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(paddingPx, paddingPx / 2, paddingPx, 0)
        }

        fun addLabel(text: String) {
            container.addView(TextView(context).apply {
                this.text = text
                textSize = 12f
                alpha = 0.75f
                setPadding(0, 12, 0, 4)
            })
        }

        addLabel(context.getString(R.string.rule_name_label))
        val etName = EditText(context).apply {
            setText(existingRule?.name.orEmpty())
            hint = context.getString(R.string.rule_name_hint)
        }
        container.addView(etName)

        addLabel(context.getString(R.string.rule_package_label))
        val etPackage = EditText(context).apply {
            setText(existingRule?.packageName.orEmpty())
            hint = context.getString(R.string.rule_package_hint)
        }
        container.addView(etPackage)

        addLabel(context.getString(R.string.rule_field_label))
        val fields = RuleField.values()
        val spField = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                fields.map { it.displayLabel }
            )
            setSelection(fields.indexOf(existingRule?.field ?: RuleField.TEXT).coerceAtLeast(0))
        }
        container.addView(spField)

        addLabel(context.getString(R.string.rule_match_type_label))
        val matchTypes = RuleMatchType.values()
        val spMatchType = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                matchTypes.map { it.displayLabel }
            )
            setSelection(matchTypes.indexOf(existingRule?.matchType ?: RuleMatchType.CONTAINS).coerceAtLeast(0))
        }
        container.addView(spMatchType)

        addLabel(context.getString(R.string.rule_pattern_label))
        val etPattern = EditText(context).apply {
            setText(existingRule?.pattern.orEmpty())
            hint = context.getString(R.string.rule_pattern_hint)
        }
        container.addView(etPattern)

        if (sourceNotification != null) {
            spField.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                var initialSkip = true
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (initialSkip) {
                        initialSkip = false
                        return
                    }
                    val chosen = fields[position]
                    val autoVal = when (chosen) {
                        RuleField.TITLE -> sourceNotification.title
                        RuleField.TEXT -> sourceNotification.text
                        RuleField.SUB_TEXT -> sourceNotification.subText.orEmpty()
                        RuleField.CHANNEL_ID -> sourceNotification.channelId.orEmpty()
                        RuleField.CATEGORY -> sourceNotification.category.orEmpty()
                        RuleField.ANY -> sourceNotification.text.ifBlank { sourceNotification.title }
                    }
                    if (autoVal.isNotBlank()) {
                        etPattern.setText(autoVal)
                    }
                }

                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        }

        addLabel(context.getString(R.string.rule_action_label))
        val actions = RuleAction.values()
        val spAction = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                actions.map { it.displayLabel }
            )
            setSelection(actions.indexOf(existingRule?.action ?: RuleAction.KEEP_FIRST_IGNORE_REPEAT).coerceAtLeast(0))
        }
        container.addView(spAction)

        val cooldownLabel = TextView(context).apply {
            text = context.getString(R.string.rule_cooldown_label)
            textSize = 12f
            alpha = 0.75f
            setPadding(0, 12, 0, 4)
        }
        val etCooldown = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText((existingRule?.windowMinutes ?: 15).toString())
        }
        container.addView(cooldownLabel)
        container.addView(etCooldown)

        fun updateCooldownVisibility(action: RuleAction) {
            val vis = if (action == RuleAction.KEEP_FIRST_IGNORE_REPEAT) View.VISIBLE else View.GONE
            cooldownLabel.visibility = vis
            etCooldown.visibility = vis
        }
        updateCooldownVisibility(actions[spAction.selectedItemPosition])
        spAction.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateCooldownVisibility(actions[position])
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        val scrollView = android.widget.ScrollView(context).apply { addView(container) }

        MaterialAlertDialogBuilder(context)
            .setTitle(
                if (isNew) context.getString(R.string.create_filter_rule)
                else context.getString(R.string.edit_filter_rule)
            )
            .setView(scrollView)
            .setPositiveButton(context.getString(R.string.save)) { _, _ ->
                val pattern = etPattern.text?.toString()?.trim().orEmpty()
                if (pattern.isBlank()) {
                    Toast.makeText(context, context.getString(R.string.rule_pattern_required), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val name = etName.text?.toString()?.trim().orEmpty().ifBlank { pattern }
                val pkg = etPackage.text?.toString()?.trim().orEmpty()
                val field = fields[spField.selectedItemPosition]
                val matchType = matchTypes[spMatchType.selectedItemPosition]
                val action = actions[spAction.selectedItemPosition]
                val cooldown = etCooldown.text?.toString()?.toIntOrNull()?.coerceAtLeast(1) ?: 15

                val rule = NotificationFilterRule(
                    id = if (isNew || existingRule == null) java.util.UUID.randomUUID().toString() else existingRule.id,
                    name = name,
                    packageName = pkg,
                    field = field,
                    matchType = matchType,
                    pattern = pattern,
                    action = action,
                    windowMinutes = cooldown,
                    enabled = existingRule?.enabled ?: true
                )
                NotificationRuleManager.addOrUpdateRule(rule)
                Toast.makeText(context, context.getString(R.string.rule_saved), Toast.LENGTH_SHORT).show()
                onSaved?.invoke()
            }
            .setNegativeButton(context.getString(R.string.cancel), null)
            .show()
    }
}
