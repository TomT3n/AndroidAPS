package app.aaps

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import app.aaps.appshell.AapsAppRoot
import app.aaps.appshell.navigation.AppRoute
import app.aaps.appshell.navigation.ElementNavigator
import app.aaps.appshell.navigation.appNavGraph
import app.aaps.appshell.navigation.handleNotificationAction
import app.aaps.appshell.navigation.handleQuickLaunchAction
import app.aaps.appshell.navigation.handleSearchResultClick
import app.aaps.core.interfaces.alerts.AlertSound
import app.aaps.core.interfaces.bgQualityCheck.BgQualityCheck
import app.aaps.core.interfaces.clientcontrol.ClientControlActionDispatcher
import app.aaps.core.interfaces.configuration.Config
import app.aaps.core.interfaces.configuration.ConfigBuilder
import app.aaps.core.interfaces.constraints.Objectives
import app.aaps.core.interfaces.db.PersistenceLayer
import app.aaps.core.interfaces.logging.AAPSLogger
import app.aaps.core.interfaces.logging.LTag
import app.aaps.core.interfaces.maintenance.FileListProvider
import app.aaps.core.interfaces.navigation.ElementType
import app.aaps.core.interfaces.notifications.AlarmSound
import app.aaps.core.interfaces.notifications.NotificationId
import app.aaps.core.interfaces.notifications.NotificationManager
import app.aaps.core.interfaces.overview.graph.OverviewDataCache
import app.aaps.core.interfaces.plugin.ActivePlugin
import app.aaps.core.interfaces.plugin.PluginBase
import app.aaps.core.interfaces.plugin.PluginPermissions
import app.aaps.core.interfaces.profile.ProfileUtil
import app.aaps.core.interfaces.protection.ExportPasswordDataStore
import app.aaps.core.interfaces.protection.PasswordCheck
import app.aaps.core.interfaces.protection.ProtectionCheck
import app.aaps.core.interfaces.protection.ProtectionResult
import app.aaps.core.interfaces.pump.BolusProgressData
import app.aaps.core.interfaces.queue.CommandQueue
import app.aaps.core.interfaces.resources.ResourceHelper
import app.aaps.core.interfaces.rx.bus.RxBus
import app.aaps.core.interfaces.rx.events.EventShowDialog
import app.aaps.core.interfaces.rx.events.EventShowSnackbar
import app.aaps.core.interfaces.sync.NsClient
import app.aaps.core.interfaces.ui.IconsProvider
import app.aaps.core.interfaces.ui.SnackbarHostPresence
import app.aaps.core.interfaces.ui.UiInteraction
import app.aaps.core.interfaces.ui.UiRestart
import app.aaps.core.interfaces.utils.DateUtil
import app.aaps.core.interfaces.utils.DecimalFormatter
import app.aaps.core.interfaces.utils.fabric.FabricPrivacy
import app.aaps.core.keys.BooleanKey
import app.aaps.core.keys.StringKey
import app.aaps.core.keys.interfaces.Preferences
import app.aaps.core.keys.interfaces.VisibilityContext
import app.aaps.core.objects.crypto.CryptoUtil
import app.aaps.core.ui.compose.FallbackViewModelFactory
import app.aaps.core.ui.compose.LocalAppFont
import app.aaps.core.ui.compose.MetroAppCompatActivity
import app.aaps.core.ui.compose.MetroViewModelFactoryOwner
import app.aaps.core.ui.compose.navigation.NavigationRequest
import app.aaps.core.utils.isRunningRealPumpTest
import app.aaps.implementation.alerts.AndroidAlertPlatform
import app.aaps.implementation.plugin.PluginPermissionsImpl
import app.aaps.implementation.protection.BiometricCheck
import app.aaps.plugins.automation.AutomationRuntime
import app.aaps.plugins.configuration.setupwizard.SWDefinition
import app.aaps.plugins.constraints.objectives.ObjectivesPlugin
import app.aaps.plugins.dexcomg7.DexcomG7Home
import app.aaps.plugins.dexcomg7.DexcomG7Plugin
import app.aaps.plugins.sync.tidepool.TidepoolPlugin
import app.aaps.settingsstore.AndroidStorage
import app.aaps.settingsstore.SettingsUnreadableActivity
import app.aaps.ui.compose.appFont
import app.aaps.ui.compose.alertKinds.openAlarmOverOtherAppsPage
import app.aaps.ui.compose.configuration.ConfigurationViewModel
import app.aaps.ui.compose.insulinManagement.InsulinManagementViewModel
import app.aaps.ui.compose.loopSheet.LoopActionViewModel
import app.aaps.ui.compose.main.AppLockGate
import app.aaps.ui.compose.main.AppLockState
import app.aaps.ui.compose.main.MainViewModel
import app.aaps.ui.compose.maintenance.ImportSource
import app.aaps.ui.compose.maintenance.ImportViewModel
import app.aaps.ui.compose.maintenance.MaintenanceViewModel
import app.aaps.ui.compose.manageSheet.ManageViewModel
import app.aaps.ui.compose.overview.chips.ChipsViewModel
import app.aaps.ui.compose.overview.graphs.GraphViewModel
import app.aaps.ui.compose.overview.statusLights.StatusViewModel
import app.aaps.ui.compose.permissionsSheet.PermissionsSheet
import app.aaps.ui.compose.permissionsSheet.PermissionsSideEffect
import app.aaps.ui.compose.permissionsSheet.PermissionsViewModel
import app.aaps.ui.compose.profileManagement.viewmodels.ProfileEditorViewModel
import app.aaps.ui.compose.profileManagement.viewmodels.ProfileHelperViewModel
import app.aaps.ui.compose.profileManagement.viewmodels.ProfileManagementViewModel
import app.aaps.ui.compose.quickLaunch.QuickLaunchAction
import app.aaps.ui.compose.quickWizard.viewmodels.QuickWizardManagementViewModel
import app.aaps.ui.compose.runningMode.RunningModeManagementViewModel
import app.aaps.ui.compose.scenesSheet.ScenesViewModel
import app.aaps.ui.compose.siteRotationDialog.viewModels.SiteRotationManagementViewModel
import app.aaps.ui.compose.stats.viewmodels.StatsViewModel
import app.aaps.ui.compose.tempTarget.TempTargetManagementViewModel
import app.aaps.ui.compose.treatments.viewmodels.TreatmentsViewModel
import app.aaps.ui.compose.treatmentsSheet.TreatmentViewModel
import app.aaps.ui.search.BuiltInSearchables
import app.aaps.ui.search.SearchIndexEntry
import app.aaps.ui.search.SearchViewModel
import app.aaps.webui.ReportActivity
import app.aaps.webui.SplitDose
import app.aaps.webui.WebUi
import app.aaps.webui.WebUiController
import app.aaps.webui.WebUiPage
import dev.zacsweers.metro.Inject
import io.reactivex.rxjava3.disposables.CompositeDisposable
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import app.aaps.core.ui.R as CoreUiR

class ComposeMainActivity : MetroAppCompatActivity() {

    @Inject lateinit var rxBus: RxBus
    @Inject lateinit var snackbarHostPresence: SnackbarHostPresence
    @Inject lateinit var rh: ResourceHelper
    @Inject lateinit var aapsLogger: AAPSLogger
    @Inject lateinit var preferences: Preferences
    @Inject lateinit var uiRestart: UiRestart
    @Inject lateinit var decimalFormatter: DecimalFormatter
    @Inject lateinit var iconsProvider: IconsProvider
    @Inject lateinit var uiInteraction: UiInteraction
    @Inject lateinit var fabricPrivacy: FabricPrivacy
    @Inject lateinit var protectionCheck: ProtectionCheck
    @Inject lateinit var passwordCheck: PasswordCheck
    @Inject lateinit var cryptoUtil: CryptoUtil
    @Inject lateinit var exportPasswordDataStore: ExportPasswordDataStore
    @Inject lateinit var activePlugin: ActivePlugin
    @Inject lateinit var pluginPermissions: PluginPermissions
    @Inject lateinit var nsClient: NsClient
    @Inject lateinit var clientControlActionDispatcher: ClientControlActionDispatcher
    @Inject lateinit var automationRuntime: AutomationRuntime
    @Inject lateinit var configBuilder: ConfigBuilder
    @Inject lateinit var swDefinition: SWDefinition
    @Inject lateinit var config: Config
    @Inject lateinit var profileUtil: ProfileUtil
    @Inject lateinit var visibilityContext: VisibilityContext
    @Inject lateinit var persistenceLayer: PersistenceLayer
    @Inject lateinit var prefFileList: FileListProvider
    @Inject lateinit var notificationManager: NotificationManager
    @Inject lateinit var alertPlatform: AndroidAlertPlatform
    @Inject lateinit var dateUtil: DateUtil
    @Inject lateinit var builtInSearchables: BuiltInSearchables
    @Inject lateinit var bolusProgressData: BolusProgressData
    @Inject lateinit var commandQueue: CommandQueue
    @Inject lateinit var bgQualityCheck: BgQualityCheck
    @Inject lateinit var objectives: Objectives
    @Inject lateinit var graphViewModelFactory: GraphViewModel.Factory
    @Inject lateinit var chipsViewModelFactory: ChipsViewModel.Factory
    @Inject lateinit var overviewDataCache: OverviewDataCache
    @Inject lateinit var webUiController: WebUiController
    @Inject lateinit var splitDose: SplitDose

    private var accessTree: ActivityResultLauncher<Uri?>? = null
    private var requestMultiplePermissions: ActivityResultLauncher<Array<String>>? = null
    private var onPermissionResultDenied: ((List<String>) -> Unit)? = null

    /** Set when this activity is recreated because of a `UiRestart` request, so its view models go too. */
    private var rebuildingForRestart = false

    /**
     * The factory `by viewModels()` uses.
     */
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = FallbackViewModelFactory(
            primary = (applicationContext as MetroViewModelFactoryOwner).metroViewModelFactory,
            // Anything the graph does not contribute still has to be buildable. AndroidX creates its
            // own view models through this activity - BiometricPrompt makes a BiometricViewModel -
            // and handing out the Metro factory alone made that throw, taking the biometric prompt
            // down and with it the Configuration screen and profile editing.
            fallback = super.defaultViewModelProviderFactory
        )

    // View models, built by Metro - each carries @ContributesIntoMap and @ViewModelKey.
    private val mainViewModel: MainViewModel by viewModels()
    private val manageViewModel: ManageViewModel by viewModels()
    private val maintenanceViewModel: MaintenanceViewModel by viewModels()
    private val statusViewModel: StatusViewModel by viewModels()
    private val treatmentViewModel: TreatmentViewModel by viewModels()
    private val scenesViewModel: ScenesViewModel by viewModels()
    private val loopActionViewModel: LoopActionViewModel by viewModels()
    private val graphViewModel: GraphViewModel by viewModels {
        viewModelFactory { initializer { graphViewModelFactory.create(overviewDataCache, fullWindow = false) } }
    }
    private val chipsViewModel: ChipsViewModel by viewModels {
        viewModelFactory { initializer { chipsViewModelFactory.create(overviewDataCache) } }
    }
    private val treatmentsViewModel: TreatmentsViewModel by viewModels()
    private val insulinManagementViewModel: InsulinManagementViewModel by viewModels()
    private val tempTargetManagementViewModel: TempTargetManagementViewModel by viewModels()
    private val quickWizardManagementViewModel: QuickWizardManagementViewModel by viewModels()
    private val statsViewModel: StatsViewModel by viewModels()
    private val profileHelperViewModel: ProfileHelperViewModel by viewModels()
    private val profileEditorViewModel: ProfileEditorViewModel by viewModels()
    private val profileManagementViewModel: ProfileManagementViewModel by viewModels()
    private val runningModeManagementViewModel: RunningModeManagementViewModel by viewModels()
    private val importViewModel: ImportViewModel by viewModels()
    private val searchViewModel: SearchViewModel by viewModels()
    private val permissionsViewModel: PermissionsViewModel by viewModels()
    private val configurationViewModel: ConfigurationViewModel by viewModels()
    private val siteRotationManagementViewModel: SiteRotationManagementViewModel by viewModels()

    private var navController: NavHostController? = null
    private val _autoShowNotifications = mutableStateOf(false)
    private val disposable = CompositeDisposable()

    override fun onCreate(savedInstanceState: Bundle?) {
        if (AndroidStorage.failure != null) {
            // The settings cannot be opened, and AAPS is not started. This activity is not injected then (see
            // MainApp.injectMembers): it only hands over. finish() here skips onStart and onResume.
            super.onCreate(savedInstanceState)
            startActivity(Intent(this, SettingsUnreadableActivity::class.java))
            finish()
            return
        }
        // Recreated in another language: the one picked in AAPS (Android 13 and newer), or the phone's while AAPS
        // follows it. Android recreates this screen itself then, and keeps the view models, with the text they built in
        // the old language. So they go. Before super.onCreate, so that none is made from the old store first.
        if (savedInstanceState != null && savedInstanceState.getString(STATE_LANGUAGE) != resources.configuration.locales.toLanguageTags())
            viewModelStore.clear()
        // Bar icon color is kept in sync with the AAPS-effective theme reactively
        // from inside AapsTheme via a SideEffect on WindowInsetsControllerCompat,
        // so a plain enableEdgeToEdge() here is enough.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Other apps may not draw over AAPS: an overlay could hide what a tap really does, for example on a bolus
        // confirmation. It also covers the dialogs, because this window stays visible under them. System and
        // accessibility overlays still show. Needs HIDE_OVERLAY_WINDOWS.
        window.setHideOverlayWindows(true)

        // Activity result launchers (from base class)
        accessTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            uri?.let {
                val lastPathSegment = uri.lastPathSegment ?: ""
                val pathAfterColon = if (lastPathSegment.contains(":")) lastPathSegment.substringAfterLast(":") else lastPathSegment
                val directoryName = pathAfterColon.substringAfterLast("/", pathAfterColon)
                val managedSubdirectories = listOf("preferences", "extra", "exports", "temp")
                if (managedSubdirectories.any { it.equals(directoryName, ignoreCase = true) }) {
                    rxBus.send(
                        EventShowDialog.Error(
                            title = rh.gs(app.aaps.plugins.configuration.R.string.warning_wrong_directory_selected),
                            message = rh.gs(app.aaps.plugins.configuration.R.string.warning_wrong_directory_message, directoryName)
                        )
                    )
                    return@registerForActivityResult
                }
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                preferences.put(StringKey.AapsDirectoryUri, uri.toString())
            }
        }
        requestMultiplePermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val denied = mutableListOf<String>()
            permissions.entries.forEach {
                aapsLogger.info(LTag.CORE, "Permission ${it.key} ${it.value}")
                if (!it.value) denied.add(it.key)
            }
            if (denied.isNotEmpty()) onPermissionResultDenied?.invoke(denied)
            updateButtons()
        }

        onPermissionResultDenied = { denied ->
            permissionsViewModel.onPermissionsDenied(
                deniedPermissions = denied,
                canShowRationale = { ActivityCompat.shouldShowRequestPermissionRationale(this, it) }
            )
        }

        observePreferences()

        setContent {
            MainContent()
        }
    }

    @Composable
    private fun MainContent() {
        // LocalActivity, not a cast of LocalContext: that context is usually a ContextWrapper, where
        // `as? FragmentActivity` is null - and then the biometric prompt cannot be shown at all.
        // Read here so the prompt lambdas below can capture it; the shared host no longer takes one.
        val activity = LocalActivity.current as? FragmentActivity
        CompositionLocalProvider(LocalAppFont provides appFont) {
        AapsAppRoot(
            config = config,
            preferences = preferences,
            dateUtil = dateUtil,
            decimalFormatter = decimalFormatter,
            profileUtil = profileUtil,
            passwordHasher = cryptoUtil,
            passwordCheck = passwordCheck,
            protectionCheck = protectionCheck,
            // The biometric prompt is the only platform-specific part of protection. The host used
            // to be handed the activity; it captures it here instead, which is what let the host
            // itself move to commonMain.
            showBiometricSimple = { title, onSuccess, onFallback, onCancel ->
                if (activity != null) BiometricCheck.biometricPromptSimple(activity, title, rxBus, onSuccess, onFallback, onCancel)
                else onFallback()
            },
            exportPasswordDataStore = exportPasswordDataStore,
            visibilityContext = visibilityContext,
            nsClient = nsClient,
            rxBus = rxBus,
            snackbarHostPresence = snackbarHostPresence,
            clientControlActionDispatcher = clientControlActionDispatcher,
            bolusProgressData = bolusProgressData,
            commandQueue = commandQueue,
            // The two per-build bitmaps the shared root cannot paint itself.
            appIcon = { modifier -> Image(painterResource(iconsProvider.getIcon()), null, modifier) },
            splashLogo = { modifier -> Image(painterResource(CoreUiR.drawable.splash_logo), null, modifier) },
            // The Activity keeps a reference so an incoming intent can route without the composition.
            onNavControllerReady = { navController = it },
            onClose = { finish() },
            // An instrumented pump test starts with an empty preference store, so without this every
            // one of them would open the wizard instead of the screen it means to drive. The check is
            // androidMain only, which is why the shared root takes it as a parameter.
            suppressSetupWizard = isRunningRealPumpTest(),
            homeShowsBolus = true,
            // A dose in parts ends as a whole
            onStopBolus = splitDose::stop,
            content = { navController -> AppContent(navController) }
        )
        }
    }

    @SuppressLint("BatteryLife")
    @Composable
    private fun AppContent(navController: NavHostController) {
        // Trigger initial refresh when app content first appears (after init completes)
        LaunchedEffect(Unit) {
            refreshOnResume()
            (application as? MainApp)?.resetPassword?.let(::confirmPasswordReset)
        }

        // The first-run setup wizard used to be opened here, which is why only Android ever offered
        // it. It is in `AapsAppRoot` now, so desktop and iOS get it too; this shell only says when to
        // keep it shut - see `suppressSetupWizard` where AapsAppRoot is called below.

        // Permissions bottom sheet
        val permState by permissionsViewModel.uiState.collectAsStateWithLifecycle()

        // Sheet-scoped snackbar state (separate from the root host so messages
        // triggered from the permissions flow render inside the modal sheet,
        // and never duplicate on the activity's root host).
        val permissionsSnackbarHostState = remember { SnackbarHostState() }

        LaunchedEffect(Unit) {
            permissionsViewModel.sideEffect.collect { effect ->
                when (effect) {
                    is PermissionsSideEffect.RequestPermissions ->
                        requestMultiplePermissions?.launch(effect.permissions.toTypedArray())

                    is PermissionsSideEffect.LaunchSpecialPermission ->
                        when {
                            effect.group.permissions.contains(Manifest.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) ->
                                try {
                                    startActivity(
                                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                            data = "package:$packageName".toUri()
                                        }
                                    )
                                } catch (_: ActivityNotFoundException) {
                                    permissionsSnackbarHostState.showSnackbar(getString(app.aaps.plugins.configuration.R.string.alert_dialog_permission_battery_optimization_failed))
                                }

                            effect.group.permissions.contains(PluginPermissionsImpl.PERMISSION_SELECT_DIRECTORY)        ->
                                try {
                                    accessTree?.launch(null)
                                } catch (_: Exception) {
                                    permissionsSnackbarHostState.showSnackbar(getString(app.aaps.ui.R.string.permission_directory_picker_error))
                                }

                            effect.group.permissions.contains(Manifest.permission.POST_NOTIFICATIONS)                   ->
                                startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                        putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                                    }
                                )

                            effect.group.permissions.contains(Manifest.permission.SCHEDULE_EXACT_ALARM)                 ->
                                // Every user can get here now, not only EOPatch users. If a ROM has no screen
                                // for this intent, open the app's own settings page instead of crashing.
                                try {
                                    startActivity(
                                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                            data = "package:$packageName".toUri()
                                        }
                                    )
                                } catch (_: ActivityNotFoundException) {
                                    val _ = runCatching {
                                        startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                                data = "package:$packageName".toUri()
                                            }
                                        )
                                    }
                                }

                            effect.group.permissions.contains(PluginPermissionsImpl.PERMISSION_NOTIFICATION_LISTENER)   ->
                                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

                            // The same page as the setting under Alerts
                            effect.group.permissions.contains(Manifest.permission.SYSTEM_ALERT_WINDOW)                  ->
                                openAlarmOverOtherAppsPage(this@ComposeMainActivity)
                        }

                    is PermissionsSideEffect.ShowError ->
                        permissionsSnackbarHostState.showSnackbar(effect.message)

                    is PermissionsSideEffect.PermanentlyDenied -> {
                        val result = permissionsSnackbarHostState.showSnackbar(
                            message = getString(app.aaps.ui.R.string.permission_denied_go_to_settings),
                            actionLabel = getString(app.aaps.ui.R.string.permission_open_settings),
                        )
                        if (result == SnackbarResult.ActionPerformed) {
                            startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = "package:$packageName".toUri()
                                }
                            )
                        }
                    }
                }
            }
        }

        // A sheet is a window of its own, so the lock cover cannot hide it
        if (permState.showSheet && appLock.value == AppLockState.OPEN) {
            PermissionsSheet(
                items = permState.items,
                snackbarHostState = permissionsSnackbarHostState,
                onRequestPermission = { permissionsViewModel.requestPermission(it) },
                onDecline = { permissionsViewModel.decline(it) },
                onDismiss = { permissionsViewModel.dismissSheet() }
            )
        }

        AppLockGate(
            state = appLock.value,
            refusedMessage = stringResource(R.string.authorizationfailed),
            onRefused = { finish() }
        ) {
            AppNavHost(navController)
        }
    }

    @Composable
    private fun AppNavHost(navController: NavHostController) {
        NavHost(
            navController = navController,
            startDestination = AppRoute.Main.route,
            modifier = Modifier.background(MaterialTheme.colorScheme.background),
            // One screen lies on top of the other and is pushed in and out, as on the phone itself. A fade would show both at once
            enterTransition = { slideInHorizontally(tween(SCREEN_MS, easing = FastOutSlowInEasing)) { it } },
            exitTransition = { ExitTransition.KeepUntilTransitionsFinished },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { slideOutHorizontally(tween(SCREEN_MS, easing = FastOutSlowInEasing)) { it } }
        ) {
            appNavGraph(
                navController = navController,
                insulinManagementViewModel = insulinManagementViewModel,
                profileManagementViewModel = profileManagementViewModel,
                profileEditorViewModel = profileEditorViewModel,
                profileHelperViewModel = profileHelperViewModel,
                tempTargetManagementViewModel = tempTargetManagementViewModel,
                quickWizardManagementViewModel = quickWizardManagementViewModel,
                runningModeManagementViewModel = runningModeManagementViewModel,
                importViewModel = importViewModel,
                configurationViewModel = configurationViewModel,
                treatmentsViewModel = treatmentsViewModel,
                statsViewModel = statsViewModel,
                siteRotationManagementViewModel = siteRotationManagementViewModel,
                graphViewModel = graphViewModel,
                chipsViewModel = chipsViewModel,
                swDefinition = swDefinition,
                rxBus = rxBus,
                activePlugin = activePlugin,
                pluginPermissions = pluginPermissions,
                automationRuntime = automationRuntime,
                preferences = preferences,
                rh = rh,
                builtInSearchables = builtInSearchables,
                configBuilder = configBuilder,
                prefFileList = prefFileList,
                persistenceLayer = persistenceLayer,
                visibilityContext = visibilityContext,
                onNavigationRequest = { request, nc -> handleNavigationRequest(request, nc) },
                onShowDeliveryError = { comment, title ->
                    uiInteraction.runAlarm(UiInteraction.KEY_COMMAND_FAILED, comment, rh.gs(title), AlarmSound.BOLUS_ERROR)
                },
                withProtection = { protection, action -> navigator(navController).guarded(protection, action) },
                requestEditModeAuthorization = { onGranted ->
                    protectionCheck.requestAuthorization(ProtectionCheck.Protection.PREFERENCES) { result ->
                        if (result.grantedLevel != null) onGranted()
                    }
                },
                onRefreshPermissions = { permissionsViewModel.refresh() },
                onExecuteQuickWizard = { guid -> mainViewModel.executeQuickWizard(guid) },
                onRequestDirectoryAccess = {
                    try {
                        accessTree?.launch(null)
                    } catch (_: Exception) {
                    }
                },
                onRequestPermission = { group -> permissionsViewModel.requestPermission(group) },
                overview = {
                    val page = homePage ?: WebUiPage(this@ComposeMainActivity, lifecycleScope, webUiController, webUiHost(navController)).also { homePage = it }
                    WebUi(page = page, controller = webUiController)
                },
            )
        }
    }


    private var homePage: WebUiPage? = null

    private var pickedSound: CompletableDeferred<AlertSound?>? = null
    private val soundPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
        pickedSound?.complete(uri?.let { AlertSound.Ringtone(it.toString(), RingtoneManager.getRingtone(this, it)?.getTitle(this) ?: "Lyd fra telefonen") })
        pickedSound = null
    }

    private var pickedFiles: CompletableDeferred<List<Uri>>? = null
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { files ->
        pickedFiles?.complete(files)
        pickedFiles = null
    }

    private var pickedPicture: CompletableDeferred<Uri?>? = null
    private val picturePicker = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        pickedPicture?.complete(uri)
        pickedPicture = null
    }

    /** Small enough for the page, turned the right way up, and with its transparent parts. */
    private fun readPicture(uri: Uri): String? = runCatching {
        val picture = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            val shrink = minOf(1f, PICTURE_SIZE / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * shrink).toInt().coerceAtLeast(1), (info.size.height * shrink).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val bytes = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }.toByteArray()
        "data:image/webp;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }.onFailure { aapsLogger.error(LTag.UI, "The picture cannot be read", it) }.getOrNull()

    private fun readPicked(uri: Uri): WebUiController.PickedFile {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
        if (contentResolver.getType(uri) == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)) {
            // Android can read the text of a PDF from version 15 on
            val pages = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) emptyList()
            else contentResolver.openFileDescriptor(uri, "r")?.use { file ->
                PdfRenderer(file).use { pdf -> (0 until pdf.pageCount).map { index -> pdf.openPage(index).use { page -> page.textContents.joinToString("\n") { it.text } } } }
            }.orEmpty()
            return WebUiController.PickedFile(name, ByteArray(0), pages)
        }
        // Some apps give a file without a name
        val content = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
        val zipped = content.size > 1 && content[0] == 'P'.code.toByte() && content[1] == 'K'.code.toByte()
        return WebUiController.PickedFile(if (zipped) "export.zip" else name, content, pages = null)
    }

    /** What the home page asks this activity to do: a fingerprint, another screen, a permission. */
    private fun webUiHost(navController: NavHostController) = object : WebUiController.Host {

        override suspend fun confirmIdentity(): Boolean = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                val answer = { granted: Boolean -> if (continuation.isActive) continuation.resume(granted) }
                // Without a finger or a face on this phone, or when the user prefers it: the master password. Without
                // one there is nothing to ask for, and the answer is no
                val password = {
                    if (preferences.get(StringKey.ProtectionMasterPassword).isEmpty()) answer(false)
                    else protectionCheck.requestAuthorization(ProtectionCheck.Protection.MASTER) { result -> answer(result.grantedLevel == ProtectionCheck.Protection.MASTER) }
                }
                BiometricCheck.biometricPromptSimple(
                    this@ComposeMainActivity, getString(R.string.home_confirm_identity), rxBus,
                    onSuccess = { answer(true) }, onFallback = { password() }, onCancel = { answer(false) }
                )
            }
        }

        override fun open(screen: String) {
            when (screen) {
                "g7"       -> openPlugin(navController) { it is DexcomG7Plugin }
                "g7ny"     -> {
                    activePlugin.getPluginsList().filterIsInstance<DexcomG7Home>().firstOrNull()?.startRequested = true
                    openPlugin(navController) { it is DexcomG7Plugin }
                }
                "pod"      -> openPlugin(navController) { it === activePlugin.activePumpInternal }
                "mal"      -> openPlugin(navController) { it is ObjectivesPlugin }
                "tidepool" -> openPlugin(navController) { it is TidepoolPlugin }
                "import"   -> navController.navigate(AppRoute.ImportSettings.createRoute(ImportSource.LOCAL.name))
                "passord"  -> navController.navigate(AppRoute.Preferences.route)
                "varsler"  -> phoneSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                "ikkeforstyrr" -> phoneSettings(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS))
                "volum"    -> phoneSettings(Intent(Settings.ACTION_SOUND_SETTINGS))
            }
        }

        /** Not every phone has each page: then the settings themselves. */
        private fun phoneSettings(page: Intent) = try {
            startActivity(page)
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }

        override fun requestPermission(index: Int) {
            pluginPermissions.collectAllPermissions().getOrNull(index)?.let { permissionsViewModel.requestPermission(it) }
        }

        override fun requestNotificationAccess() = startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

        override suspend fun pickSound(): AlertSound? = withContext(Dispatchers.Main) {
            val answer = CompletableDeferred<AlertSound?>()
            pickedSound?.complete(null)
            pickedSound = answer
            soundPicker.launch(
                Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
            )
            answer.await()
        }

        override suspend fun pickFiles(): List<WebUiController.PickedFile> {
            val answer = CompletableDeferred<List<Uri>>()
            withContext(Dispatchers.Main) {
                pickedFiles?.complete(emptyList())
                pickedFiles = answer
                filePicker.launch(arrayOf("*/*"))
            }
            return answer.await().let { files -> withContext(Dispatchers.IO) { files.map(::readPicked) } }
        }

        override suspend fun share(name: String, content: String) {
            val file = withContext(Dispatchers.IO) {
                // Only the newest one stays in the cache
                val folder = File(cacheDir, "backup").apply { deleteRecursively(); mkdirs() }
                File(folder, name).apply { writeText(content) }
            }
            val address = FileProvider.getUriForFile(this@ComposeMainActivity, "$packageName.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(name, address)
            withContext(Dispatchers.Main) { startActivity(Intent.createChooser(send, name)) }
        }

        override fun showReport(report: String) = ReportActivity.show(this@ComposeMainActivity, report)

        override fun turnBluetoothOn() = startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))

        // The theme of the other screens follows the setting by itself
        override fun setTheme() = Unit

        // Later, so that the page still gets the answer to its call
        override fun showDesign() {
            lifecycleScope.launch {
                delay(DESIGN_CHANGE_MS)
                homePage?.startAgain()
            }
        }

        override suspend fun pickPicture(): String? {
            val answer = CompletableDeferred<Uri?>()
            withContext(Dispatchers.Main) {
                pickedPicture?.complete(null)
                pickedPicture = answer
                picturePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
            return answer.await()?.let { uri -> withContext(Dispatchers.IO) { readPicture(uri) } }
        }

        override fun followMessage(id: NotificationId) = navigator(navController).handleNotificationAction(id)
    }

    private fun openPlugin(navController: NavHostController, isWanted: (PluginBase) -> Boolean) {
        val index = activePlugin.getPluginsList().indexOfFirst(isWanted)
        if (index >= 0) navController.navigate(AppRoute.PluginContent.createRoute(index))
    }

    /** After a no, the app asks again at its next start. */
    private fun confirmPasswordReset(reset: () -> Unit) = BiometricCheck.confirmPhoneLock(
        this, getString(R.string.password_reset_confirm),
        onSuccess = {
            reset()
            rxBus.send(EventShowSnackbar(getString(CoreUiR.string.password_set), EventShowSnackbar.Type.Success))
        },
        onError = { message -> rxBus.send(EventShowSnackbar(message, EventShowSnackbar.Type.Error)) }
    )

    private var isProtectionCheckActive = false

    /** Starts covered, so nothing is readable in the frames before the first check. */
    private val appLock = mutableStateOf(AppLockState.CHECKING)

    private fun refreshOnResume() {
        manageViewModel.refreshState()
        permissionsViewModel.refresh()
        if (notificationManager.notifications.value.any { it.opensList }) {
            _autoShowNotifications.value = true
        }
        if (!isProtectionCheckActive) {
            isProtectionCheckActive = true
            // Covered before asking, or the app is readable behind the prompt
            appLock.value = AppLockState.CHECKING
            protectionCheck.requestProtection(ProtectionCheck.Protection.APPLICATION) { result ->
                isProtectionCheckActive = false
                appLock.value = if (result == ProtectionResult.GRANTED) AppLockState.OPEN else AppLockState.REFUSED
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // A background alarm the user has not answered: nothing in this screen can stop it, so show
        // its alarm screen again (#5338). In onStart and not in onResume: the alarm screen is
        // translucent, so leaving it with Back resumes this activity without starting it, and the
        // alarm screen does not come straight back.
        alertPlatform.unansweredAlarmIntent()?.let { startActivity(it) }
    }

    override fun onResume() {
        super.onResume()
        if (!config.appInitialized) return
        refreshOnResume()
    }

    private fun updateButtons() {
        permissionsViewModel.refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_LANGUAGE, resources.configuration.locales.toLanguageTags())
    }

    private companion object {

        /** The longest side of a picture for the home page, before the user cuts it. */
        const val PICTURE_SIZE = 900f
        const val DESIGN_CHANGE_MS = 200L

        /** The language this screen was shown in, to notice a recreate in another one (see onCreate). */
        const val STATE_LANGUAGE = "appLanguage"
        const val SCREEN_MS = 320
    }

    override fun onDestroy() {
        // A recreate keeps the view models, so after a language change they still showed the texts
        // they had built in the old language ("Buclă închisă" on a Czech screen), and after an import
        // the values from before it. A restart rebuilds them too, as iOS and the desktop do. Cleared
        // here, while Android hands this store to the next activity, so that one starts with none.
        if (rebuildingForRestart) viewModelStore.clear()
        disposable.clear()
        accessTree = null
        requestMultiplePermissions = null
        onPermissionResultDenied = null
        homePage?.close()
        homePage = null
        super.onDestroy()
    }

    private fun observePreferences() {
        // Wake lock: initial value applies on startup, subsequent changes update the flag
        lifecycleScope.launch {
            preferences.observe(BooleanKey.OverviewKeepScreenOn).collect { setupWakeLock() }
        }
        // A rebuild asked for by code that cannot reach this activity: `MainApp` once Android has applied a
        // new language, an import applying its settings. Android answers it by recreating; the view models
        // go too, see onDestroy.
        lifecycleScope.launch {
            uiRestart.signal.drop(1).collect {
                rebuildingForRestart = true
                recreate()
            }
        }
    }

    private fun setupWakeLock() {
        val keepScreenOn = preferences.get(BooleanKey.OverviewKeepScreenOn)
        if (keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /**
     * The shared navigator, built with the four actions only Android can perform.
     *
     * The mapping from an element, a search result, a notification or a quick launch tile to a
     * route lives in `:appshell` so every platform behaves the same; what differs is opening a CGM
     * app, opening a browser, launching the directory picker and finishing the activity.
     */
    private fun navigator(navController: NavController) = ElementNavigator(
        navController = navController,
        mainViewModel = mainViewModel,
        activePlugin = activePlugin,
        protectionCheck = protectionCheck,
        configBuilder = configBuilder,
        onOpenCgmApp = { packages -> openCgmApp(packages) },
        onExit = { finish() },
        onRequestDirectoryAccess = {
            try {
                accessTree?.launch(null)
            } catch (_: Exception) {
            }
        },
        onOpenUrl = { url ->
            // No usable browser (none installed, or blocked by Family Link): do nothing rather than crash
            try {
                startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
            } catch (_: ActivityNotFoundException) {
            }
        }
    )

    private fun handleNavigationRequest(request: NavigationRequest, navController: NavController) {
        navigator(navController).handleNavigationRequest(request)
    }

    private fun handleQuickLaunchAction(action: QuickLaunchAction, navController: NavController) {
        navigator(navController).handleQuickLaunchAction(action)
    }

    private fun handleNotificationAction(notificationId: NotificationId, navController: NavController) {
        navigator(navController).handleNotificationAction(notificationId)
    }

    private fun handleSearchResultClick(entry: SearchIndexEntry, navController: NavController) {
        navigator(navController).handleSearchResultClick(entry)
    }

    /** Opens the first of [packages] that is installed: one app, also when the user has two of them. */
    private fun openCgmApp(packages: List<String>) {
        val intent = packages.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        if (intent == null) {
            aapsLogger.debug("No CGM app installed of $packages")
            return
        }
        try {
            intent.addCategory(Intent.CATEGORY_LAUNCHER)
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            aapsLogger.debug("Error opening CGM app: ${intent.`package`}")
        }
    }

    /**
     * Navigate to [elementType] using hierarchical authorization.
     * For management screens, the granted level determines the screen mode
     * (PLAY for BOLUS, EDIT for PREFERENCES or higher).
     */

    /**
     * Execute [action] after verifying protection level.
     * Protection level is defined once in [ElementType] — no manual lookup needed at call sites.
     */

    /**
     * Navigate to an [ElementType] destination. Protection is handled by the caller.
     * No `else` — compiler catches missing enum values.
     */

}

