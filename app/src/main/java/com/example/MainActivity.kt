package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Dialpad
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.AppThemeMode
import com.example.data.PhoneContactsProvider
import com.example.service.SipCallService
import com.example.service.SipKeepAliveService
import com.example.sip.RegistrationState
import com.example.sip.SipAccountConfig
import com.example.ui.VoxSipViewModel
import com.example.ui.computeFrequentNumbers
import com.example.ui.components.GlassBackdrop
import com.example.ui.components.RmCallerSplashScreen
import com.example.ui.components.SipStatusTopBar
import com.example.ui.screens.AccountEditorSheet
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.ActiveCallOverlay
import com.example.ui.screens.AmarIpPortalSheet
import com.example.ui.screens.ContactsScreen
import com.example.ui.components.BottomBarItem
import com.example.ui.components.CompactBottomBar
import com.example.ui.screens.KeypadScreen
import com.example.ui.screens.RecentsScreen
import com.example.ui.screens.SipConsoleSheet
import com.example.ui.theme.LocalVoxSipColors
import com.example.ui.theme.VoxSipTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val ROUTE_KEYPAD = "keypad"
private const val ROUTE_RECENTS = "recents"
private const val ROUTE_CONTACTS = "contacts"
private const val ROUTE_ACCOUNTS = "accounts"

private data class NavDestinationItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val NAV_ITEMS = listOf(
    NavDestinationItem(ROUTE_KEYPAD, R.string.nav_keypad, Icons.Rounded.Dialpad, Icons.Outlined.Dialpad, "nav_keypad"),
    NavDestinationItem(ROUTE_RECENTS, R.string.nav_recents, Icons.Rounded.History, Icons.Outlined.History, "nav_recents"),
    NavDestinationItem(ROUTE_CONTACTS, R.string.nav_contacts, Icons.Rounded.Contacts, Icons.Outlined.Contacts, "nav_contacts"),
    NavDestinationItem(ROUTE_ACCOUNTS, R.string.nav_accounts, Icons.Rounded.ManageAccounts, Icons.Outlined.ManageAccounts, "nav_accounts")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prepareWindowForIncomingCall()
        enableEdgeToEdge()
        val app = application as VoxSipApplication
        handleIncomingCallIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.repository.registrationStatus.first { it.state == RegistrationState.REGISTERED }
                maybeAskFullScreenPermission()
            }
        }
        setContent {
            val viewModel: VoxSipViewModel = viewModel(
                factory = VoxSipViewModel.Factory(app.repository)
            )
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val isDark = when (settings.themeMode) {
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }

            VoxSipTheme(darkTheme = isDark) {
                RmCallerAppRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        // Must happen before the activity becomes visible, otherwise the keyguard keeps it hidden.
        prepareWindowForIncomingCall()
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingCallIntent(intent)
    }

    /**
     * An earlier call screen cleared "show when locked" again, so an already existing activity instance would stay
     * hidden behind the lock screen when the full-screen notification brings it up. Set the flags again whenever a
     * call is ringing/active.
     */
    private fun prepareWindowForIncomingCall() {
        val app = application as? VoxSipApplication ?: return
        if (app.repository.calls.value.isEmpty()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
    }

    /** Android 14+: asked once. Without it the incoming-call screen cannot open over the lock screen. */
    private fun maybeAskFullScreenPermission() {
        if (Build.VERSION.SDK_INT < 34) return
        val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
        if (nm.canUseFullScreenIntent()) return
        val prefs = getSharedPreferences("rm_caller_background", MODE_PRIVATE)
        if (prefs.getBoolean("fullscreen_prompt_shown", false)) return
        prefs.edit().putBoolean("fullscreen_prompt_shown", true).apply()
        runCatching {
            startActivity(
                android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                    data = android.net.Uri.parse("package:$packageName")
                }
            )
        }
    }

    /** "Answer" button of the incoming-call notification: the app is visible now, so the microphone may be used. */
    private fun handleIncomingCallIntent(intent: android.content.Intent?) {
        if (intent?.action != SipKeepAliveService.ACTION_ANSWER_CALL) return
        val callId = intent.getStringExtra(SipKeepAliveService.EXTRA_CALL_ID) ?: return
        intent.action = null // do not answer again after a rotation / recreate
        val micGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            this, android.Manifest.permission.RECORD_AUDIO
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (micGranted) (application as VoxSipApplication).repository.answerCall(callId)
    }
}

@Composable
private fun RmCallerAppRoot(viewModel: VoxSipViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val semantic = LocalVoxSipColors.current

    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (PhoneContactsProvider.hasReadContactsPermission(context)) {
            viewModel.refreshPhoneContacts(context)
        }
        delay(680)
        showSplash = false
    }

    val accounts by viewModel.accounts.collectAsStateWithLifecycle()
    val registrationStatus by viewModel.registrationStatus.collectAsStateWithLifecycle()
    val amarIpBalance by viewModel.amarIpBalance.collectAsStateWithLifecycle()
    val calls by viewModel.calls.collectAsStateWithLifecycle()

    // While a call is running: Back sends the app to the background (the call keeps going),
    // and the app may show over the lock screen so the call can be seen and controlled.
    val hasActiveCall = calls.isNotEmpty()
    // Back minimizes the call screen to the normal app (the call keeps running and a green "return to call"
    // strip appears above the bottom navigation). A second Back sends the app to the background.
    var callScreenMinimized by remember { mutableStateOf(false) }
    val hasRingingCall = calls.any { it.phase == com.example.sip.CallPhase.INCOMING_RINGING }
    LaunchedEffect(hasActiveCall, hasRingingCall) {
        if (!hasActiveCall || hasRingingCall) callScreenMinimized = false
    }
    BackHandler(enabled = hasActiveCall && !callScreenMinimized && !hasRingingCall) {
        callScreenMinimized = true
    }
    BackHandler(enabled = hasActiveCall && (callScreenMinimized || hasRingingCall)) {
        (context as? android.app.Activity)?.moveTaskToBack(true)
    }
    DisposableEffect(hasActiveCall) {
        val act = context as? android.app.Activity
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            act?.setShowWhenLocked(hasActiveCall)
        } else {
            @Suppress("DEPRECATION")
            if (hasActiveCall) {
                act?.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            } else {
                act?.window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            }
        }
        onDispose {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) act?.setShowWhenLocked(false)
        }
    }
    val isConferenceMode by viewModel.isConferenceMode.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()
    val recordingSeconds by viewModel.recordingSeconds.collectAsStateWithLifecycle()
    val audioRouteState by viewModel.audioRouteState.collectAsStateWithLifecycle()
    val sipLogs by viewModel.sipLogs.collectAsStateWithLifecycle()
    val callLogs by viewModel.filteredCallLogs.collectAsStateWithLifecycle()
    val allCallLogs by (context.applicationContext as VoxSipApplication)
        .repository.callLogs.collectAsStateWithLifecycle(initialValue = emptyList())
    val recordings by viewModel.callRecordings.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val recentFilter by viewModel.recentFilter.collectAsStateWithLifecycle()
    val contacts by viewModel.filteredContacts.collectAsStateWithLifecycle()
    val phoneContacts by viewModel.filteredPhoneContacts.collectAsStateWithLifecycle()
    val contactNames by viewModel.contactNames.collectAsStateWithLifecycle()
    val frequentNumbers = remember(allCallLogs, contactNames) {
        computeFrequentNumbers(
            logs = allCallLogs,
            nameFor = { contactNames.nameFor(it) },
            limit = 3
        )
    }
    val isLoadingPhoneContacts by viewModel.isLoadingPhoneContacts.collectAsStateWithLifecycle()
    val contactSearch by viewModel.contactSearchQuery.collectAsStateWithLifecycle()
    val dialInput by viewModel.dialInput.collectAsStateWithLifecycle()
    val dialInputIsRedial by viewModel.dialInputIsRedial.collectAsStateWithLifecycle()
    val isUriMode by viewModel.isUriKeyboardMode.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    var hasContactsPermission by remember {
        mutableStateOf(PhoneContactsProvider.hasReadContactsPermission(context))
    }

    var hasBluetoothPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                    PackageManager.PERMISSION_GRANTED
            } else true
        )
    }

    var pendingCallTarget by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        hasMicPermission = micGranted
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasBluetoothPermission = grants[Manifest.permission.BLUETOOTH_CONNECT] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
            viewModel.refreshAudioRoutes()
        }
        val target = pendingCallTarget
        pendingCallTarget = null
        if (target != null) {
            viewModel.placeCall(target)
        }
    }

    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val allowed = granted || PhoneContactsProvider.hasReadContactsPermission(context)
        hasContactsPermission = allowed
        if (allowed) {
            viewModel.refreshPhoneContacts(context)
        }
    }

    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasBluetoothPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            granted || ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else true
        viewModel.refreshAudioRoutes()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasMicPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                val contactsGranted = PhoneContactsProvider.hasReadContactsPermission(context)
                hasContactsPermission = contactsGranted
                if (contactsGranted) {
                    viewModel.refreshPhoneContacts(context)
                }
                hasBluetoothPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.BLUETOOTH_CONNECT
                    ) == PackageManager.PERMISSION_GRANTED
                } else true
                viewModel.refreshAudioRoutes()
                viewModel.refreshAmarIpBalanceIfStale()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun requestVoipPermissions(deferredTarget: String? = null) {
        pendingCallTarget = deferredTarget
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    var showAccountEditor by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<SipAccountConfig?>(null) }
    var showSipConsole by remember { mutableStateOf(false) }
    var showAmarIpPortal by remember { mutableStateOf(false) }
    var openPortalIfExpired by remember { mutableStateOf(false) }
    var prefillContact by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun placeCallWithPermissionCheck(target: String) {
        if (target.isBlank()) return
        if (registrationStatus.state != RegistrationState.REGISTERED) {
            if (accounts.isEmpty()) {
                editingAccount = null
                showAccountEditor = true
            } else {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Connect your SIP account first to place a call.")
                }
            }
            return
        }
        if (!hasMicPermission) {
            requestVoipPermissions(deferredTarget = target)
        } else {
            viewModel.placeCall(target)
        }
    }

    LaunchedEffect(calls.isNotEmpty(), hasMicPermission) {
        if (calls.isNotEmpty() && hasMicPermission) {
            SipCallService.start(context)
        }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_KEYPAD

    LaunchedEffect(amarIpBalance.isRefreshing, amarIpBalance.isLoggedIn, amarIpBalance.statusNote) {
        if (!amarIpBalance.isRefreshing && openPortalIfExpired) {
            openPortalIfExpired = false
            if (!amarIpBalance.isLoggedIn) {
                showAmarIpPortal = true
            } else if (amarIpBalance.statusNote in setOf("Network error", "TLS error", "Timeout", "WebView unavailable")) {
                snackbarHostState.showSnackbar("AmarIP sync failed (${amarIpBalance.statusNote}). Long-press badge to open portal.")
            }
        }
    }

    GlassBackdrop(modifier = Modifier.fillMaxSize()) {
        androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    androidx.compose.foundation.layout.Column {
                    if (calls.isNotEmpty() && callScreenMinimized) {
                        val primaryCall = calls.firstOrNull { it.phase == com.example.sip.CallPhase.ACTIVE } ?: calls.first()
                        val secs = primaryCall.durationSeconds
                        com.example.ui.components.ReturnToCallBar(
                            title = if (calls.size > 1) "${primaryCall.peerDisplayName} (+${calls.size - 1})" else primaryCall.peerDisplayName,
                            durationText = "%02d:%02d".format(secs / 60, secs % 60),
                            onClick = { callScreenMinimized = false }
                        )
                    }
                    if (!useRail) {
                        val barItems = NAV_ITEMS.map {
                            BottomBarItem(
                                route = it.route,
                                label = stringResource(it.labelRes),
                                selectedIcon = it.selectedIcon,
                                unselectedIcon = it.unselectedIcon,
                                testTag = it.testTag
                            )
                        }
                        CompactBottomBar(
                            items = barItems,
                            currentRoute = currentRoute,
                            onNavigate = { route ->
                                navController.navigate(route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        )
                    }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = semantic.glassSurfaceElevated,
                            modifier = Modifier.fillMaxHeight().statusBarsPadding()
                        ) {
                            NAV_ITEMS.forEach { item ->
                                val selected = currentRoute == item.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(item.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = stringResource(item.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(item.labelRes)) },
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        SipStatusTopBar(
                            status = registrationStatus,
                            amarIpBalance = amarIpBalance,
                            onOpenAccountLogin = {
                                if (accounts.isEmpty()) {
                                    editingAccount = null
                                    showAccountEditor = true
                                } else {
                                    navController.navigate(ROUTE_ACCOUNTS) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            onBalanceClick = {
                                if (amarIpBalance.isLoggedIn) {
                                    openPortalIfExpired = true
                                    viewModel.refreshAmarIpBalance(
                                        allowWebViewFallback = amarIpBalance.balanceText.isNullOrBlank()
                                    )
                                } else {
                                    showAmarIpPortal = true
                                }
                            },
                            onBalanceLongClick = { showAmarIpPortal = true },
                            onOpenConsole = { showSipConsole = true }
                        )

                        NavHost(
                            navController = navController,
                            startDestination = ROUTE_KEYPAD,
                            modifier = Modifier.weight(1f)
                        ) {
                            composable(ROUTE_KEYPAD) {
                                KeypadScreen(
                                    dialInput = dialInput,
                                    isRedialNumber = dialInputIsRedial,
                                    isUriMode = isUriMode,
                                    hasAccounts = accounts.isNotEmpty(),
                                    registrationStatus = registrationStatus,
                                    hasMicPermission = hasMicPermission,
                                    onRequestMicPermission = { requestVoipPermissions() },
                                    onAppendChar = viewModel::appendDialChar,
                                    onBackspace = viewModel::backspaceDialInput,
                                    onClear = viewModel::clearDialInput,
                                    onDialInputChange = viewModel::setDialInput,
                                    onToggleUriMode = viewModel::toggleUriKeyboardMode,
                                    onCallClick = { placeCallWithPermissionCheck(dialInput) },
                                    onOpenAccountLogin = {
                                        editingAccount = null
                                        showAccountEditor = true
                                    },
                                    frequentNumbers = frequentNumbers
                                )
                            }

                            composable(ROUTE_RECENTS) {
                                RecentsScreen(
                                    logs = callLogs,
                                    recordings = recordings,
                                    playbackState = playbackState,
                                    activeFilter = recentFilter,
                                    onSelectFilter = viewModel::setRecentFilter,
                                    onCallPeer = { uri -> placeCallWithPermissionCheck(uri) },
                                    onAddContact = { name, uri ->
                                        prefillContact = name to uri
                                        navController.navigate(ROUTE_CONTACTS) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    onClearAll = viewModel::clearCallLogs,
                                    onPlayPauseRecording = viewModel::playOrPauseRecording,
                                    onSeekRecording = viewModel::seekRecording,
                                    onDeleteRecording = viewModel::deleteRecording,
                                    nameFor = { contactNames.displayNameFor(it) }
                                )
                            }

                            composable(ROUTE_CONTACTS) {
                                ContactsScreen(
                                    contacts = contacts,
                                    phoneContacts = phoneContacts,
                                    hasContactsPermission = hasContactsPermission,
                                    isLoadingPhoneContacts = isLoadingPhoneContacts,
                                    searchQuery = contactSearch,
                                    prefillNewContact = prefillContact,
                                    onConsumePrefill = { prefillContact = null },
                                    onRequestContactsPermission = {
                                        contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                                    },
                                    onSearchQueryChange = viewModel::setContactSearchQuery,
                                    onCallContact = { address -> placeCallWithPermissionCheck(address) },
                                    onSaveContact = viewModel::saveContact,
                                    onToggleFavorite = viewModel::toggleFavorite,
                                    onDeleteContact = viewModel::deleteContact
                                )
                            }

                            composable(ROUTE_ACCOUNTS) {
                                AccountsScreen(
                                    accounts = accounts,
                                    registrationStatus = registrationStatus,
                                    amarIpBalance = amarIpBalance,
                                    settings = settings,
                                    onAddAccount = {
                                        editingAccount = null
                                        showAccountEditor = true
                                    },
                                    onEditAccount = { acc ->
                                        editingAccount = acc
                                        showAccountEditor = true
                                    },
                                    onActivateAccount = viewModel::activateAccount,
                                    onDisconnectAccount = viewModel::disconnectAccount,
                                    onDeleteAccount = viewModel::deleteAccount,
                                    onOpenSipConsole = { showSipConsole = true },
                                    onRefreshAmarIpBalance = { viewModel.refreshAmarIpBalance(allowWebViewFallback = true) },
                                    onOpenAmarIpPortal = { showAmarIpPortal = true },
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onDtmfTonesChange = viewModel::setDtmfTonesEnabled,
                                    onAutoRegisterChange = viewModel::setAutoRegisterOnLaunch
                                )
                            }
                        }
                    }
                }
            }

            if (showAccountEditor) {
                AccountEditorSheet(
                    initial = editingAccount,
                    onDismiss = { showAccountEditor = false },
                    onSaveAndRegister = { config ->
                        viewModel.saveAndActivateAccount(config)
                        showAccountEditor = false
                    }
                )
            }

            if (showSipConsole) {
                SipConsoleSheet(
                    logs = sipLogs,
                    onClear = viewModel::clearSipLogs,
                    onDismiss = { showSipConsole = false }
                )
            }

            if (showAmarIpPortal) {
                AmarIpPortalSheet(
                    balanceState = amarIpBalance,
                    onPortalEvaluated = viewModel::onAmarIpPortalEvaluated,
                    onDismiss = {
                        showAmarIpPortal = false
                        if (amarIpBalance.isLoggedIn && amarIpBalance.balanceText.isNullOrBlank()) {
                            viewModel.refreshAmarIpBalance(allowWebViewFallback = false)
                        }
                    }
                )
            }

            AnimatedVisibility(
                visible = calls.isNotEmpty() && !callScreenMinimized,
                enter = fadeIn() + slideInVertically(initialOffsetY = { it / 6 }),
                exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 6 })
            ) {
                ActiveCallOverlay(
                    calls = calls,
                    isConferenceMode = isConferenceMode,
                    isRecording = isRecording,
                    recordingSeconds = recordingSeconds,
                    audioRouteState = audioRouteState,
                    hasBluetoothPermission = hasBluetoothPermission,
                    contacts = contacts,
                    phoneContacts = phoneContacts,
                    onAnswer = { callId ->
                        if (!hasMicPermission) requestVoipPermissions()
                        viewModel.answerCall(callId)
                    },
                    onDecline = viewModel::declineCall,
                    onEndCall = viewModel::endCall,
                    onEndAllCalls = viewModel::endAllCalls,
                    onToggleMute = viewModel::toggleMute,
                    onSelectAudioRoute = viewModel::selectAudioRoute,
                    onRequestBluetoothPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                        }
                    },
                    onToggleHold = viewModel::toggleHold,
                    onSwapToCall = viewModel::swapToCall,
                    onMergeConference = viewModel::mergeConference,
                    onToggleRecording = viewModel::toggleRecording,
                    onBeginAddCall = viewModel::beginAddCall,
                    onCancelAddCall = viewModel::cancelAddCall,
                    onAddCall = { target ->
                        if (!hasMicPermission) {
                            placeCallWithPermissionCheck(target)
                        } else {
                            viewModel.dialAddedCall(target)
                        }
                    },
                    onSendDtmf = viewModel::sendInCallDtmf,
                    nameFor = { contactNames.displayNameFor(it) }
                )
            }

            AnimatedVisibility(
                visible = showSplash,
                enter = fadeIn(),
                exit = fadeOut(animationSpec = androidx.compose.animation.core.tween(260))
            ) {
                RmCallerSplashScreen()
            }
        }
    }
}
