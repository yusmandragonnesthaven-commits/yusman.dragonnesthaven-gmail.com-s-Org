package com.example.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.ConnectivityMonitor
import com.example.data.local.PreferencesManager
import com.example.data.model.AppLanguage
import com.example.data.model.CulinarySpot
import com.example.data.model.DarkModePreference
import com.example.data.model.HiddenGemSpot
import com.example.data.model.ItineraryStop
import com.example.data.model.MemberLocation
import com.example.data.model.MemoryEntry
import com.example.data.model.ParsedReceipt
import com.example.data.model.SettlementTransfer
import com.example.data.model.TrafficAlert
import com.example.data.model.Trip
import com.example.data.model.TripExpense
import com.example.data.model.WeatherSnapshot
import com.example.data.remote.TravelAiService
import com.example.data.remote.WeatherService
import com.example.data.repository.SplitBillCalculator
import com.example.data.repository.TravelRepository
import com.example.util.VoiceNavigator
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "JelajahVM"

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface AiTaskState {
    data object Idle : AiTaskState
    data object Loading : AiTaskState
    data class Streaming(val text: String) : AiTaskState
    data class Success(val message: String) : AiTaskState
    data class Error(val message: String) : AiTaskState
}

@OptIn(ExperimentalCoroutinesApi::class)
class JelajahViewModel(
    private val repository: TravelRepository,
    private val aiService: TravelAiService,
    private val preferences: PreferencesManager,
    private val connectivity: ConnectivityMonitor,
    private val voiceNavigator: VoiceNavigator,
    val currentUserId: String
) : ViewModel() {

    val language: StateFlow<AppLanguage> = preferences.languageFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), AppLanguage.INDONESIAN)

    val darkModePref: StateFlow<DarkModePreference> = preferences.darkModeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), DarkModePreference.AUTO)

    val isOnline: StateFlow<Boolean> = connectivity.isOnlineFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), true)

    val pendingSyncCount: StateFlow<Int> = repository.pendingSyncCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0)

    val isVoiceSpeaking: StateFlow<Boolean> = voiceNavigator.isSpeaking

    // Trips: Live Firestore merged with Room cache fallback when offline
    val tripsState: StateFlow<UiState<List<Trip>>> = combine(
        repository.observeTrips(currentUserId)
            .map<List<Trip>, UiState<List<Trip>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing trips", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load trips"))
            },
        repository.observeCachedTrips()
    ) { remoteState, cachedTrips ->
        when (remoteState) {
            is UiState.Success -> {
                if (remoteState.data.isEmpty() && cachedTrips.isNotEmpty() && !connectivity.isCurrentlyOnline()) {
                    UiState.Success(cachedTrips)
                } else {
                    remoteState
                }
            }
            is UiState.Error -> if (cachedTrips.isNotEmpty()) UiState.Success(cachedTrips) else remoteState
            is UiState.Loading -> if (cachedTrips.isNotEmpty()) UiState.Success(cachedTrips) else UiState.Loading
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _selectedTripId = MutableStateFlow<String?>(null)
    val selectedTrip: StateFlow<Trip?> = combine(tripsState, _selectedTripId) { state, selectedId ->
        val trips = (state as? UiState.Success)?.data.orEmpty()
        trips.firstOrNull { it.id == selectedId } ?: trips.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val stopsState: StateFlow<UiState<List<ItineraryStop>>> = selectedTrip
        .flatMapLatest { trip ->
            if (trip == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                combine(
                    repository.observeStops(trip.id, currentUserId)
                        .map<List<ItineraryStop>, UiState<List<ItineraryStop>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w(TAG, "Error observing stops", rootError)
                            emit(UiState.Error(rootError.message ?: "Failed to load itinerary"))
                        },
                    repository.observeCachedStops(trip.id)
                ) { remote, cached ->
                    when (remote) {
                        is UiState.Success -> if (remote.data.isEmpty() && cached.isNotEmpty() && !connectivity.isCurrentlyOnline()) UiState.Success(cached) else remote
                        is UiState.Error -> if (cached.isNotEmpty()) UiState.Success(cached) else remote
                        is UiState.Loading -> if (cached.isNotEmpty()) UiState.Success(cached) else UiState.Loading
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val memoriesState: StateFlow<UiState<List<MemoryEntry>>> = selectedTrip
        .flatMapLatest { trip ->
            if (trip == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                combine(
                    repository.observeMemories(trip.id, currentUserId)
                        .map<List<MemoryEntry>, UiState<List<MemoryEntry>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w(TAG, "Error observing memories", rootError)
                            emit(UiState.Error(rootError.message ?: "Failed to load memories"))
                        },
                    repository.observeCachedMemories(trip.id)
                ) { remote, cached ->
                    when (remote) {
                        is UiState.Success -> if (remote.data.isEmpty() && cached.isNotEmpty() && !connectivity.isCurrentlyOnline()) UiState.Success(cached) else remote
                        is UiState.Error -> if (cached.isNotEmpty()) UiState.Success(cached) else remote
                        is UiState.Loading -> if (cached.isNotEmpty()) UiState.Success(cached) else UiState.Loading
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val expensesState: StateFlow<UiState<List<TripExpense>>> = selectedTrip
        .flatMapLatest { trip ->
            if (trip == null) {
                flowOf(UiState.Success(emptyList()))
            } else {
                combine(
                    repository.observeExpenses(trip.id, currentUserId)
                        .map<List<TripExpense>, UiState<List<TripExpense>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = generateSequence(error) { it.cause }
                                .filterIsInstance<FirebaseFirestoreException>()
                                .firstOrNull()
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w(TAG, "Error observing expenses", rootError)
                            emit(UiState.Error(rootError.message ?: "Failed to load expenses"))
                        },
                    repository.observeCachedExpenses(trip.id)
                ) { remote, cached ->
                    when (remote) {
                        is UiState.Success -> if (remote.data.isEmpty() && cached.isNotEmpty() && !connectivity.isCurrentlyOnline()) UiState.Success(cached) else remote
                        is UiState.Error -> if (cached.isNotEmpty()) UiState.Success(cached) else remote
                        is UiState.Loading -> if (cached.isNotEmpty()) UiState.Success(cached) else UiState.Loading
                    }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val settlements: StateFlow<List<SettlementTransfer>> = combine(selectedTrip, expensesState) { trip, expState ->
        val expenses = (expState as? UiState.Success)?.data.orEmpty()
        if (trip == null) emptyList()
        else SplitBillCalculator.computeSettlements(expenses, trip.memberNames, trip.currency)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val collaboratorLocations: StateFlow<List<MemberLocation>> = selectedTrip
        .flatMapLatest { trip ->
            if (trip == null) {
                flowOf(emptyList())
            } else {
                repository.observeMemberLocations(trip.id, currentUserId)
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        Log.w(TAG, "Error observing collaborator locations", firestoreError ?: error)
                        emit(emptyList())
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _weather = MutableStateFlow<WeatherSnapshot?>(null)
    val weather: StateFlow<WeatherSnapshot?> = _weather.asStateFlow()

    private val _trafficAlert = MutableStateFlow<TrafficAlert?>(null)
    val trafficAlert: StateFlow<TrafficAlert?> = _trafficAlert.asStateFlow()

    private val _culinarySpots = MutableStateFlow<List<CulinarySpot>>(emptyList())
    val culinarySpots: StateFlow<List<CulinarySpot>> = _culinarySpots.asStateFlow()

    private val _hiddenGems = MutableStateFlow<List<HiddenGemSpot>>(emptyList())
    val hiddenGems: StateFlow<List<HiddenGemSpot>> = _hiddenGems.asStateFlow()

    private val _aiState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    val aiState: StateFlow<AiTaskState> = _aiState.asStateFlow()

    private val _scannedReceipt = MutableStateFlow<ParsedReceipt?>(null)
    val scannedReceipt: StateFlow<ParsedReceipt?> = _scannedReceipt.asStateFlow()

    private val _voiceGuidanceText = MutableStateFlow("")
    val voiceGuidanceText: StateFlow<String> = _voiceGuidanceText.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _shareLiveLocation = MutableStateFlow(false)
    val shareLiveLocation: StateFlow<Boolean> = _shareLiveLocation.asStateFlow()

    private val _myCoordinates = MutableStateFlow(-8.5069 to 115.2625)
    val myCoordinates: StateFlow<Pair<Double, Double>> = _myCoordinates.asStateFlow()

    private val _isOfflineMapCached = MutableStateFlow(false)
    val isOfflineMapCached: StateFlow<Boolean> = _isOfflineMapCached.asStateFlow()

    init {
        viewModelScope.launch {
            connectivity.isOnlineFlow.collect { online ->
                if (online) {
                    val synced = repository.flushPendingSync()
                    if (synced > 0) {
                        _toastMessage.value = "Synced $synced offline changes"
                    }
                    repository.syncUserProfile(language.value, darkModePref.value)
                }
            }
        }
        viewModelScope.launch {
            selectedTrip.collect { trip ->
                if (trip != null) {
                    refreshWeatherAndExplore(trip)
                }
            }
        }
    }

    fun selectTrip(tripId: String) {
        _selectedTripId.value = tripId
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun clearAiState() {
        _aiState.value = AiTaskState.Idle
    }

    fun clearScannedReceipt() {
        _scannedReceipt.value = null
    }

    fun setLanguage(lang: AppLanguage) {
        viewModelScope.launch {
            preferences.setLanguage(lang)
            if (isOnline.value) {
                repository.syncUserProfile(lang, darkModePref.value)
            }
            selectedTrip.value?.let { refreshWeatherAndExplore(it) }
        }
    }

    fun setDarkMode(pref: DarkModePreference) {
        viewModelScope.launch {
            preferences.setDarkMode(pref)
            if (isOnline.value) {
                repository.syncUserProfile(language.value, pref)
            }
        }
    }

    fun createTrip(
        title: String,
        destination: String,
        startEpochDay: Long,
        endEpochDay: Long,
        budgetAmount: Double,
        currency: String
    ) {
        viewModelScope.launch {
            val res = repository.createTrip(title, destination, startEpochDay, endEpochDay, budgetAmount, currency)
            res.onSuccess { trip ->
                _selectedTripId.value = trip.id
                _toastMessage.value = "Trip created • Invite: ${trip.inviteCode}"
            }.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Failed to create trip"
            }
        }
    }

    fun joinTripByCode(code: String) {
        viewModelScope.launch {
            val res = repository.joinTripByInviteCode(code)
            res.onSuccess { tripId ->
                _selectedTripId.value = tripId
                _toastMessage.value = "Joined collaborative trip!"
            }.onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Invalid or expired invite code"
            }
        }
    }

    fun addStop(
        dayNumber: Long,
        dateEpochDay: Long,
        timeLabel: String,
        title: String,
        category: String,
        notes: String,
        lat: Double,
        lon: Double,
        estimatedCost: Double
    ) {
        val trip = selectedTrip.value ?: return
        viewModelScope.launch {
            val stop = ItineraryStop(
                dayNumber = dayNumber,
                dateEpochDay = dateEpochDay,
                timeLabel = timeLabel,
                title = title,
                category = category,
                notes = notes,
                latitude = lat,
                longitude = lon,
                estimatedCost = estimatedCost
            )
            val res = repository.addStop(trip, stop)
            res.onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to save stop" }
        }
    }

    fun toggleStopVisited(stop: ItineraryStop) {
        val trip = selectedTrip.value ?: return
        viewModelScope.launch {
            repository.toggleStopVisited(trip.id, stop)
        }
    }

    fun generateAiBudgetItinerary(
        destination: String,
        days: Int,
        budget: Double,
        currency: String,
        preferencesText: String
    ) {
        viewModelScope.launch {
            _aiState.value = AiTaskState.Loading
            try {
                val drafts = aiService.generateBudgetItinerary(
                    destination = destination,
                    days = days,
                    budget = budget,
                    currency = currency,
                    preferences = preferencesText,
                    language = language.value
                )
                val todayEpoch = System.currentTimeMillis() / 86_400_000L
                val trip = selectedTrip.value ?: run {
                    val created = repository.createTrip(
                        title = destination,
                        destination = destination,
                        startEpochDay = todayEpoch,
                        endEpochDay = todayEpoch + (days - 1).coerceAtLeast(0),
                        budgetAmount = budget,
                        currency = currency
                    ).getOrThrow()
                    _selectedTripId.value = created.id
                    created
                }
                drafts.forEach { d ->
                    repository.addStop(
                        trip,
                        ItineraryStop(
                            dayNumber = d.dayNumber.toLong(),
                            dateEpochDay = trip.startDateEpochDay + (d.dayNumber - 1).coerceAtLeast(0),
                            timeLabel = d.timeLabel,
                            title = d.title,
                            category = d.category,
                            notes = d.notes,
                            latitude = d.latitude,
                            longitude = d.longitude,
                            estimatedCost = d.estimatedCost
                        )
                    )
                }
                _aiState.value = AiTaskState.Success("${drafts.size} stops generated")
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI itinerary timed out", e)
                _aiState.value = AiTaskState.Error("AI generation timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI itinerary failed", e)
                _aiState.value = AiTaskState.Error(e.localizedMessage ?: "AI itinerary failed.")
            }
        }
    }

    fun fetchHiddenGems(preferencesText: String) {
        val trip = selectedTrip.value ?: return
        viewModelScope.launch {
            _aiState.value = AiTaskState.Loading
            try {
                val gems = aiService.recommendHiddenGems(
                    destination = trip.destination,
                    preferences = preferencesText,
                    currency = trip.currency,
                    language = language.value
                )
                _hiddenGems.value = gems
                _aiState.value = AiTaskState.Success("${gems.size} hidden gems found")
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Hidden gems timed out", e)
                _aiState.value = AiTaskState.Error("Request timed out. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Hidden gems failed", e)
                _aiState.value = AiTaskState.Error(e.localizedMessage ?: "Failed to load hidden gems.")
            }
        }
    }

    fun addHiddenGemToItinerary(gem: HiddenGemSpot) {
        val trip = selectedTrip.value ?: return
        addStop(
            dayNumber = 1L,
            dateEpochDay = trip.startDateEpochDay,
            timeLabel = gem.bestTime.take(10),
            title = gem.name,
            category = "HiddenGem",
            notes = "${gem.area}: ${gem.description}",
            lat = gem.latitude,
            lon = gem.longitude,
            estimatedCost = gem.estimatedCost
        )
        _toastMessage.value = "Added ${gem.name} to itinerary"
    }

    fun refreshWeatherAndExplore(trip: Trip) {
        val stops = (stopsState.value as? UiState.Success)?.data.orEmpty()
        val firstStop = stops.firstOrNull()
        val targetLat = firstStop?.latitude ?: _myCoordinates.value.first
        val targetLon = firstStop?.longitude ?: _myCoordinates.value.second

        viewModelScope.launch {
            if (connectivity.isCurrentlyOnline()) {
                runCatching {
                    val snap = WeatherService.fetchWeather(
                        locationName = trip.destination,
                        latitude = targetLat,
                        longitude = targetLon,
                        language = language.value
                    )
                    _weather.value = snap
                    val insights = aiService.getLocalInsightsAndCulinary(
                        destination = trip.destination,
                        latitude = targetLat,
                        longitude = targetLon,
                        weatherSummary = "${snap.alertTitle}: ${snap.alertDetail}",
                        language = language.value
                    )
                    _trafficAlert.value = insights.trafficAlert
                    _culinarySpots.value = insights.culinarySpots
                    repository.saveOfflineRegion(
                        tripId = trip.id,
                        regionName = trip.destination,
                        lat = targetLat,
                        lon = targetLon,
                        weatherJson = "${snap.temperatureC}|${snap.alertTitle}|${snap.alertDetail}|${snap.isSevereAlert}",
                        culinaryJson = null
                    )
                    _isOfflineMapCached.value = true
                }.onFailure { e ->
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Explore weather/insights refresh failed: ${e.message}")
                }
            }
        }
    }

    fun saveOfflineMapRegion() {
        val trip = selectedTrip.value ?: return
        val stops = (stopsState.value as? UiState.Success)?.data.orEmpty()
        val lat = stops.firstOrNull()?.latitude ?: _myCoordinates.value.first
        val lon = stops.firstOrNull()?.longitude ?: _myCoordinates.value.second
        viewModelScope.launch {
            val w = _weather.value
            repository.saveOfflineRegion(
                tripId = trip.id,
                regionName = trip.destination,
                lat = lat,
                lon = lon,
                weatherJson = w?.let { "${it.temperatureC}|${it.alertTitle}|${it.alertDetail}|${it.isSevereAlert}" },
                culinaryJson = null
            )
            _isOfflineMapCached.value = true
            _toastMessage.value = "Offline map & route cache saved for ${trip.destination}"
        }
    }

    fun updateMyCoordinates(lat: Double, lon: Double) {
        _myCoordinates.value = lat to lon
        val trip = selectedTrip.value ?: return
        if (_shareLiveLocation.value && connectivity.isCurrentlyOnline()) {
            viewModelScope.launch {
                repository.updateMyLocation(
                    trip = trip,
                    latitude = lat,
                    longitude = lon,
                    statusMessage = "Exploring ${trip.destination}",
                    sharing = true
                )
            }
        }
    }

    fun toggleLiveLocationSharing(enabled: Boolean, lat: Double, lon: Double) {
        _shareLiveLocation.value = enabled
        _myCoordinates.value = lat to lon
        val trip = selectedTrip.value ?: return
        viewModelScope.launch {
            repository.updateMyLocation(
                trip = trip,
                latitude = lat,
                longitude = lon,
                statusMessage = if (enabled) "Live in ${trip.destination}" else "Paused",
                sharing = enabled
            )
        }
    }

    fun startAiVoiceNavigation(stop: ItineraryStop?) {
        val trip = selectedTrip.value ?: return
        val targetTitle = stop?.title ?: trip.destination
        val targetNotes = stop?.notes ?: "Explore ${trip.destination}"
        val weatherSummary = _weather.value?.let { "${it.temperatureC.toInt()}°C, ${it.alertTitle}" } ?: "Clear"
        val trafficSummary = _trafficAlert.value?.let { "${it.severity} (+${it.delayMinutes}m): ${it.advice}" } ?: "Normal flow"

        viewModelScope.launch {
            _aiState.value = AiTaskState.Loading
            _voiceGuidanceText.value = ""
            try {
                val fullText = aiService.generateVoiceNavigationGuidance(
                    originLabel = trip.destination,
                    destinationTitle = targetTitle,
                    destinationNotes = targetNotes,
                    weatherSummary = weatherSummary,
                    trafficSummary = trafficSummary,
                    language = language.value,
                    onChunk = { partial ->
                        _voiceGuidanceText.value = partial
                        _aiState.value = AiTaskState.Streaming(partial)
                    }
                )
                if (fullText.isNotBlank()) {
                    _voiceGuidanceText.value = fullText
                    _aiState.value = AiTaskState.Success(fullText)
                    voiceNavigator.speak(fullText, language.value)
                } else {
                    _aiState.value = AiTaskState.Error("Voice guidance returned empty.")
                }
            } catch (e: TimeoutCancellationException) {
                _aiState.value = AiTaskState.Error("Voice guidance timed out.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI Voice nav failed", e)
                _aiState.value = AiTaskState.Error(e.localizedMessage ?: "Voice navigation failed.")
            }
        }
    }

    fun stopVoiceNavigation() {
        voiceNavigator.stop()
    }

    fun addMemory(
        dateEpochDay: Long,
        title: String,
        note: String,
        locationName: String,
        mood: String,
        photoUrl: String?
    ) {
        val trip = selectedTrip.value ?: return
        viewModelScope.launch {
            val res = repository.addMemory(
                trip,
                MemoryEntry(
                    dateEpochDay = dateEpochDay,
                    title = title,
                    note = note,
                    locationName = locationName,
                    mood = mood,
                    photoUrl = photoUrl,
                    latitude = _myCoordinates.value.first,
                    longitude = _myCoordinates.value.second
                )
            )
            res.onSuccess { _toastMessage.value = "Memory saved" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to save memory" }
        }
    }

    fun scanReceiptImage(bitmap: Bitmap) {
        val trip = selectedTrip.value
        val defaultCurrency = trip?.currency ?: "IDR"
        viewModelScope.launch {
            _aiState.value = AiTaskState.Loading
            try {
                val parsed = aiService.scanReceipt(bitmap, defaultCurrency, language.value)
                _scannedReceipt.value = parsed
                _aiState.value = AiTaskState.Success("Receipt scanned: ${parsed.merchant}")
            } catch (e: TimeoutCancellationException) {
                _aiState.value = AiTaskState.Error("Receipt scan timed out. Please retry.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Receipt scan failed", e)
                _aiState.value = AiTaskState.Error(e.localizedMessage ?: "Could not analyze receipt.")
            }
        }
    }

    fun addExpense(
        title: String,
        merchant: String,
        category: String,
        amount: Double,
        paidByUid: String,
        splitAmongUids: List<String>,
        dateEpochDay: Long,
        receiptSummary: String? = null
    ) {
        val trip = selectedTrip.value ?: return
        viewModelScope.launch {
            val paidName = trip.memberNames[paidByUid] ?: "Traveler"
            val res = repository.addExpense(
                trip,
                TripExpense(
                    title = title,
                    merchant = merchant,
                    category = category,
                    amount = amount,
                    currency = trip.currency,
                    paidByUid = paidByUid,
                    paidByName = paidName,
                    splitAmongUids = splitAmongUids.ifEmpty { trip.memberUids },
                    settledUids = emptyList(),
                    dateEpochDay = dateEpochDay,
                    receiptSummary = receiptSummary
                )
            )
            res.onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to save expense" }
        }
    }

    fun markSettlementDone(transfer: SettlementTransfer) {
        val trip = selectedTrip.value ?: return
        val expenses = (expensesState.value as? UiState.Success)?.data.orEmpty()
        viewModelScope.launch {
            repository.settleTransfer(trip.id, expenses, transfer.fromUid, transfer.toUid)
                .onSuccess { _toastMessage.value = "Marked settled" }
                .onFailure { _toastMessage.value = it.localizedMessage ?: "Failed to settle" }
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceNavigator.shutdown()
    }
}
