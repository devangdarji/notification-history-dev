package com.android.alftendev.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.activity.addCallback
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.alftendev.MyApplication
import com.android.alftendev.MyApplication.Companion.authSuccess
import com.android.alftendev.MyApplication.Companion.sharedPrefName
import com.android.alftendev.R
import com.android.alftendev.activities.home.AllNotificationsActivity
import com.android.alftendev.activities.home.ChatsActivity
import com.android.alftendev.activities.home.DeletedNotificationsActivity
import com.android.alftendev.activities.home.GroupChatActivity
import com.android.alftendev.activities.home.PieGraphActivity
import com.android.alftendev.activities.home.SearchActivity
import com.android.alftendev.activities.home.SettingsActivity
import com.android.alftendev.adapters.NotificationsAdapter
import com.android.alftendev.models.Notifications
import com.android.alftendev.utils.AuthUtils.askAuth
import com.android.alftendev.utils.DBUtils
import com.android.alftendev.utils.MySharedPref
import com.android.alftendev.utils.MySharedPref.RECORD_NOTIFICATIONS_ALREADY_ASKED
import com.android.alftendev.utils.MySharedPref.RECORD_NOTIFICATIONS_ENABLED
import com.android.alftendev.utils.MySharedPref.getIsRecordNotificationsAlreadyAsked
import com.android.alftendev.utils.MySharedPref.getIsRecordNotificationsEnabled
import com.android.alftendev.utils.PermissionUtils.askNotificationServicePermission
import com.android.alftendev.utils.PermissionUtils.isNotificationServiceEnabled
import com.android.alftendev.utils.UiUtils
import com.android.alftendev.utils.UiUtils.uiDefaultSettings
import com.android.alftendev.utils.Utils
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.navigation.NavigationView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

abstract class NotificationListViewerBaseActivity : AppCompatActivity(),
    NotificationsAdapter.OnSelectionChangeListener {
    open lateinit var recycleView: RecyclerView
    open lateinit var etSearch: EditText
    private lateinit var adapter: NotificationsAdapter
    private lateinit var linearLayoutManager: LinearLayoutManager
    private lateinit var drawerLayout: DrawerLayout
    private lateinit var actionBarToggle: ActionBarDrawerToggle
    private lateinit var navView: NavigationView

    private lateinit var llSelectionBar: LinearLayout
    private lateinit var cbSelectAll: MaterialCheckBox
    private lateinit var btnDeleteSelected: ImageButton
    private lateinit var ivSearchIcon: ImageView
    private lateinit var btnAppFilter: MaterialButton
    private lateinit var btnDateFilter: MaterialButton
    private lateinit var btnClearFilters: MaterialButton
    private lateinit var llEmptyState: LinearLayout

    private val selectedFilterPackages = mutableSetOf<String>()
    private var availableAppsList: List<Triple<String, String, Int>> = emptyList()
    private var filterStartTimeMs: Long? = null
    private var filterEndTimeMs: Long? = null
    private val searchHandler = Handler(Looper.getMainLooper())
    private var pendingSearchRunnable: Runnable? = null

    abstract fun getNotifications(): List<Notifications>
    abstract fun getNotificationsBySearch(filter: String): List<Notifications>

    private fun applyAppFilter(notifications: List<Notifications>): List<Notifications> {
        val afterApp = if (selectedFilterPackages.isEmpty()) {
            notifications
        } else {
            notifications.filter { it.packageName.target.pkg in selectedFilterPackages }
        }
        val startMs = filterStartTimeMs
        val endMs = filterEndTimeMs
        return if (startMs != null && endMs != null) {
            afterApp.filter { it.time.time in startMs..endMs }
        } else {
            afterApp
        }
    }

    private fun updateAvailableApps(notifications: List<Notifications>) {
        val countsByPkg = LinkedHashMap<String, Pair<String, Int>>()
        for (item in notifications) {
            val target = item.packageName.target
            val pkg = target.pkg
            if (pkg.isBlank()) continue
            val label = target.name?.takeIf { it.isNotBlank() } ?: pkg.substringAfterLast('.')
            val current = countsByPkg[pkg]
            countsByPkg[pkg] = label to ((current?.second ?: 0) + 1)
        }

        availableAppsList = countsByPkg.entries
            .sortedByDescending { it.value.second }
            .map { Triple(it.key, it.value.first, it.value.second) }

        runOnUiThread {
            updateFilterButtonsUi()
        }
    }

    private fun updateFilterButtonsUi() {
        btnAppFilter.text = when {
            selectedFilterPackages.isEmpty() -> "${getString(R.string.all_apps)} ▾"
            selectedFilterPackages.size == 1 -> {
                val pkg = selectedFilterPackages.first()
                val label = availableAppsList.firstOrNull { it.first == pkg }?.second
                    ?: pkg.substringAfterLast('.')
                "$label ▾"
            }
            else -> "${getString(R.string.n_apps_selected, selectedFilterPackages.size.toString())} ▾"
        }

        val hasDate = filterStartTimeMs != null && filterEndTimeMs != null
        btnClearFilters.visibility = if (selectedFilterPackages.isNotEmpty() || hasDate) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun showAppFilterDialog() {
        if (availableAppsList.isEmpty()) {
            UiUtils.showToast(getString(R.string.no_notifications_found), this)
            return
        }

        val labels = availableAppsList.map { "${it.second} (${it.third})" }.toTypedArray()
        val checked = BooleanArray(availableAppsList.size) { idx ->
            selectedFilterPackages.contains(availableAppsList[idx].first)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.filter_by_app))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(getString(R.string.apply)) { _, _ ->
                selectedFilterPackages.clear()
                availableAppsList.forEachIndexed { idx, triple ->
                    if (checked[idx]) {
                        selectedFilterPackages.add(triple.first)
                    }
                }
                updateFilterButtonsUi()
                triggerFilterRefresh()
            }
            .setNeutralButton(getString(R.string.all_apps)) { _, _ ->
                selectedFilterPackages.clear()
                updateFilterButtonsUi()
                triggerFilterRefresh()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showDateFilterDialog() {
        val options = arrayOf(
            getString(R.string.any_time),
            getString(R.string.today),
            getString(R.string.last_24_hours),
            getString(R.string.last_7_days),
            getString(R.string.last_30_days),
            getString(R.string.custom_date_range)
        )

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.filter_by_date))
            .setItems(options) { _, which ->
                val now = System.currentTimeMillis()
                when (which) {
                    0 -> {
                        filterStartTimeMs = null
                        filterEndTimeMs = null
                        btnDateFilter.text = "${getString(R.string.any_time)} ▾"
                        updateFilterButtonsUi()
                        triggerFilterRefresh()
                    }
                    1 -> {
                        val cal = Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, 0)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        filterStartTimeMs = cal.timeInMillis
                        filterEndTimeMs = now
                        btnDateFilter.text = "${getString(R.string.today)} ▾"
                        updateFilterButtonsUi()
                        triggerFilterRefresh()
                    }
                    2 -> {
                        filterStartTimeMs = now - 24L * 60L * 60L * 1000L
                        filterEndTimeMs = now
                        btnDateFilter.text = "${getString(R.string.last_24_hours)} ▾"
                        updateFilterButtonsUi()
                        triggerFilterRefresh()
                    }
                    3 -> {
                        filterStartTimeMs = now - 7L * 24L * 60L * 60L * 1000L
                        filterEndTimeMs = now
                        btnDateFilter.text = "${getString(R.string.last_7_days)} ▾"
                        updateFilterButtonsUi()
                        triggerFilterRefresh()
                    }
                    4 -> {
                        filterStartTimeMs = now - 30L * 24L * 60L * 60L * 1000L
                        filterEndTimeMs = now
                        btnDateFilter.text = "${getString(R.string.last_30_days)} ▾"
                        updateFilterButtonsUi()
                        triggerFilterRefresh()
                    }
                    5 -> openCustomDateRangePicker()
                }
            }
            .show()
    }

    private fun openCustomDateRangePicker() {
        val picker = MaterialDatePicker.Builder.dateRangePicker()
            .setTitleText(getString(R.string.custom_date_range))
            .build()

        picker.addOnPositiveButtonClickListener { selection ->
            val utcStart = selection.first ?: return@addOnPositiveButtonClickListener
            val utcEnd = selection.second ?: utcStart

            val localOffsetStart = TimeZone.getDefault().getOffset(utcStart)
            val localOffsetEnd = TimeZone.getDefault().getOffset(utcEnd)

            val startLocal = utcStart - localOffsetStart
            val endLocal = (utcEnd - localOffsetEnd) + (24L * 60L * 60L * 1000L - 1L)

            filterStartTimeMs = startLocal
            filterEndTimeMs = endLocal

            val fmt = SimpleDateFormat("MMM d", Locale.getDefault())
            btnDateFilter.text = "${fmt.format(Date(startLocal))} - ${fmt.format(Date(endLocal))} ▾"
            updateFilterButtonsUi()
            triggerFilterRefresh()
        }

        picker.show(supportFragmentManager, "DATE_RANGE_PICKER")
    }

    private fun triggerFilterRefresh() {
        val query = etSearch.text?.toString().orEmpty()
        MyApplication.executor.execute {
            val base = if (query.isBlank()) getNotifications() else getNotificationsBySearch(query)
            refreshList(base, rebuildChips = false)
        }
    }

    open fun refreshList(notifications: List<Notifications>, rebuildChips: Boolean = true) {
        if (rebuildChips) {
            updateAvailableApps(notifications)
        }
        val filtered = applyAppFilter(notifications)
        runOnUiThread {
            if (!::adapter.isInitialized) {
                adapter = NotificationsAdapter(
                    filtered,
                    this@NotificationListViewerBaseActivity,
                    this@NotificationListViewerBaseActivity
                )
                recycleView.adapter = adapter
            } else {
                adapter.updateData(filtered)
            }

            llEmptyState.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
            onSelectionModeChange(false)
        }
    }

    @SuppressLint("ApplySharedPref")
    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(UiUtils.themeValueToTheme(this, MySharedPref.getThemeOptions()))
        super.onCreate(savedInstanceState)

        askAuth(this)

        runOnUiThread {
            uiDefaultSettings(this, false)
            setContentView(R.layout.activity_notification_list)
        }

        drawerLayout = findViewById(R.id.notificationsDrawerLayout)

        actionBarToggle = ActionBarDrawerToggle(this, drawerLayout, 0, 0)
        drawerLayout.addDrawerListener(actionBarToggle)

        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        actionBarToggle.syncState()

        navView = findViewById(R.id.notificationsNavView)

        etSearch = findViewById(R.id.etSearch)
        recycleView = findViewById(R.id.lvAll)
        linearLayoutManager = LinearLayoutManager(this, RecyclerView.VERTICAL, false)
        recycleView.layoutManager = linearLayoutManager

        llSelectionBar = findViewById(R.id.llSelectionBar)
        cbSelectAll = findViewById(R.id.cbSelectAll)
        btnDeleteSelected = findViewById(R.id.btnDeleteSelected)
        ivSearchIcon = findViewById(R.id.ivSearchIcon)
        btnAppFilter = findViewById(R.id.btnAppFilter)
        btnDateFilter = findViewById(R.id.btnDateFilter)
        btnClearFilters = findViewById(R.id.btnClearFilters)
        llEmptyState = findViewById(R.id.llEmptyState)

        btnAppFilter.setOnClickListener {
            showAppFilterDialog()
        }

        btnDateFilter.setOnClickListener {
            showDateFilterDialog()
        }

        btnClearFilters.setOnClickListener {
            selectedFilterPackages.clear()
            filterStartTimeMs = null
            filterEndTimeMs = null
            btnDateFilter.text = "${getString(R.string.any_time)} ▾"
            updateFilterButtonsUi()
            triggerFilterRefresh()
        }

        cbSelectAll.setOnClickListener {
            if (::adapter.isInitialized) {
                if (cbSelectAll.isChecked) {
                    adapter.selectAll()
                } else {
                    adapter.deselectAll()
                }
            }
        }

        btnDeleteSelected.setOnClickListener {
            if (::adapter.isInitialized && adapter.selectedItemsIds.isNotEmpty()) {
                val builderDelete = MaterialAlertDialogBuilder(this)
                builderDelete.setTitle(getString(R.string.confirm_delete_noti_warning))
                builderDelete.setMessage(
                    getString(
                        R.string.are_you_sure_you_want_to_delete_the_selected_items_they_cannot_be_recovered,
                        adapter.selectedItemsIds.size.toString()
                    )
                )
                builderDelete.setIcon(R.mipmap.ic_launcher)

                builderDelete.setPositiveButton(getString(R.string.confirm)) { _, _ ->
                    val idsToDelete = adapter.selectedItemsIds.toList()

                    MyApplication.executor.execute {
                        DBUtils.deleteMultipleNotificationByIds(idsToDelete)

                        refreshList(getNotifications())
                    }
                }

                builderDelete.setNegativeButton(R.string.cancel) { _, _ -> }
                builderDelete.setOnCancelListener { it.dismiss() }
                builderDelete.create().show()
            }
        }

        if (javaClass.simpleName == "AllNotificationsActivity") {
            if (!getIsRecordNotificationsEnabled() && !getIsRecordNotificationsAlreadyAsked()) {
                val sharedPref = this.getSharedPreferences(sharedPrefName, MODE_PRIVATE)
                sharedPref.edit()
                    .putBoolean(RECORD_NOTIFICATIONS_ALREADY_ASKED, true).commit()
                runOnUiThread {
                    val builder = MaterialAlertDialogBuilder(this)
                    builder.setTitle(getString(R.string.ask_not_permission_title))
                    builder.setMessage(getString(R.string.ask_not_permission))
                    builder.setPositiveButton(
                        getString(R.string.yes)
                    ) { _, _ ->
                        sharedPref.edit()
                            .putBoolean(RECORD_NOTIFICATIONS_ENABLED, true).commit()
                        askNotificationServicePermission(this)
                    }
                    builder.setNegativeButton(getString(R.string.no)) { _, _ -> }
                    builder.setOnCancelListener { it.dismiss() }
                    builder.create()
                    builder.show()
                }
            } else if (!isNotificationServiceEnabled(this)) {
                runOnUiThread {
                    UiUtils.showToast(getString(R.string.explain_not_permission), this)
                }
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable) = Unit
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) =
                Unit

            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {
                val query = s.toString()
                pendingSearchRunnable?.let { searchHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    MyApplication.executor.execute {
                        val base = if (query.isBlank()) getNotifications() else getNotificationsBySearch(query)
                        refreshList(base, rebuildChips = false)
                    }
                }
                pendingSearchRunnable = runnable
                searchHandler.postDelayed(runnable, 250L)
            }
        })

        //MyApplication.executor.execute { refreshList(getNotifications()) }

        onBackPressedDispatcher.addCallback(this) {
            if (javaClass.simpleName == "AllNotificationsActivity") {
                moveTaskToBack(true)
            }

            if (::adapter.isInitialized && adapter.isSelectionMode) {
                adapter.exitSelectionMode()
            } else {
                finishAndRemoveTask()
            }
        }

        navView.setNavigationItemSelectedListener { menuItem ->
            when (menuItem.itemId) {
                R.id.navAllNotification -> {
                    if (javaClass.simpleName == "AllNotificationsActivity") {
                        return@setNavigationItemSelectedListener true
                    }
                    val navIntent = Intent(
                        this,
                        AllNotificationsActivity::class.java
                    ).setAction(Intent.ACTION_MAIN)
                    startActivity(navIntent)
                    true
                }

                R.id.navChats -> {
                    if (javaClass.simpleName == "ChatsActivity") {
                        return@setNavigationItemSelectedListener true
                    }
                    val navIntent =
                        Intent(this, ChatsActivity::class.java).setAction(Intent.ACTION_MAIN)
                    startActivity(navIntent)
                    if (javaClass.simpleName != "AllNotificationsActivity") {
                        finishAndRemoveTask()
                    }
                    true
                }

                R.id.navGroupChat -> {
                    if (javaClass.simpleName == "GroupChatActivity") {
                        return@setNavigationItemSelectedListener true
                    }
                    val navIntent =
                        Intent(this, GroupChatActivity::class.java).setAction(Intent.ACTION_MAIN)
                    startActivity(navIntent)
                    if (javaClass.simpleName != "AllNotificationsActivity") {
                        finishAndRemoveTask()
                    }
                    true
                }

                R.id.navDeletedNotification -> {
                    if (javaClass.simpleName == "DeletedNotificationsActivity") {
                        return@setNavigationItemSelectedListener true
                    }
                    val navIntent = Intent(
                        this,
                        DeletedNotificationsActivity::class.java
                    ).setAction(Intent.ACTION_MAIN)
                    startActivity(navIntent)
                    if (javaClass.simpleName != "AllNotificationsActivity") {
                        finishAndRemoveTask()
                    }
                    true
                }

                R.id.navGraph -> {
                    if (javaClass.simpleName == "PieGraphActivity") {
                        return@setNavigationItemSelectedListener true
                    }
                    val navIntent =
                        Intent(this, PieGraphActivity::class.java).setAction(Intent.ACTION_MAIN)
                    startActivity(navIntent)
                    if (javaClass.simpleName != "AllNotificationsActivity") {
                        finishAndRemoveTask()
                    }
                    true
                }

                R.id.navAdvancedSearch -> {
                    if (javaClass.simpleName == "SearchActivity") {
                        return@setNavigationItemSelectedListener true
                    }
                    val navIntent =
                        Intent(this, SearchActivity::class.java).setAction(Intent.ACTION_MAIN)
                    startActivity(navIntent)
                    if (javaClass.simpleName != "AllNotificationsActivity") {
                        finishAndRemoveTask()
                    }
                    true
                }

                R.id.navSettings -> {
                    if (javaClass.simpleName == "SettingsActivity") {
                        return@setNavigationItemSelectedListener true
                    }
                    val navIntent =
                        Intent(this, SettingsActivity::class.java).setAction(Intent.ACTION_MAIN)
                    startActivity(navIntent)
                    if (javaClass.simpleName != "AllNotificationsActivity") {
                        finishAndRemoveTask()
                    }
                    true
                }

                else -> {
                    false
                }
            }
        }
    }

    override fun onSelectionModeChange(isSelectionMode: Boolean) {
        runOnUiThread {
            if (isSelectionMode) {
                llSelectionBar.visibility = View.VISIBLE
                etSearch.visibility = View.GONE
                ivSearchIcon.visibility = View.GONE
            } else {
                llSelectionBar.visibility = View.GONE
                etSearch.visibility = View.VISIBLE
                ivSearchIcon.visibility = View.VISIBLE
                cbSelectAll.isChecked = false
            }
        }
    }

    override fun onSelectionCountChange(count: Int) {
        runOnUiThread {
            if (::adapter.isInitialized) {
                cbSelectAll.isChecked = count > 0 && count == adapter.itemCount
            }
        }
    }

    override fun onResume() {
        super.onResume()
        MyApplication.executor.execute { refreshList(getNotifications()) }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (javaClass.simpleName == "AllNotificationsActivity") {
            authSuccess.set(false)
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        /*
        if (::adapter.isInitialized && adapter.isSelectionMode) {
            adapter.exitSelectionMode()
            return true
        }
        */
        drawerLayout.openDrawer(navView)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return if (actionBarToggle.onOptionsItemSelected(item)) {
            true
        } else super.onOptionsItemSelected(item)
    }
}