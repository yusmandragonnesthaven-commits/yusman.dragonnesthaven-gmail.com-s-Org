package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.authStateFlow
import com.example.auth.signOut
import com.example.data.local.ConnectivityMonitor
import com.example.data.local.JelajahDatabase
import com.example.data.local.PreferencesManager
import com.example.data.model.AppLanguage
import com.example.data.model.DarkModePreference
import com.example.data.remote.TravelAiService
import com.example.data.repository.TravelRepository
import com.example.firebase.configureAppCheck
import com.example.ui.JelajahViewModel
import com.example.ui.i18n.stringsFor
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BudgetSplitScreen
import com.example.ui.screens.ExploreMapScreen
import com.example.ui.screens.ItineraryScreen
import com.example.ui.screens.MemoriesScreen
import com.example.ui.theme.JelajahTheme
import com.example.util.VoiceNavigator
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

enum class MainTab {
    TRIPS, EXPLORE, MEMORIES, BUDGET
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI or Firebase operations
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            val context = LocalContext.current
            val prefs = remember { PreferencesManager(context.applicationContext) }
            val darkModePref by prefs.darkModeFlow.collectAsStateWithLifecycle(initialValue = DarkModePreference.AUTO)
            val language by prefs.languageFlow.collectAsStateWithLifecycle(initialValue = AppLanguage.INDONESIAN)
            val scope = rememberCoroutineScope()

            JelajahTheme(darkModePreference = darkModePref) {
                AppNavigation(
                    language = language,
                    prefs = prefs
                )
            }
        }
    }
}

@Composable
fun AppNavigation(
    language: AppLanguage,
    prefs: PreferencesManager
) {
    val auth = Firebase.auth
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val scope = rememberCoroutineScope()

    val user = currentUser
    if (user == null) {
        AuthScreen(
            selectedLanguage = language,
            onLanguageSelected = { lang ->
                scope.launch { prefs.setLanguage(lang) }
            },
            onAuthSuccess = { }
        )
    } else {
        key(user.uid) {
            JelajahMainShell(currentUserId = user.uid)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JelajahMainShell(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: JelajahViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = FirebaseFirestore.getInstance(app.getString(R.string.firestore_database_id))
                val dao = JelajahDatabase.getInstance(app).travelCacheDao()
                val connectivity = ConnectivityMonitor(app)
                val prefs = PreferencesManager(app)
                val repo = TravelRepository(db, dao, connectivity, FirebaseAuth.getInstance())
                val aiService = TravelAiService()
                val voiceNav = VoiceNavigator(app)
                JelajahViewModel(repo, aiService, prefs, connectivity, voiceNav, currentUserId)
            }
        }
    )

    val language by viewModel.language.collectAsStateWithLifecycle()
    val darkModePref by viewModel.darkModePref.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val pendingSync by viewModel.pendingSyncCount.collectAsStateWithLifecycle()
    val tripsState by viewModel.tripsState.collectAsStateWithLifecycle()
    val selectedTrip by viewModel.selectedTrip.collectAsStateWithLifecycle()
    val stopsState by viewModel.stopsState.collectAsStateWithLifecycle()
    val memoriesState by viewModel.memoriesState.collectAsStateWithLifecycle()
    val expensesState by viewModel.expensesState.collectAsStateWithLifecycle()
    val settlements by viewModel.settlements.collectAsStateWithLifecycle()
    val collaborators by viewModel.collaboratorLocations.collectAsStateWithLifecycle()
    val weather by viewModel.weather.collectAsStateWithLifecycle()
    val trafficAlert by viewModel.trafficAlert.collectAsStateWithLifecycle()
    val culinarySpots by viewModel.culinarySpots.collectAsStateWithLifecycle()
    val hiddenGems by viewModel.hiddenGems.collectAsStateWithLifecycle()
    val aiState by viewModel.aiState.collectAsStateWithLifecycle()
    val scannedReceipt by viewModel.scannedReceipt.collectAsStateWithLifecycle()
    val voiceGuidanceText by viewModel.voiceGuidanceText.collectAsStateWithLifecycle()
    val isVoiceSpeaking by viewModel.isVoiceSpeaking.collectAsStateWithLifecycle()
    val shareLiveLocation by viewModel.shareLiveLocation.collectAsStateWithLifecycle()
    val myCoordinates by viewModel.myCoordinates.collectAsStateWithLifecycle()
    val isOfflineMapCached by viewModel.isOfflineMapCached.collectAsStateWithLifecycle()
    val toastMessage by viewModel.toastMessage.collectAsStateWithLifecycle()

    val strings = stringsFor(language)
    var currentTab by remember { mutableStateOf(MainTab.TRIPS) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    BackHandler(enabled = currentTab != MainTab.TRIPS) {
        currentTab = MainTab.TRIPS
    }

    LaunchedEffect(toastMessage) {
        val msg = toastMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Jelajah",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                color = if (isOnline) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(50)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = when {
                                            pendingSync > 0 -> Icons.Rounded.Sync
                                            isOnline -> Icons.Rounded.CloudDone
                                            else -> Icons.Rounded.CloudOff
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp),
                                        tint = if (isOnline) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = when {
                                            pendingSync > 0 -> "$pendingSync ${strings.syncingPending}"
                                            isOnline -> strings.onlineLabel
                                            else -> strings.offlineLabel
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showSettingsDialog = true },
                            modifier = Modifier.testTag("settings_button")
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = strings.settingsTitle)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        NavigationBarItem(
                            selected = currentTab == MainTab.TRIPS,
                            onClick = { currentTab = MainTab.TRIPS },
                            icon = { Icon(Icons.Rounded.Explore, contentDescription = strings.tabTrips) },
                            label = { Text(strings.tabTrips) },
                            modifier = Modifier.testTag("nav_trips")
                        )
                        NavigationBarItem(
                            selected = currentTab == MainTab.EXPLORE,
                            onClick = { currentTab = MainTab.EXPLORE },
                            icon = { Icon(Icons.Rounded.Map, contentDescription = strings.tabExplore) },
                            label = { Text(strings.tabExplore) },
                            modifier = Modifier.testTag("nav_explore")
                        )
                        NavigationBarItem(
                            selected = currentTab == MainTab.MEMORIES,
                            onClick = { currentTab = MainTab.MEMORIES },
                            icon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = strings.tabMemories) },
                            label = { Text(strings.tabMemories) },
                            modifier = Modifier.testTag("nav_memories")
                        )
                        NavigationBarItem(
                            selected = currentTab == MainTab.BUDGET,
                            onClick = { currentTab = MainTab.BUDGET },
                            icon = { Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = strings.tabBudget) },
                            label = { Text(strings.tabBudget) },
                            modifier = Modifier.testTag("nav_budget")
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
                    NavigationRail {
                        NavigationRailItem(
                            selected = currentTab == MainTab.TRIPS,
                            onClick = { currentTab = MainTab.TRIPS },
                            icon = { Icon(Icons.Rounded.Explore, contentDescription = strings.tabTrips) },
                            label = { Text(strings.tabTrips) }
                        )
                        NavigationRailItem(
                            selected = currentTab == MainTab.EXPLORE,
                            onClick = { currentTab = MainTab.EXPLORE },
                            icon = { Icon(Icons.Rounded.Map, contentDescription = strings.tabExplore) },
                            label = { Text(strings.tabExplore) }
                        )
                        NavigationRailItem(
                            selected = currentTab == MainTab.MEMORIES,
                            onClick = { currentTab = MainTab.MEMORIES },
                            icon = { Icon(Icons.Rounded.CalendarMonth, contentDescription = strings.tabMemories) },
                            label = { Text(strings.tabMemories) }
                        )
                        NavigationRailItem(
                            selected = currentTab == MainTab.BUDGET,
                            onClick = { currentTab = MainTab.BUDGET },
                            icon = { Icon(Icons.Rounded.AccountBalanceWallet, contentDescription = strings.tabBudget) },
                            label = { Text(strings.tabBudget) }
                        )
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(modifier = Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                        when (currentTab) {
                            MainTab.TRIPS -> ItineraryScreen(
                                strings = strings,
                                tripsState = tripsState,
                                selectedTrip = selectedTrip,
                                stopsState = stopsState,
                                hiddenGems = hiddenGems,
                                aiState = aiState,
                                onSelectTrip = viewModel::selectTrip,
                                onCreateTrip = viewModel::createTrip,
                                onJoinTrip = viewModel::joinTripByCode,
                                onAddStop = viewModel::addStop,
                                onToggleVisited = viewModel::toggleStopVisited,
                                onGenerateAiItinerary = viewModel::generateAiBudgetItinerary,
                                onFetchHiddenGems = viewModel::fetchHiddenGems,
                                onAddHiddenGem = viewModel::addHiddenGemToItinerary,
                                onStartVoiceGuide = { stop ->
                                    currentTab = MainTab.EXPLORE
                                    viewModel.startAiVoiceNavigation(stop)
                                },
                                onClearAiState = viewModel::clearAiState,
                                onShowMessage = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )

                            MainTab.EXPLORE -> ExploreMapScreen(
                                strings = strings,
                                selectedTrip = selectedTrip,
                                stopsState = stopsState,
                                collaborators = collaborators,
                                weather = weather,
                                trafficAlert = trafficAlert,
                                culinarySpots = culinarySpots,
                                myCoordinates = myCoordinates,
                                shareLiveLocation = shareLiveLocation,
                                isOfflineMapCached = isOfflineMapCached,
                                voiceGuidanceText = voiceGuidanceText,
                                isVoiceSpeaking = isVoiceSpeaking,
                                aiState = aiState,
                                onUpdateCoordinates = viewModel::updateMyCoordinates,
                                onToggleShareLiveLocation = viewModel::toggleLiveLocationSharing,
                                onSaveOfflineMap = viewModel::saveOfflineMapRegion,
                                onStartVoiceNav = viewModel::startAiVoiceNavigation,
                                onStopVoiceNav = viewModel::stopVoiceNavigation,
                                onAddCulinaryToTrip = { spot ->
                                    selectedTrip?.let { trip ->
                                        viewModel.addStop(
                                            dayNumber = 1L,
                                            dateEpochDay = trip.startDateEpochDay,
                                            timeLabel = "12:30",
                                            title = spot.name,
                                            category = "Culinary",
                                            notes = "${spot.specialty} (${spot.priceRange})",
                                            lat = spot.latitude,
                                            lon = spot.longitude,
                                            estimatedCost = 0.0
                                        )
                                    }
                                }
                            )

                            MainTab.MEMORIES -> MemoriesScreen(
                                strings = strings,
                                selectedTrip = selectedTrip,
                                memoriesState = memoriesState,
                                onAddMemory = viewModel::addMemory
                            )

                            MainTab.BUDGET -> BudgetSplitScreen(
                                strings = strings,
                                selectedTrip = selectedTrip,
                                expensesState = expensesState,
                                settlements = settlements,
                                scannedReceipt = scannedReceipt,
                                aiState = aiState,
                                currentUserId = currentUserId,
                                onScanReceiptBitmap = viewModel::scanReceiptImage,
                                onClearScannedReceipt = viewModel::clearScannedReceipt,
                                onAddExpense = viewModel::addExpense,
                                onMarkSettled = viewModel::markSettlementDone
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showSettingsDialog = false },
            title = { Text(strings.settingsTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(strings.languageLabel, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = language == lang,
                                onClick = { viewModel.setLanguage(lang) },
                                label = { Text(lang.flag) }
                            )
                        }
                    }

                    Text(strings.themeModeLabel, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = darkModePref == DarkModePreference.AUTO,
                            onClick = { viewModel.setDarkMode(DarkModePreference.AUTO) },
                            label = { Text(strings.themeAuto) }
                        )
                        FilterChip(
                            selected = darkModePref == DarkModePreference.LIGHT,
                            onClick = { viewModel.setDarkMode(DarkModePreference.LIGHT) },
                            label = { Text(strings.themeLight) }
                        )
                        FilterChip(
                            selected = darkModePref == DarkModePreference.DARK,
                            onClick = { viewModel.setDarkMode(DarkModePreference.DARK) },
                            label = { Text(strings.themeDark) }
                        )
                    }

                    Spacer(Modifier.size(4.dp))
                    HorizontalDivider()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("settings_creator_info")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = strings.createdByLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = {
                            showSettingsDialog = false
                            signOut(credentialManager, scope)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.signOut)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSettingsDialog = false }) {
                    Text("OK")
                }
            }
        )
    }
}
