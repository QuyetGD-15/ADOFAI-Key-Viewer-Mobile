package com.quyetgd.keyvieweroverlay

import android.app.AppOpsManager
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.permissions.BatteryOptimizationHelper
import com.quyetgd.keyvieweroverlay.ui.AutoAppFilter
import com.quyetgd.keyvieweroverlay.ui.AutoAppItem
import com.quyetgd.keyvieweroverlay.ui.AutoAppsLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Auto-start app picker. Draft selection is persisted only when the user taps Save. */
class AutoAppsDialog : DialogFragment() {

    companion object {
        private const val TAG = "auto_apps"

        fun show(activity: AppCompatActivity) {
            if (!activity.supportFragmentManager.isStateSaved &&
                activity.supportFragmentManager.findFragmentByTag(TAG) == null
            ) {
                AutoAppsDialog().showNow(activity.supportFragmentManager, TAG)
            }
        }

        private val DIFF = object : DiffUtil.ItemCallback<AutoAppItem>() {
            override fun areItemsTheSame(oldItem: AutoAppItem, newItem: AutoAppItem) =
                oldItem.pkg == newItem.pkg

            override fun areContentsTheSame(oldItem: AutoAppItem, newItem: AutoAppItem) =
                oldItem == newItem
        }
    }

    private lateinit var rootView: View
    private lateinit var tvSubtitle: TextView
    private lateinit var btnInfo: ImageButton
    private lateinit var phasePermissionContainer: View
    private lateinit var phaseAdviceContainer: View
    private lateinit var phasePickerContainer: View

    private lateinit var tvPermCardTitle: TextView
    private lateinit var tvPermCardBody: TextView
    private lateinit var btnOpenUsageAccess: MaterialButton
    private lateinit var tvAdviceTitle: TextView
    private lateinit var tvAdviceBody: TextView
    private lateinit var cbDontShowAgain: MaterialCheckBox

    private lateinit var etSearch: TextInputEditText
    private lateinit var toggleFilter: MaterialButtonToggleGroup
    private lateinit var btnFilterAll: MaterialButton
    private lateinit var btnFilterGames: MaterialButton
    private lateinit var btnFilterSelected: MaterialButton
    private lateinit var btnClearSelected: View
    private lateinit var tvCount: TextView
    private lateinit var recyclerView: RecyclerView
    private lateinit var statePanel: View
    private lateinit var progressBar: ProgressBar
    private lateinit var tvState: TextView

    private lateinit var btnCancel: MaterialButton
    private lateinit var btnSecondary: MaterialButton
    private lateinit var btnPrimary: MaterialButton

    private lateinit var adapter: AppAdapter
    private val iconCache = LruCache<String, Drawable>(120)

    private var phase = "permission"
    private var query = ""
    private var activeFilter = AutoAppFilter.ALL
    private var hideAdvice = false
    private val initialSelected = linkedSetOf<String>()
    private val draft = linkedSetOf<String>()
    private var allApps: List<AutoAppItem>? = null
    private var loadJob: Job? = null
    private var loadFailed = false
    private var suppressFilterCallback = false
    private var suppressSearchCallback = false

    private val usageSettings = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        phase = if (hasUsageAccess()) nextPhase() else "denied"
        renderPhase()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val savedApps = KeyViewerPreferences.prefs(requireContext())
            .getStringSet(KeyViewerPreferences.KEY_ALLOWED_APPS, emptySet())
            .orEmpty()
        initialSelected.addAll(savedApps)
        draft.addAll(state?.getStringArrayList("draft") ?: savedApps)
        query = state?.getString("query").orEmpty()
        hideAdvice = state?.getBoolean("hideAdvice") ?: false
        activeFilter = AutoAppFilter.entries.getOrNull(state?.getInt("filter") ?: 0) ?: AutoAppFilter.ALL
        phase = state?.getString("phase") ?: if (hasUsageAccess()) nextPhase() else "permission"
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("draft", ArrayList(draft))
        outState.putString("query", query)
        outState.putString("phase", phase)
        outState.putBoolean("hideAdvice", hideAdvice)
        outState.putInt("filter", activeFilter.ordinal)
        super.onSaveInstanceState(outState)
    }

    override fun onCreateDialog(state: Bundle?): Dialog {
        val inflater = LayoutInflater.from(requireContext())
        rootView = inflater.inflate(R.layout.dialog_auto_apps, null)
        bindViews()
        setupListeners()

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setView(rootView)
            .create()
        dialog.window?.setBackgroundDrawable(
            GradientDrawable().apply {
                setColor(0xFF1A1A23.toInt())
                cornerRadius = dp(20).toFloat()
            }
        )
        return dialog
    }

    private fun bindViews() {
        tvSubtitle = rootView.findViewById(R.id.tvAutoAppsSubtitle)
        btnInfo = rootView.findViewById(R.id.btnAutoAppsInfo)
        phasePermissionContainer = rootView.findViewById(R.id.phasePermissionContainer)
        phaseAdviceContainer = rootView.findViewById(R.id.phaseAdviceContainer)
        phasePickerContainer = rootView.findViewById(R.id.phasePickerContainer)

        tvPermCardTitle = rootView.findViewById(R.id.tvPermCardTitle)
        tvPermCardBody = rootView.findViewById(R.id.tvPermCardBody)
        btnOpenUsageAccess = rootView.findViewById(R.id.btnOpenUsageAccess)
        tvAdviceTitle = rootView.findViewById(R.id.tvAdviceTitle)
        tvAdviceBody = rootView.findViewById(R.id.tvAdviceBody)
        cbDontShowAgain = rootView.findViewById(R.id.cbAutoAppsDontShowAgain)
        cbDontShowAgain.isChecked = hideAdvice

        etSearch = rootView.findViewById(R.id.etAutoAppsSearch)
        toggleFilter = rootView.findViewById(R.id.toggleAutoAppsFilter)
        btnFilterAll = rootView.findViewById(R.id.btnFilterAll)
        btnFilterGames = rootView.findViewById(R.id.btnFilterGames)
        btnFilterSelected = rootView.findViewById(R.id.btnFilterSelected)
        btnClearSelected = rootView.findViewById(R.id.btnClearSelectedApps)
        tvCount = rootView.findViewById(R.id.tvAutoAppsCount)
        recyclerView = rootView.findViewById(R.id.rvAutoApps)
        statePanel = rootView.findViewById(R.id.autoAppsStatePanel)
        progressBar = rootView.findViewById(R.id.pbAutoApps)
        tvState = rootView.findViewById(R.id.tvAutoAppsState)

        btnCancel = rootView.findViewById(R.id.btnAutoAppsCancel)
        btnSecondary = rootView.findViewById(R.id.btnAutoAppsSecondary)
        btnPrimary = rootView.findViewById(R.id.btnAutoAppsPrimary)

        adapter = AppAdapter(requireContext().applicationContext.packageManager)
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = adapter
        recyclerView.itemAnimator = null

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(0, 0, 0, ime.bottom)
            insets
        }
    }

    private fun setupListeners() {
        rootView.findViewById<View>(R.id.btnAutoAppsClose).setOnClickListener { dismiss() }
        btnCancel.setOnClickListener { dismiss() }
        btnInfo.setOnClickListener { showInfoDialog() }

        btnOpenUsageAccess.setOnClickListener { openUsageSettings() }

        rootView.findViewById<View>(R.id.btnOpenAppSettings).setOnClickListener {
            val ctx = requireContext()
            if (!BatteryOptimizationHelper.openBatteryOptimizationSettings(ctx)) {
                Toast.makeText(ctx, R.string.auto_apps_settings_error, Toast.LENGTH_LONG).show()
            }
        }

        cbDontShowAgain.setOnCheckedChangeListener { _, checked ->
            hideAdvice = checked
        }

        btnSecondary.setOnClickListener {
            allApps = null
            loadFailed = false
            startLoadingApps()
        }

        btnClearSelected.setOnClickListener {
            draft.clear()
            updateSelectionSummary()
            adapter.notifyDataSetChanged()
            applyFilter()
        }

        toggleFilter.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressFilterCallback) return@addOnButtonCheckedListener
            activeFilter = when (checkedId) {
                R.id.btnFilterGames -> AutoAppFilter.GAMES
                R.id.btnFilterSelected -> AutoAppFilter.SELECTED
                else -> AutoAppFilter.ALL
            }
            styleFilterButtons()
            applyFilter()
        }

        suppressSearchCallback = true
        etSearch.setText(query)
        suppressSearchCallback = false
        etSearch.doAfterTextChanged {
            if (suppressSearchCallback) return@doAfterTextChanged
            query = it?.toString().orEmpty()
            applyFilter()
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
        renderPhase()
    }

    override fun onResume() {
        super.onResume()
        val ctx = context ?: return
        if ((phase == "permission" || phase == "denied" || phase == "settings") && hasUsageAccess()) {
            phase = nextPhase()
            renderPhase()
        } else if (phase == "advice" && BatteryOptimizationHelper.isBatteryOptimizationDisabled(ctx)) {
            // Optimization was just disabled in system settings; proceed automatically to app picker.
            phase = "picker"
            renderPhase()
        }
    }

    private fun updateDialogBounds() {
        val dm = resources.displayMetrics
        val width = (dm.widthPixels * 0.94f).toInt().coerceAtMost(dp(560))
        val height = if (phase == "picker") {
            (dm.heightPixels * 0.86f).toInt().coerceAtMost(dp(680))
        } else {
            WindowManager.LayoutParams.WRAP_CONTENT
        }
        dialog?.window?.setLayout(width, height)
    }

    private fun nextPhase(): String {
        val ctx = requireContext()
        val dismissed = KeyViewerPreferences.prefs(ctx)
            .getBoolean(KeyViewerPreferences.KEY_XIAOMI_WARNING_DISMISSED, false)
        return if (!BatteryOptimizationHelper.isBatteryOptimizationDisabled(ctx) && !dismissed) {
            "advice"
        } else {
            "picker"
        }
    }

    private fun hasUsageAccess(): Boolean = try {
        val context = requireContext()
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            @Suppress("DEPRECATION")
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) {
        false
    }

    private fun openUsageSettings() {
        if (hasUsageAccess()) {
            phase = nextPhase()
            renderPhase()
            return
        }
        phase = "settings"
        val ctx = requireContext()
        for (intent in BatteryOptimizationHelper.buildUsageAccessIntents(ctx)) {
            try {
                usageSettings.launch(intent)
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        phase = "denied"
        renderPhase()
        Toast.makeText(ctx, R.string.auto_apps_settings_error, Toast.LENGTH_LONG).show()
    }

    private fun renderPhase() {
        if (!isAdded || !::rootView.isInitialized) return
        updateDialogBounds()

        val isPicker = phase == "picker"
        val isAdvice = phase == "advice"
        val isPerm = !isPicker && !isAdvice
        val isXiaomi = BatteryOptimizationHelper.isXiaomiDevice()

        phasePermissionContainer.visibility = if (isPerm) View.VISIBLE else View.GONE
        phaseAdviceContainer.visibility = if (isAdvice) View.VISIBLE else View.GONE
        phasePickerContainer.visibility = if (isPicker) View.VISIBLE else View.GONE
        btnInfo.visibility = if (isPicker) View.VISIBLE else View.GONE

        tvSubtitle.text = when {
            isAdvice -> getString(
                if (isXiaomi) R.string.auto_apps_xiaomi_title else R.string.permission_battery_title
            )
            isPicker -> getString(R.string.auto_apps_picker_hint)
            else -> getString(R.string.usage_stats_required)
        }
        tvSubtitle.setTextColor(if (isAdvice) 0xFFFFC857.toInt() else 0xFF9CA3AF.toInt())

        if (isPerm) {
            val initial = phase == "permission"
            tvPermCardTitle.setText(if (initial) R.string.auto_apps_usage_step_title else R.string.auto_apps_usage_denied_title)
            tvPermCardBody.setText(if (initial) R.string.auto_apps_usage else R.string.auto_apps_denied)
            btnOpenUsageAccess.setText(if (initial) R.string.auto_apps_open_usage else R.string.auto_apps_retry)
            btnSecondary.visibility = View.GONE
            btnPrimary.visibility = View.GONE
        } else if (isAdvice) {
            tvAdviceTitle.setText(
                if (isXiaomi) R.string.auto_apps_xiaomi_title else R.string.permission_battery_title
            )
            tvAdviceBody.setText(
                if (isXiaomi) R.string.permission_battery_xiaomi_steps else R.string.permission_battery_steps
            )
            btnSecondary.visibility = View.GONE
            btnPrimary.visibility = View.VISIBLE
            btnPrimary.setText(R.string.auto_apps_continue)
            btnPrimary.setOnClickListener {
                if (hideAdvice) {
                    KeyViewerPreferences.prefs(requireContext()).edit()
                        .putBoolean(KeyViewerPreferences.KEY_XIAOMI_WARNING_DISMISSED, true)
                        .apply()
                }
                phase = "picker"
                renderPhase()
            }
        } else {
            suppressFilterCallback = true
            toggleFilter.check(
                when (activeFilter) {
                    AutoAppFilter.GAMES -> R.id.btnFilterGames
                    AutoAppFilter.SELECTED -> R.id.btnFilterSelected
                    AutoAppFilter.ALL -> R.id.btnFilterAll
                }
            )
            suppressFilterCallback = false
            styleFilterButtons()
            updateSelectionSummary()

            btnPrimary.visibility = View.VISIBLE
            btnPrimary.setText(R.string.auto_apps_save)
            btnPrimary.setOnClickListener {
                val ctx = requireContext()
                KeyViewerPreferences.prefs(ctx).edit()
                    .putStringSet(KeyViewerPreferences.KEY_ALLOWED_APPS, draft.toSet())
                    .apply()
                KeyViewerPreferences.sendOverlayBroadcast(ctx, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
                dismiss()
            }

            if (allApps != null) {
                applyFilter()
            } else {
                startLoadingApps()
            }
        }
    }

    private fun startLoadingApps() {
        if (loadJob?.isActive == true) return
        loadFailed = false
        statePanel.visibility = View.VISIBLE
        progressBar.visibility = View.VISIBLE
        tvState.setText(R.string.auto_apps_loading)
        btnSecondary.visibility = View.GONE

        val context = requireContext().applicationContext
        loadJob = lifecycleScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val pm = context.packageManager
                    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    val raw = pm.queryIntentActivities(intent, 0)
                        .filter { it.activityInfo.packageName != context.packageName }
                        .distinctBy { it.activityInfo.packageName }
                        .map { resolveInfo ->
                            val pkg = resolveInfo.activityInfo.packageName
                            val appInfo = resolveInfo.activityInfo.applicationInfo
                            val isGame = (appInfo.flags and ApplicationInfo.FLAG_IS_GAME) != 0 ||
                                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                                    appInfo.category == ApplicationInfo.CATEGORY_GAME) ||
                                AutoAppsLogic.isKnownGamePackage(pkg)
                            val label = runCatching { resolveInfo.loadLabel(pm).toString() }
                                .getOrDefault(pkg)
                                .ifBlank { pkg }
                            AutoAppItem(
                                label = label,
                                pkg = pkg,
                                isGame = isGame,
                                initiallySelected = pkg in initialSelected
                            )
                        }
                    AutoAppsLogic.sortInitial(raw)
                }
                if (!isAdded) return@launch
                allApps = loaded
                applyFilter()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!isAdded) return@launch
                loadFailed = true
                progressBar.visibility = View.GONE
                statePanel.visibility = View.VISIBLE
                tvState.setText(R.string.auto_apps_load_error)
                btnSecondary.visibility = if (phase == "picker") View.VISIBLE else View.GONE
            } finally {
                loadJob = null
            }
        }
    }

    private fun applyFilter() {
        val loaded = allApps ?: return
        val visible = AutoAppsLogic.filterItems(loaded, activeFilter, query, draft)
        progressBar.visibility = View.GONE
        statePanel.visibility = if (visible.isEmpty()) View.VISIBLE else View.GONE
        btnSecondary.visibility = if (loaded.isEmpty() || loadFailed) View.VISIBLE else View.GONE
        if (visible.isEmpty()) {
            tvState.setText(
                when {
                    loaded.isEmpty() -> R.string.auto_apps_empty
                    activeFilter == AutoAppFilter.SELECTED && query.isBlank() -> R.string.auto_apps_no_selected
                    else -> R.string.auto_apps_no_results
                }
            )
        }
        adapter.submitList(visible)
    }

    private fun updateSelectionSummary() {
        tvCount.text = getString(R.string.auto_apps_count, draft.size)
        btnClearSelected.visibility = if (draft.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun styleFilterButtons() {
        val checkedId = toggleFilter.checkedButtonId
        listOf(btnFilterAll, btnFilterGames, btnFilterSelected).forEach { btn ->
            val selected = btn.id == checkedId
            btn.backgroundTintList = ColorStateList.valueOf(
                if (selected) 0xFF4C1D95.toInt() else 0xFF1A1A23.toInt()
            )
            btn.strokeColor = ColorStateList.valueOf(
                if (selected) 0xFFA78BFA.toInt() else 0xFF3E3E50.toInt()
            )
            btn.setTextColor(if (selected) Color.WHITE else 0xFFD1D5DB.toInt())
        }
    }

    private fun showInfoDialog() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.auto_apps_info_title)
            .setMessage(R.string.auto_apps_explanation)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private inner class AppAdapter(
        private val pm: PackageManager
    ) : ListAdapter<AutoAppItem, AppAdapter.AppHolder>(DIFF) {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_auto_app, parent, false)
            return AppHolder(view)
        }

        override fun onBindViewHolder(holder: AppHolder, position: Int) {
            val item = getItem(position)
            holder.bind(item)
        }

        override fun onViewRecycled(holder: AppHolder) {
            holder.iconJob?.cancel()
            holder.iconJob = null
            super.onViewRecycled(holder)
        }

        private inner class AppHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val card: MaterialCardView = itemView.findViewById(R.id.cardAppRow)
            private val iconView: ImageView = itemView.findViewById(R.id.ivAppIcon)
            private val nameView: TextView = itemView.findViewById(R.id.tvAppName)
            private val pkgView: TextView = itemView.findViewById(R.id.tvAppPackage)
            private val gameBadge: TextView = itemView.findViewById(R.id.tvGameBadge)
            private val checkBox: MaterialCheckBox = itemView.findViewById(R.id.cbAppSelected)

            var boundPkg: String = ""
            var iconJob: Job? = null

            init {
                gameBadge.background = GradientDrawable().apply {
                    setColor(0xFF134E4A.toInt())
                    cornerRadius = dp(6).toFloat()
                    setStroke(dp(1), 0x662DD4BF)
                }
            }

            fun bind(item: AutoAppItem) {
                boundPkg = item.pkg
                iconJob?.cancel()
                nameView.text = item.label
                pkgView.text = item.pkg
                gameBadge.visibility = if (item.isGame) View.VISIBLE else View.GONE

                val cachedIcon = iconCache.get(item.pkg)
                if (cachedIcon != null) {
                    iconView.setImageDrawable(cachedIcon)
                } else {
                    iconView.setImageResource(android.R.drawable.sym_def_app_icon)
                    iconJob = lifecycleScope.launch {
                        val loadedIcon = withContext(Dispatchers.IO) {
                            runCatching { pm.getApplicationIcon(item.pkg) }.getOrNull()
                        }
                        if (loadedIcon != null) {
                            iconCache.put(item.pkg, loadedIcon)
                            if (boundPkg == item.pkg) {
                                iconView.setImageDrawable(loadedIcon)
                            }
                        }
                    }
                }

                applyCheckedStyle(item.pkg in draft)
                card.setOnClickListener {
                    val nowChecked = if (item.pkg in draft) {
                        draft.remove(item.pkg)
                        false
                    } else {
                        draft.add(item.pkg)
                        true
                    }
                    applyCheckedStyle(nowChecked)
                    updateSelectionSummary()
                    if (activeFilter == AutoAppFilter.SELECTED) {
                        applyFilter()
                    }
                }
            }

            private fun applyCheckedStyle(checked: Boolean) {
                checkBox.isChecked = checked
                card.setCardBackgroundColor(if (checked) 0xFF29223B.toInt() else 0xFF1E1E28.toInt())
                card.strokeColor = if (checked) 0xFF8B5CF6.toInt() else 0xFF2D2D3D.toInt()
            }
        }
    }

    override fun onDestroyView() {
        loadJob?.cancel()
        loadJob = null
        iconCache.evictAll()
        super.onDestroyView()
    }
}
