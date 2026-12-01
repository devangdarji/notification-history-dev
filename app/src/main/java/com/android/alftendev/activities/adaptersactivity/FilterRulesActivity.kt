package com.android.alftendev.activities.adaptersactivity

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.alftendev.R
import com.android.alftendev.models.NotificationFilterRule
import com.android.alftendev.models.RuleAction
import com.android.alftendev.utils.AuthUtils.askAuth
import com.android.alftendev.utils.FilterRuleDialogHelper
import com.android.alftendev.utils.MySharedPref
import com.android.alftendev.utils.NotificationRuleManager
import com.android.alftendev.utils.UiUtils
import com.android.alftendev.utils.UiUtils.uiDefaultSettings
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

class FilterRulesActivity : AppCompatActivity() {
    private lateinit var rvRules: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var adapter: RulesAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(UiUtils.themeValueToTheme(this, MySharedPref.getThemeOptions()))
        super.onCreate(savedInstanceState)

        askAuth(this)
        setContentView(R.layout.activity_filter_rules)
        uiDefaultSettings(this, false)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        rvRules = findViewById(R.id.rvFilterRules)
        tvEmpty = findViewById(R.id.tvRulesEmpty)
        rvRules.layoutManager = LinearLayoutManager(this)

        adapter = RulesAdapter(
            rules = emptyList(),
            onToggle = { rule, enabled ->
                NotificationRuleManager.toggleRule(rule.id, enabled)
            },
            onEdit = { rule ->
                FilterRuleDialogHelper.showRuleEditorDialog(this, rule, isNew = false) {
                    reloadRules()
                }
            },
            onDelete = { rule ->
                NotificationRuleManager.deleteRule(rule.id)
                reloadRules()
            }
        )
        rvRules.adapter = adapter

        findViewById<MaterialButton>(R.id.btnAddRule).setOnClickListener {
            FilterRuleDialogHelper.showRuleEditorDialog(this, isNew = true) {
                reloadRules()
            }
        }

        findViewById<MaterialButton>(R.id.btnAddPresets).setOnClickListener {
            showPresetsDialog()
        }

        reloadRules()
    }

    private fun reloadRules() {
        val rules = NotificationRuleManager.getRules()
        adapter.update(rules)
        tvEmpty.visibility = if (rules.isEmpty()) View.VISIBLE else View.GONE
        rvRules.visibility = if (rules.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showPresetsDialog() {
        val presets = NotificationRuleManager.getSuggestedPresets()
        val existingIds = NotificationRuleManager.getRules().map { it.id }.toSet()
        val labels = presets.map { "${it.name}\n(${it.action.displayLabel})" }.toTypedArray()
        val checked = BooleanArray(presets.size) { idx ->
            presets[idx].id !in existingIds
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.add_presets))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(getString(R.string.apply)) { _, _ ->
                presets.forEachIndexed { idx, preset ->
                    if (checked[idx]) {
                        NotificationRuleManager.addOrUpdateRule(preset)
                    }
                }
                reloadRules()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    @SuppressLint("NotifyDataSetChanged")
    private class RulesAdapter(
        private var rules: List<NotificationFilterRule>,
        private val onToggle: (NotificationFilterRule, Boolean) -> Unit,
        private val onEdit: (NotificationFilterRule) -> Unit,
        private val onDelete: (NotificationFilterRule) -> Unit
    ) : RecyclerView.Adapter<RulesAdapter.VH>() {

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tvRuleName)
            val tvCondition: TextView = view.findViewById(R.id.tvRuleCondition)
            val tvAction: TextView = view.findViewById(R.id.tvRuleAction)
            val swEnabled: MaterialSwitch = view.findViewById(R.id.swRuleEnabled)
            val btnDelete: ImageButton = view.findViewById(R.id.btnDeleteRule)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_filter_rule, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val rule = rules[position]
            holder.tvName.text = rule.name
            val pkgLabel = rule.packageName.ifBlank { "All apps" }
            holder.tvCondition.text =
                "$pkgLabel • ${rule.field.displayLabel} ${rule.matchType.displayLabel.lowercase()} \"${rule.pattern}\""
            holder.tvAction.text = if (rule.action == RuleAction.KEEP_FIRST_IGNORE_REPEAT) {
                "${rule.action.displayLabel} (${rule.windowMinutes}m)"
            } else {
                rule.action.displayLabel
            }

            holder.swEnabled.setOnCheckedChangeListener(null)
            holder.swEnabled.isChecked = rule.enabled
            holder.swEnabled.setOnCheckedChangeListener { _, isChecked ->
                onToggle(rule, isChecked)
            }

            holder.itemView.setOnClickListener { onEdit(rule) }
            holder.btnDelete.setOnClickListener { onDelete(rule) }
        }

        override fun getItemCount(): Int = rules.size

        fun update(newRules: List<NotificationFilterRule>) {
            rules = newRules
            notifyDataSetChanged()
        }
    }
}
