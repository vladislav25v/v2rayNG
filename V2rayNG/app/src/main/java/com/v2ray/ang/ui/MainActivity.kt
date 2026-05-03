package com.v2ray.ang.ui

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.navigation.NavigationView
import com.google.android.material.tabs.TabLayoutMediator
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.databinding.ActivityMainBinding
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.geodownloader.GeoDownloaderCoordinator
import com.v2ray.ang.geodownloader.GeoFilesManager
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.core.CoreServiceManager
import com.v2ray.ang.routing.RoutingMode
import com.v2ray.ang.routing.RoutingModeManager
import com.v2ray.ang.routing.RoutingModeApplyResult
import com.v2ray.ang.ui.main.MainScreenEffect
import com.v2ray.ang.ui.main.MainScreenTone
import com.v2ray.ang.ui.main.MainScreenUiState
import com.v2ray.ang.ui.tv.MainScreenTvFocusController
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : HelperBaseActivity(), NavigationView.OnNavigationItemSelectedListener {
    private val binding by lazy {
        ActivityMainBinding.inflate(layoutInflater)
    }

    val mainViewModel: MainViewModel by viewModels()
    private lateinit var groupPagerAdapter: GroupPagerAdapter
    private var tabMediator: TabLayoutMediator? = null
    private lateinit var tvFocusController: MainScreenTvFocusController

    private val requestVpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
            mainViewModel.onPrimaryActionVpnPermissionGranted()
        } else {
            mainViewModel.onPrimaryActionVpnPermissionDenied()
        }
    }
    private val requestActivityLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (SettingsChangeManager.consumeRestartService() && mainViewModel.isRunning.value == true) {
            restartV2Ray()
        }
        if (SettingsChangeManager.consumeSetupGroupTab()) {
            setupGroupTab()
        }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupToolbar(binding.toolbar, false, getString(R.string.app_name))
        tvFocusController = MainScreenTvFocusController(
            drawerLayout = binding.drawerLayout,
            navView = binding.navView,
            toolbar = binding.toolbar,
            tabGroup = binding.tabGroup,
            viewPager = binding.viewPager,
            fabWrapper = binding.fabWrapper,
            progressBar = binding.progressBar,
            toolbarFocusBackgroundResId = R.drawable.tv_focusable_item_bg,
            focusCurrentServerList = ::focusCurrentServerList
        )
        tvFocusController.attach()

        // setup viewpager and tablayout
        groupPagerAdapter = GroupPagerAdapter(this, emptyList())
        binding.viewPager.adapter = groupPagerAdapter
        binding.viewPager.isUserInputEnabled = true

        // setup navigation drawer
        val toggle = ActionBarDrawerToggle(
            this, binding.drawerLayout, binding.toolbar, R.string.navigation_drawer_open, R.string.navigation_drawer_close
        )
        binding.drawerLayout.addDrawerListener(toggle)
        toggle.syncState()
        binding.navView.setNavigationItemSelectedListener(this)
        refreshDrawerMenuState()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.drawerLayout.closeDrawer(GravityCompat.START)
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        binding.btnMainAction.setOnClickListener { mainViewModel.onPrimaryActionClicked() }
        binding.fabWrapper.setOnClickListener { mainViewModel.onPrimaryActionClicked() }

        setupGroupTab()
        setupViewModel()
        SubscriptionUpdater.sync()
        GeoDownloaderCoordinator.sync(this)
        GeoDownloaderCoordinator.ensureGeoFilesInBackground(this)
        mainViewModel.refreshMainScreenWarnings()
        mainViewModel.reloadServerList()

        checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) {
        }

        val isTvDevice = isTvDevice()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            binding.fabWrapper.isFocusedByDefault = isTvDevice
        }
        if (isTvDevice) {
            binding.fabWrapper.post {
                binding.fabWrapper.requestFocus()
            }
        }

        binding.fabWrapper.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && event.action == KeyEvent.ACTION_DOWN) {
                val hasVisibleTabs = binding.tabGroup.isVisible &&
                    ::groupPagerAdapter.isInitialized && groupPagerAdapter.itemCount > 1
                return@setOnKeyListener tvFocusController.handleFabNavigateUp(hasVisibleTabs)
            }
            false
        }
    }

    private fun setupViewModel() {
        mainViewModel.mainScreenState.observe(this) { state ->
            renderMainScreen(state)
        }
        mainViewModel.mainScreenEffect.observe(this) { effect ->
            when (effect) {
                MainScreenEffect.RequestVpnPermissionForConnect -> {
                    requestVpnPermissionForConnect()
                    mainViewModel.consumeMainScreenEffect()
                }

                is MainScreenEffect.ShowConnectionCheckResultDialog -> {
                    showConnectionCheckResultDialog(effect.message)
                    mainViewModel.consumeMainScreenEffect()
                }

                null -> Unit
            }
        }
        mainViewModel.updateListAction.observe(this) {
            setupFocusNavigation(groupPagerAdapter.groups)
        }
        mainViewModel.startListenBroadcast()
    }

    private fun setupGroupTab() {
        val groups = mainViewModel.getSubscriptions(this)
        groupPagerAdapter.update(groups)

        tabMediator?.detach()
        tabMediator = TabLayoutMediator(binding.tabGroup, binding.viewPager) { tab, position ->
            groupPagerAdapter.groups.getOrNull(position)?.let {
                tab.text = it.remarks
                tab.tag = it.id
            }
        }.also { it.attach() }

        val targetIndex = groups.indexOfFirst { it.id == mainViewModel.subscriptionId }.takeIf { it >= 0 } ?: (groups.size - 1)
        binding.viewPager.setCurrentItem(targetIndex, false)

        binding.tabGroup.isVisible = false
        binding.viewPager.isVisible = false
        binding.viewPager.isFocusable = false

        setupFocusNavigation(groups)
    }

    private fun setupFocusNavigation(groups: List<*>) {
        tvFocusController.configureContentFocus(hasServers = false, hasTabs = false)
    }

    private fun focusCurrentServerList(): Boolean {
        val itemId = groupPagerAdapter.getItemId(binding.viewPager.currentItem)
        val fragment = supportFragmentManager.findFragmentByTag("f$itemId") as? GroupServerFragment
        return fragment?.focusFirstServer() == true
    }

    private fun startV2Ray() {
        if (MmkvManager.getSelectServer().isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        CoreServiceManager.startVService(this)
    }

    fun restartV2Ray() {
        if (mainViewModel.isRunning.value == true) {
            CoreServiceManager.stopVService(this)
        }
        lifecycleScope.launch {
            delay(500)
            startV2Ray()
        }
    }

    private fun requestVpnPermissionForConnect() {
        val intent = android.net.VpnService.prepare(this)
        if (intent == null) {
            mainViewModel.onPrimaryActionVpnPermissionGranted()
        } else {
            requestVpnPermission.launch(intent)
        }
    }

    private fun renderMainScreen(state: MainScreenUiState) {
        binding.tvMainStatus.text = state.statusText
        binding.tvMainPing.isVisible = !state.pingText.isNullOrBlank()
        binding.tvMainPing.text = state.pingText
        binding.tvSubscription.text = state.subscriptionText
        binding.btnMainAction.text = state.primaryButtonText
        binding.btnMainAction.isEnabled = state.isPrimaryButtonEnabled
        binding.btnConnectionCheck.isVisible = false
        binding.btnConnectionCheck.isEnabled = false
        binding.statusCircleProgress.isVisible = state.isAnimating
        binding.statusCircle.setBackgroundResource(
            when (state.tone) {
                MainScreenTone.OFFLINE -> R.drawable.bg_main_status_circle_offline
                MainScreenTone.ACTIVE -> R.drawable.bg_main_status_circle_active
                MainScreenTone.IN_PROGRESS -> R.drawable.bg_main_status_circle_progress
            }
        )
    }

    private fun showConnectionCheckResultDialog(message: String) {
        AlertDialog.Builder(this)
            .setTitle(R.string.main_screen_connection_dialog_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        mainViewModel.refreshMainScreenWarnings()
        refreshDrawerMenuState()
    }

    override fun onPause() {
        super.onPause()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        binding.toolbar.post {
            setupFocusNavigation(groupPagerAdapter.groups)
        }
        refreshDrawerMenuState()
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem) = when (item.itemId) {
        R.id.import_qrcode -> {
            importQRcode()
            true
        }

        R.id.import_clipboard -> {
            importClipboard()
            true
        }

        R.id.import_local -> {
            importConfigLocal()
            true
        }

        R.id.import_manually_policy_group -> {
            importManually(EConfigType.POLICYGROUP.value)
            true
        }

        R.id.import_manually_vmess -> {
            importManually(EConfigType.VMESS.value)
            true
        }

        R.id.import_manually_vless -> {
            importManually(EConfigType.VLESS.value)
            true
        }

        R.id.import_manually_ss -> {
            importManually(EConfigType.SHADOWSOCKS.value)
            true
        }

        R.id.import_manually_socks -> {
            importManually(EConfigType.SOCKS.value)
            true
        }

        R.id.import_manually_http -> {
            importManually(EConfigType.HTTP.value)
            true
        }

        R.id.import_manually_trojan -> {
            importManually(EConfigType.TROJAN.value)
            true
        }

        R.id.import_manually_wireguard -> {
            importManually(EConfigType.WIREGUARD.value)
            true
        }

        R.id.import_manually_hysteria2 -> {
            importManually(EConfigType.HYSTERIA2.value)
            true
        }

        R.id.export_all -> {
            exportAll()
            true
        }

        R.id.ping_all -> {
            toast(getString(R.string.connection_test_testing_count, mainViewModel.serversCache.count()))
            mainViewModel.testAllTcping()
            true
        }

        R.id.real_ping_all -> {
            toast(getString(R.string.connection_test_testing_count, mainViewModel.serversCache.count()))
            mainViewModel.testAllRealPing()
            true
        }

        R.id.service_restart -> {
            restartV2Ray()
            true
        }

        R.id.del_all_config -> {
            delAllConfig()
            true
        }

        R.id.del_duplicate_config -> {
            delDuplicateConfig()
            true
        }

        R.id.del_invalid_config -> {
            delInvalidConfig()
            true
        }

        R.id.sort_by_test_results -> {
            sortByTestResults()
            true
        }

        R.id.sub_update -> {
            importConfigViaSub()
            true
        }

        R.id.locate_selected_config -> {
            locateSelectedServer()
            true
        }

        else -> super.onOptionsItemSelected(item)
    }

    private fun importManually(createConfigType: Int) {
        if (createConfigType == EConfigType.POLICYGROUP.value) {
            startActivity(
                Intent()
                    .putExtra("subscriptionId", mainViewModel.subscriptionId)
                    .setClass(this, ServerGroupActivity::class.java)
            )
        } else {
            startActivity(
                Intent()
                    .putExtra("createConfigType", createConfigType)
                    .putExtra("subscriptionId", mainViewModel.subscriptionId)
                    .setClass(this, ServerActivity::class.java)
            )
        }
    }

    /**
     * import config from qrcode
     */
    private fun importQRcode(): Boolean {
        launchQRCodeScanner { scanResult ->
            if (scanResult != null) {
                importBatchConfig(scanResult)
            }
        }
        return true
    }

    /**
     * import config from clipboard
     */
    private fun importClipboard()
            : Boolean {
        try {
            val clipboard = Utils.getClipboard(this)
            importBatchConfig(clipboard)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import config from clipboard", e)
            return false
        }
        return true
    }

    private fun importBatchConfig(server: String?) {
        showLoading()

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val (count, countSub) = AngConfigManager.importBatchConfig(server, mainViewModel.subscriptionId, true)
                delay(500L)
                withContext(Dispatchers.Main) {
                    when {
                        count > 0 -> {
                            toast(getString(R.string.title_import_config_count, count))
                            mainViewModel.reloadServerList()
                        }

                        countSub > 0 -> setupGroupTab()
                        else -> toastError(R.string.toast_failure)
                    }
                    hideLoading()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    toastError(R.string.toast_failure)
                    hideLoading()
                }
                LogUtil.e(AppConfig.TAG, "Failed to import batch config", e)
            }
        }
    }

    /**
     * import config from local config file
     */
    private fun importConfigLocal(): Boolean {
        try {
            showFileChooser()
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to import config from local file", e)
            return false
        }
        return true
    }


    /**
     * import config from sub
     */
    fun importConfigViaSub(): Boolean {
        showLoading()

        lifecycleScope.launch(Dispatchers.IO) {
            val result = mainViewModel.updateConfigViaSubAll()
            delay(500L)
            launch(Dispatchers.Main) {
                if (result.successCount + result.failureCount + result.skipCount == 0) {
                    toast(R.string.title_update_subscription_no_subscription)
                } else if (result.successCount > 0 && result.failureCount + result.skipCount == 0) {
                    toast(getString(R.string.title_update_config_count, result.configCount))
                } else {
                    toast(
                        getString(
                            R.string.title_update_subscription_result,
                            result.configCount, result.successCount, result.failureCount, result.skipCount
                        )
                    )
                }
                if (result.configCount > 0) {
                    mainViewModel.reloadServerList()
                }
                hideLoading()
            }
        }
        return true
    }

    private fun exportAll() {
        showLoading()
        lifecycleScope.launch(Dispatchers.IO) {
            val ret = mainViewModel.exportAllServer()
            launch(Dispatchers.Main) {
                if (ret > 0)
                    toast(getString(R.string.title_export_config_count, ret))
                else
                    toastError(R.string.toast_failure)
                hideLoading()
            }
        }
    }

    private fun delAllConfig() {
        AlertDialog.Builder(this).setMessage(R.string.del_config_comfirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                showLoading()
                lifecycleScope.launch(Dispatchers.IO) {
                    val ret = mainViewModel.removeAllServer()
                    launch(Dispatchers.Main) {
                        mainViewModel.reloadServerList()
                        toast(getString(R.string.title_del_config_count, ret))
                        hideLoading()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                //do noting
            }
            .show()
    }

    private fun delDuplicateConfig() {
        AlertDialog.Builder(this).setMessage(R.string.del_config_comfirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                showLoading()
                lifecycleScope.launch(Dispatchers.IO) {
                    val ret = mainViewModel.removeDuplicateServer()
                    launch(Dispatchers.Main) {
                        mainViewModel.reloadServerList()
                        toast(getString(R.string.title_del_duplicate_config_count, ret))
                        hideLoading()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                //do noting
            }
            .show()
    }

    private fun delInvalidConfig() {
        AlertDialog.Builder(this).setMessage(R.string.del_invalid_config_comfirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                showLoading()
                lifecycleScope.launch(Dispatchers.IO) {
                    val ret = mainViewModel.removeInvalidServer()
                    launch(Dispatchers.Main) {
                        mainViewModel.reloadServerList()
                        toast(getString(R.string.title_del_config_count, ret))
                        hideLoading()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ ->
                //do noting
            }
            .show()
    }

    private fun sortByTestResults() {
        showLoading()
        lifecycleScope.launch(Dispatchers.IO) {
            mainViewModel.sortByTestResults()
            launch(Dispatchers.Main) {
                mainViewModel.reloadServerList()
                hideLoading()
            }
        }
    }

    /**
     * show file chooser
     */
    private fun showFileChooser() {
        launchFileChooser { uri ->
            if (uri == null) {
                return@launchFileChooser
            }

            readContentFromUri(uri)
        }
    }

    /**
     * read content from uri
     */
    private fun readContentFromUri(uri: Uri) {
        try {
            contentResolver.openInputStream(uri).use { input ->
                importBatchConfig(input?.bufferedReader()?.readText())
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to read content from URI", e)
        }
    }

    /**
     * Locates and scrolls to the currently selected server.
     * If the selected server is in a different group, automatically switches to that group first.
     */
    private fun locateSelectedServer() {
        val targetSubscriptionId = mainViewModel.findSubscriptionIdBySelect()
        if (targetSubscriptionId.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }

        val targetGroupIndex = groupPagerAdapter.groups.indexOfFirst { it.id == targetSubscriptionId }
        if (targetGroupIndex < 0) {
            toast(R.string.toast_server_not_found_in_group)
            return
        }

        // Switch to target group if needed, then scroll to the server
        if (binding.viewPager.currentItem != targetGroupIndex) {
            binding.viewPager.setCurrentItem(targetGroupIndex, true)
            binding.viewPager.postDelayed({ scrollToSelectedServer(targetGroupIndex) }, 1000)
        } else {
            scrollToSelectedServer(targetGroupIndex)
        }
    }

    /**
     * Scrolls to the selected server in the specified fragment.
     * @param groupIndex The index of the group/fragment to scroll in
     */
    private fun scrollToSelectedServer(groupIndex: Int) {
        val itemId = groupPagerAdapter.getItemId(groupIndex)
        val fragment = supportFragmentManager.findFragmentByTag("f$itemId") as? GroupServerFragment

        if (fragment?.isAdded == true && fragment.view != null) {
            fragment.scrollToSelectedServer()
        } else {
            toast(R.string.toast_fragment_not_available)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (tvFocusController.handleDrawerHorizontalNavigation(keyCode, currentFocus)) {
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            moveTaskToBack(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }


    override fun onNavigationItemSelected(item: MenuItem): Boolean {
        // Handle navigation view item clicks here.
        when (item.itemId) {
            R.id.per_app_proxy_settings -> requestActivityLauncher.launch(Intent(this, PerAppProxyActivity::class.java))
            R.id.advanced_settings -> requestActivityLauncher.launch(Intent(this, SettingsActivity::class.java))
            R.id.geo_files -> requestActivityLauncher.launch(Intent(this, UserAssetActivity::class.java))
            R.id.diagnostics -> requestActivityLauncher.launch(Intent(this, DiagnosticsActivity::class.java))
            R.id.routing_setting -> showRoutingModeSelector()
            R.id.autostart_vpn -> showAutostartSelector()
            R.id.check_for_update -> {
                if (mainViewModel.isMockBackendConfigSupported()) {
                    showMockBackendConfigSelector()
                } else {
                    toast(R.string.menu_update_stub)
                }
            }
        }

        binding.drawerLayout.closeDrawer(GravityCompat.START)
        return true
    }

    override fun onDestroy() {
        tvFocusController.detach()
        tabMediator?.detach()
        super.onDestroy()
    }

    private fun isTvDevice(): Boolean {
        val currentUiMode = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
        return currentUiMode == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature("android.hardware.type.television")
    }

    private fun showRoutingModeSelector() {
        val modes = arrayOf(
            RoutingMode.DISABLED,
            RoutingMode.RU1,
            RoutingMode.RU2,
            RoutingMode.RU3
        )
        val labels = modes.map { mainViewModel.getCurrentRoutingModeLabelFor(it) }.toTypedArray()
        val checkedItem = modes.indexOf(mainViewModel.getCurrentRoutingMode())
        AlertDialog.Builder(this)
            .setTitle(R.string.menu_routing_selector_title)
            .setSingleChoiceItems(labels, checkedItem) { dialog, which ->
                dialog.dismiss()
                applyRoutingModeSelection(modes[which])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun applyRoutingModeSelection(mode: RoutingMode) {
        showLoading()
        lifecycleScope.launch(Dispatchers.IO) {
            if (RoutingModeManager.requiresGeoFiles(mode)) {
                GeoDownloaderCoordinator.ensureGeoFiles(this@MainActivity)
            }
            val result = mainViewModel.applyRoutingMode(mode)
            withContext(Dispatchers.Main) {
                refreshDrawerMenuState()
                if (result is RoutingModeApplyResult.Success && mainViewModel.isRunning.value == true) {
                    restartV2Ray()
                }
                hideLoading()
            }
        }
    }

    private fun showAutostartSelector() {
        val labels = arrayOf(
            getString(R.string.menu_toggle_enabled),
            getString(R.string.menu_toggle_disabled)
        )
        val checkedItem = if (mainViewModel.isVpnAutostartEnabled()) 0 else 1
        AlertDialog.Builder(this)
            .setTitle(R.string.menu_autostart_selector_title)
            .setSingleChoiceItems(labels, checkedItem) { dialog, which ->
                mainViewModel.setVpnAutostartEnabled(which == 0)
                refreshDrawerMenuState()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun refreshDrawerMenuState() {
        val menu = binding.navView.menu
        menu.findItem(R.id.check_for_update)?.title = if (mainViewModel.isMockBackendConfigSupported()) {
            getString(R.string.menu_item_mock_backend_config)
        } else {
            getString(R.string.update_check_for_update)
        }
        menu.findItem(R.id.routing_setting)?.title = getString(
            R.string.menu_subtitle_format,
            getString(R.string.menu_item_routing),
            mainViewModel.getCurrentRoutingModeLabel()
        )
        menu.findItem(R.id.geo_files)?.title = getString(
            R.string.menu_subtitle_format,
            getString(R.string.geo_files_screen_title),
            getString(
                if (GeoFilesManager.getStatus(this).hasAllFiles) {
                    R.string.geo_files_status_available
                } else {
                    R.string.geo_files_status_missing
                }
            )
        )
        menu.findItem(R.id.autostart_vpn)?.title = getString(
            R.string.menu_subtitle_format,
            getString(R.string.menu_item_autostart_vpn),
            mainViewModel.getAutostartLabel()
        )
        menu.findItem(R.id.version_placeholder)?.title = getString(
            R.string.menu_subtitle_format,
            getString(R.string.menu_item_version),
            mainViewModel.getAppVersionLabel()
        )
    }

    private fun showMockBackendConfigSelector() {
        val mockConfigs = mainViewModel.listMockBackendConfigs()
        if (mockConfigs.isEmpty()) {
            toast(R.string.mock_backend_config_missing)
            return
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.mock_backend_config_selector_title)
            .setItems(mockConfigs.toTypedArray()) { dialog, which ->
                val selectedFile = mockConfigs[which]
                dialog.dismiss()
                showLoading()
                lifecycleScope.launch {
                    val message = runCatching {
                        mainViewModel.applyMockBackendConfig(selectedFile)
                    }.getOrElse {
                        getString(R.string.mock_backend_config_failed, selectedFile, it.message ?: getString(R.string.toast_failure))
                    }
                    setupGroupTab()
                    refreshDrawerMenuState()
                    hideLoading()
                    toast(message)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
