package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.CachedExpenseEntity
import com.example.data.local.CachedMemoryEntity
import com.example.data.local.CachedStopEntity
import com.example.data.local.CachedTripEntity
import com.example.data.local.ConnectivityMonitor
import com.example.data.local.OfflineMapRegionEntity
import com.example.data.local.PendingSyncEntity
import com.example.data.local.TravelCacheDao
import com.example.data.model.AppLanguage
import com.example.data.model.DarkModePreference
import com.example.data.model.ItineraryStop
import com.example.data.model.MemberLocation
import com.example.data.model.MemoryEntry
import com.example.data.model.SettlementTransfer
import com.example.data.model.Trip
import com.example.data.model.TripExpense
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

private const val TAG = "TravelRepository"

object SplitBillCalculator {
    /**
     * Computes fair minimum-transfer settlements across all unsettled expenses in a trip.
     */
    fun computeSettlements(
        expenses: List<TripExpense>,
        memberNames: Map<String, String>,
        currency: String
    ): List<SettlementTransfer> {
        val netBalances = mutableMapOf<String, Double>()

        expenses.forEach { expense ->
            val participants = expense.splitAmongUids.ifEmpty { listOf(expense.paidByUid) }.distinct()
            if (participants.isEmpty()) return@forEach
            val share = expense.amount / participants.size.toDouble()

            participants.forEach { participantUid ->
                if (participantUid != expense.paidByUid && participantUid !in expense.settledUids) {
                    netBalances[participantUid] = (netBalances[participantUid] ?: 0.0) - share
                    netBalances[expense.paidByUid] = (netBalances[expense.paidByUid] ?: 0.0) + share
                }
            }
        }

        val debtors = netBalances.filter { it.value < -0.5 }
            .map { it.key to abs(it.value) }
            .sortedByDescending { it.second }
            .toMutableList()

        val creditors = netBalances.filter { it.value > 0.5 }
            .map { it.key to it.value }
            .sortedByDescending { it.second }
            .toMutableList()

        val transfers = mutableListOf<SettlementTransfer>()
        var i = 0
        var j = 0
        while (i < debtors.size && j < creditors.size) {
            val (debtorUid, debtAmt) = debtors[i]
            val (creditorUid, creditAmt) = creditors[j]
            val transferAmt = minOf(debtAmt, creditAmt)
            if (transferAmt > 0.5) {
                transfers += SettlementTransfer(
                    fromUid = debtorUid,
                    fromName = memberNames[debtorUid] ?: "Traveler",
                    toUid = creditorUid,
                    toName = memberNames[creditorUid] ?: "Traveler",
                    amount = transferAmt,
                    currency = currency
                )
            }
            val remDebt = debtAmt - transferAmt
            val remCredit = creditAmt - transferAmt
            if (remDebt <= 0.5) i++ else debtors[i] = debtorUid to remDebt
            if (remCredit <= 0.5) j++ else creditors[j] = creditorUid to remCredit
        }
        return transfers
    }
}

class TravelRepository(
    private val db: FirebaseFirestore,
    private val dao: TravelCacheDao,
    private val connectivity: ConnectivityMonitor,
    private val auth: FirebaseAuth
) {
    constructor(context: Context, dao: TravelCacheDao, connectivity: ConnectivityMonitor) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        dao = dao,
        connectivity = connectivity,
        auth = FirebaseAuth.getInstance()
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun currentDisplayName(): String =
        auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.email?.substringBefore("@")
            ?: "Traveler"

    val pendingSyncCountFlow: Flow<Int> = dao.observePendingOps().map { it.size }

    suspend fun syncUserProfile(language: AppLanguage, darkMode: DarkModePreference): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val ref = db.collection("users").document(uid)
            docPath = ref.path
            val snap = ref.get().await()
            if (!snap.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to currentDisplayName().take(80),
                    "preferredLanguage" to language.code,
                    "darkModePreference" to darkMode.name,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
            } else {
                ref.update(
                    mapOf(
                        "preferredLanguage" to language.code,
                        "darkModePreference" to darkMode.name,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // --- TRIPS ---

    fun observeTrips(userId: String): Flow<List<Trip>> =
        db.collection("trips")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(Trip::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.startDateEpochDay }
            }
            .onEach { trips ->
                if (trips.isNotEmpty()) {
                    dao.upsertTrips(trips.map { it.toCacheEntity() })
                }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId && firestoreError != null) {
                    handleFirestoreError(firestoreError, OperationType.LIST, "trips")
                }
                throw error
            }

    fun observeCachedTrips(): Flow<List<Trip>> =
        dao.observeTrips().map { list -> list.map { it.toDomain() } }

    suspend fun createTrip(
        title: String,
        destination: String,
        startEpochDay: Long,
        endEpochDay: Long,
        budgetAmount: Double,
        currency: String
    ): Result<Trip> {
        var docPath = "trips"
        return try {
            val uid = requireUserId()
            val name = currentDisplayName().take(80)
            val tripRef = db.collection("trips").document()
            docPath = tripRef.path
            val inviteCode = generateInviteCode()
            val safeTitle = title.trim().ifBlank { destination.trim() }.take(100)
            val safeDest = destination.trim().take(100)
            val safeEnd = maxOf(startEpochDay, endEpochDay)
            val safeCurrency = currency.trim().uppercase().take(6).ifBlank { "IDR" }

            val tripPayload = mapOf(
                "ownerId" to uid,
                "memberUids" to listOf(uid),
                "memberNames" to mapOf(uid to name),
                "title" to safeTitle,
                "destination" to safeDest,
                "startDateEpochDay" to startEpochDay,
                "endDateEpochDay" to safeEnd,
                "budgetAmount" to budgetAmount.coerceAtLeast(0.0),
                "currency" to safeCurrency,
                "inviteCode" to inviteCode,
                "offlineDownloaded" to true,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            val invitePayload = mapOf(
                "tripId" to tripRef.id,
                "tripTitle" to safeTitle,
                "destination" to safeDest,
                "ownerId" to uid,
                "createdAt" to FieldValue.serverTimestamp()
            )

            val domainTrip = Trip(
                id = tripRef.id,
                ownerId = uid,
                memberUids = listOf(uid),
                memberNames = mapOf(uid to name),
                title = safeTitle,
                destination = safeDest,
                startDateEpochDay = startEpochDay,
                endDateEpochDay = safeEnd,
                budgetAmount = budgetAmount.coerceAtLeast(0.0),
                currency = safeCurrency,
                inviteCode = inviteCode,
                offlineDownloaded = true
            )

            dao.upsertTrip(domainTrip.toCacheEntity())
            dao.upsertOfflineRegion(
                OfflineMapRegionEntity(
                    tripId = tripRef.id,
                    regionName = safeDest,
                    centerLat = -8.5069,
                    centerLon = 115.2625,
                    downloadedAtMillis = System.currentTimeMillis(),
                    weatherCacheJson = null,
                    culinaryCacheJson = null
                )
            )

            tripRef.set(tripPayload).await()
            db.collection("trip_invites").document(inviteCode).set(invitePayload).await()
            Result.success(domainTrip)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun joinTripByInviteCode(rawCode: String): Result<String> {
        val code = rawCode.trim().uppercase()
        var docPath = "trip_invites/$code"
        return try {
            val uid = requireUserId()
            val name = currentDisplayName().take(80)
            require(code.matches(Regex("^[A-Z0-9]{4,16}$"))) { "Invalid invite code format." }

            val inviteSnap = db.collection("trip_invites").document(code).get().await()
            if (!inviteSnap.exists()) {
                return Result.failure(IllegalArgumentException("Invite code not found."))
            }
            val tripId = inviteSnap.getString("tripId")
                ?: return Result.failure(IllegalStateException("Invite is missing tripId."))

            val tripRef = db.collection("trips").document(tripId)
            docPath = tripRef.path
            tripRef.update(
                mapOf(
                    "memberUids" to FieldValue.arrayUnion(uid),
                    "memberNames.$uid" to name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            Result.success(tripId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- ITINERARY STOPS ---

    fun observeStops(tripId: String, userId: String): Flow<List<ItineraryStop>> =
        db.collection("trips").document(tripId).collection("stops")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(ItineraryStop::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedWith(compareBy<ItineraryStop> { it.dayNumber }.thenBy { it.timeLabel })
            }
            .onEach { stops ->
                dao.upsertStops(stops.map { it.toCacheEntity(tripId) })
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId && firestoreError != null) {
                    handleFirestoreError(firestoreError, OperationType.LIST, "trips/$tripId/stops")
                }
                throw error
            }

    fun observeCachedStops(tripId: String): Flow<List<ItineraryStop>> =
        dao.observeStops(tripId).map { list -> list.map { it.toDomain() } }

    suspend fun addStop(trip: Trip, stop: ItineraryStop): Result<Unit> {
        val docId = stop.id.ifBlank { UUID.randomUUID().toString().replace("-", "").take(20) }
        val docPath = "trips/${trip.id}/stops/$docId"
        return try {
            val uid = requireUserId()
            val members = (trip.memberUids + uid).distinct()
            val safeStop = stop.copy(
                id = docId,
                userId = uid,
                memberUids = members,
                title = stop.title.trim().take(120),
                category = stop.category.trim().take(40).ifBlank { "Attraction" },
                notes = stop.notes.trim().take(1000),
                timeLabel = stop.timeLabel.trim().take(20).ifBlank { "09:00" },
                estimatedCost = stop.estimatedCost.coerceAtLeast(0.0)
            )

            // Always persist locally first for instant offline UI
            dao.upsertStop(safeStop.toCacheEntity(trip.id))

            val payload = mapOf(
                "userId" to uid,
                "memberUids" to members,
                "dayNumber" to safeStop.dayNumber.coerceIn(1L, 90L),
                "dateEpochDay" to safeStop.dateEpochDay,
                "timeLabel" to safeStop.timeLabel,
                "title" to safeStop.title,
                "category" to safeStop.category,
                "notes" to safeStop.notes,
                "latitude" to safeStop.latitude,
                "longitude" to safeStop.longitude,
                "estimatedCost" to safeStop.estimatedCost,
                "visited" to safeStop.visited,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )

            if (connectivity.isCurrentlyOnline()) {
                db.collection("trips").document(trip.id)
                    .collection("stops").document(docId)
                    .set(payload)
                    .await()
            } else {
                enqueueOp("ADD_STOP", trip.id, docId, JSONObject(payload.filterKeys { it != "createdAt" && it != "updatedAt" }).toString())
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!connectivity.isCurrentlyOnline()) {
                Result.success(Unit)
            } else {
                handleFirestoreError(e, OperationType.CREATE, docPath)
                Result.failure(e)
            }
        }
    }

    suspend fun toggleStopVisited(tripId: String, stop: ItineraryStop): Result<Unit> {
        val docPath = "trips/$tripId/stops/${stop.id}"
        return try {
            requireUserId()
            val nextVisited = !stop.visited
            dao.upsertStop(stop.copy(visited = nextVisited).toCacheEntity(tripId))

            if (connectivity.isCurrentlyOnline()) {
                db.collection("trips").document(tripId)
                    .collection("stops").document(stop.id)
                    .update(
                        mapOf(
                            "visited" to nextVisited,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    .await()
            } else {
                val payload = JSONObject().put("visited", nextVisited).toString()
                enqueueOp("TOGGLE_STOP", tripId, stop.id, payload)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    // --- JOURNAL MEMORIES ---

    fun observeMemories(tripId: String, userId: String): Flow<List<MemoryEntry>> =
        db.collection("trips").document(tripId).collection("memories")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(MemoryEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.dateEpochDay }
            }
            .onEach { memories ->
                dao.upsertMemories(memories.map { it.toCacheEntity(tripId) })
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId && firestoreError != null) {
                    handleFirestoreError(firestoreError, OperationType.LIST, "trips/$tripId/memories")
                }
                throw error
            }

    fun observeCachedMemories(tripId: String): Flow<List<MemoryEntry>> =
        dao.observeMemories(tripId).map { list -> list.map { it.toDomain() } }

    suspend fun addMemory(trip: Trip, memory: MemoryEntry): Result<Unit> {
        val docId = memory.id.ifBlank { UUID.randomUUID().toString().replace("-", "").take(20) }
        val docPath = "trips/${trip.id}/memories/$docId"
        return try {
            val uid = requireUserId()
            val members = (trip.memberUids + uid).distinct()
            val authorName = currentDisplayName().take(80)
            val safeMemory = memory.copy(
                id = docId,
                userId = uid,
                memberUids = members,
                authorName = authorName,
                title = memory.title.trim().take(120),
                note = memory.note.trim().take(2000),
                locationName = memory.locationName.trim().take(120),
                mood = memory.mood.trim().take(30),
                photoUrl = memory.photoUrl?.take(195_000)
            )

            dao.upsertMemory(safeMemory.toCacheEntity(trip.id))

            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "memberUids" to members,
                "authorName" to authorName,
                "dateEpochDay" to safeMemory.dateEpochDay,
                "title" to safeMemory.title,
                "note" to safeMemory.note,
                "locationName" to safeMemory.locationName,
                "mood" to safeMemory.mood,
                "photoUrl" to safeMemory.photoUrl?.takeIf { it.isNotBlank() },
                "latitude" to safeMemory.latitude,
                "longitude" to safeMemory.longitude,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            if (connectivity.isCurrentlyOnline()) {
                db.collection("trips").document(trip.id)
                    .collection("memories").document(docId)
                    .set(payload)
                    .await()
            } else {
                enqueueOp("ADD_MEMORY", trip.id, docId, JSONObject(payload.filterKeys { it != "createdAt" && it != "updatedAt" }).toString())
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!connectivity.isCurrentlyOnline()) {
                Result.success(Unit)
            } else {
                handleFirestoreError(e, OperationType.CREATE, docPath)
                Result.failure(e)
            }
        }
    }

    // --- EXPENSES & SPLIT BILL ---

    fun observeExpenses(tripId: String, userId: String): Flow<List<TripExpense>> =
        db.collection("trips").document(tripId).collection("expenses")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(TripExpense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.dateEpochDay }
            }
            .onEach { expenses ->
                dao.upsertExpenses(expenses.map { it.toCacheEntity(tripId) })
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId && firestoreError != null) {
                    handleFirestoreError(firestoreError, OperationType.LIST, "trips/$tripId/expenses")
                }
                throw error
            }

    fun observeCachedExpenses(tripId: String): Flow<List<TripExpense>> =
        dao.observeExpenses(tripId).map { list -> list.map { it.toDomain() } }

    suspend fun addExpense(trip: Trip, expense: TripExpense): Result<Unit> {
        val docId = expense.id.ifBlank { UUID.randomUUID().toString().replace("-", "").take(20) }
        val docPath = "trips/${trip.id}/expenses/$docId"
        return try {
            val uid = requireUserId()
            val members = (trip.memberUids + uid).distinct()
            val paidByUid = expense.paidByUid.ifBlank { uid }
            val paidByName = expense.paidByName.ifBlank { trip.memberNames[paidByUid] ?: currentDisplayName() }.take(80)
            val splitUids = expense.splitAmongUids.ifEmpty { members }.distinct()

            val safeExpense = expense.copy(
                id = docId,
                userId = uid,
                memberUids = members,
                title = expense.title.trim().take(120),
                merchant = expense.merchant.trim().take(120),
                category = expense.category.trim().take(40).ifBlank { "Food" },
                amount = expense.amount.coerceAtLeast(1.0),
                currency = expense.currency.trim().uppercase().take(6).ifBlank { trip.currency },
                paidByUid = paidByUid,
                paidByName = paidByName,
                splitAmongUids = splitUids,
                settledUids = expense.settledUids.distinct(),
                receiptSummary = expense.receiptSummary?.take(500)
            )

            dao.upsertExpense(safeExpense.toCacheEntity(trip.id))

            val payload = mutableMapOf<String, Any?>(
                "userId" to uid,
                "memberUids" to members,
                "title" to safeExpense.title,
                "merchant" to safeExpense.merchant,
                "category" to safeExpense.category,
                "amount" to safeExpense.amount,
                "currency" to safeExpense.currency,
                "paidByUid" to safeExpense.paidByUid,
                "paidByName" to safeExpense.paidByName,
                "splitAmongUids" to safeExpense.splitAmongUids,
                "settledUids" to safeExpense.settledUids,
                "dateEpochDay" to safeExpense.dateEpochDay,
                "receiptSummary" to safeExpense.receiptSummary?.takeIf { it.isNotBlank() },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null } as Map<String, Any>

            if (connectivity.isCurrentlyOnline()) {
                db.collection("trips").document(trip.id)
                    .collection("expenses").document(docId)
                    .set(payload)
                    .await()
            } else {
                enqueueOp("ADD_EXPENSE", trip.id, docId, JSONObject(payload.filterKeys { it != "createdAt" && it != "updatedAt" }).toString())
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!connectivity.isCurrentlyOnline()) {
                Result.success(Unit)
            } else {
                handleFirestoreError(e, OperationType.CREATE, docPath)
                Result.failure(e)
            }
        }
    }

    suspend fun settleTransfer(
        tripId: String,
        expenses: List<TripExpense>,
        fromUid: String,
        toUid: String
    ): Result<Unit> {
        return try {
            requireUserId()
            val matching = expenses.filter {
                it.paidByUid == toUid && fromUid in it.splitAmongUids && fromUid !in it.settledUids
            }
            for (expense in matching) {
                val updatedSettled = (expense.settledUids + fromUid).distinct()
                dao.upsertExpense(expense.copy(settledUids = updatedSettled).toCacheEntity(tripId))
                if (connectivity.isCurrentlyOnline()) {
                    db.collection("trips").document(tripId)
                        .collection("expenses").document(expense.id)
                        .update(
                            mapOf(
                                "settledUids" to updatedSettled,
                                "updatedAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                } else {
                    val json = JSONObject().put("settledUids", JSONArray(updatedSettled)).toString()
                    enqueueOp("SETTLE_EXPENSE", tripId, expense.id, json)
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "trips/$tripId/expenses")
            Result.failure(e)
        }
    }

    // --- LIVE COLLABORATOR LOCATIONS ---

    fun observeMemberLocations(tripId: String, userId: String): Flow<List<MemberLocation>> =
        db.collection("trips").document(tripId).collection("locations")
            .whereArrayContains("memberUids", userId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(MemberLocation::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                if (auth.currentUser?.uid == userId && firestoreError != null) {
                    handleFirestoreError(firestoreError, OperationType.LIST, "trips/$tripId/locations")
                }
                throw error
            }

    suspend fun updateMyLocation(
        trip: Trip,
        latitude: Double,
        longitude: Double,
        statusMessage: String,
        sharing: Boolean
    ): Result<Unit> {
        var docPath = "trips/${trip.id}/locations"
        return try {
            val uid = requireUserId()
            val members = (trip.memberUids + uid).distinct()
            val ref = db.collection("trips").document(trip.id)
                .collection("locations").document(uid)
            docPath = ref.path
            val payload = mapOf(
                "userId" to uid,
                "memberUids" to members,
                "displayName" to currentDisplayName().take(80),
                "latitude" to latitude,
                "longitude" to longitude,
                "statusMessage" to statusMessage.take(120),
                "sharing" to sharing,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // --- OFFLINE REGION CACHE & AUTO-SYNC ---

    fun observeOfflineRegion(tripId: String): Flow<OfflineMapRegionEntity?> =
        dao.observeOfflineRegion(tripId)

    suspend fun saveOfflineRegion(
        tripId: String,
        regionName: String,
        lat: Double,
        lon: Double,
        weatherJson: String?,
        culinaryJson: String?
    ) {
        dao.upsertOfflineRegion(
            OfflineMapRegionEntity(
                tripId = tripId,
                regionName = regionName,
                centerLat = lat,
                centerLon = lon,
                downloadedAtMillis = System.currentTimeMillis(),
                weatherCacheJson = weatherJson,
                culinaryCacheJson = culinaryJson
            )
        )
    }

    private suspend fun enqueueOp(opType: String, tripId: String, docId: String, payloadJson: String) {
        dao.enqueuePendingOp(
            PendingSyncEntity(
                opId = UUID.randomUUID().toString(),
                opType = opType,
                tripId = tripId,
                targetDocId = docId,
                payloadJson = payloadJson,
                createdAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun flushPendingSync(): Int {
        if (!connectivity.isCurrentlyOnline()) return 0
        val uid = auth.currentUser?.uid ?: return 0
        val ops = dao.getPendingOpsOnce()
        var syncedCount = 0

        for (op in ops) {
            try {
                val json = JSONObject(op.payloadJson)
                when (op.opType) {
                    "ADD_STOP" -> {
                        val map = jsonToMap(json).toMutableMap()
                        map["userId"] = uid
                        map["createdAt"] = FieldValue.serverTimestamp()
                        map["updatedAt"] = FieldValue.serverTimestamp()
                        db.collection("trips").document(op.tripId)
                            .collection("stops").document(op.targetDocId)
                            .set(map).await()
                    }
                    "TOGGLE_STOP" -> {
                        db.collection("trips").document(op.tripId)
                            .collection("stops").document(op.targetDocId)
                            .update(
                                mapOf(
                                    "visited" to json.optBoolean("visited", true),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                    }
                    "ADD_MEMORY" -> {
                        val map = jsonToMap(json).toMutableMap()
                        map["userId"] = uid
                        map["createdAt"] = FieldValue.serverTimestamp()
                        map["updatedAt"] = FieldValue.serverTimestamp()
                        db.collection("trips").document(op.tripId)
                            .collection("memories").document(op.targetDocId)
                            .set(map).await()
                    }
                    "ADD_EXPENSE" -> {
                        val map = jsonToMap(json).toMutableMap()
                        map["userId"] = uid
                        map["createdAt"] = FieldValue.serverTimestamp()
                        map["updatedAt"] = FieldValue.serverTimestamp()
                        db.collection("trips").document(op.tripId)
                            .collection("expenses").document(op.targetDocId)
                            .set(map).await()
                    }
                    "SETTLE_EXPENSE" -> {
                        val settled = json.optJSONArray("settledUids")?.let { arr ->
                            (0 until arr.length()).map { arr.getString(it) }
                        } ?: emptyList()
                        db.collection("trips").document(op.tripId)
                            .collection("expenses").document(op.targetDocId)
                            .update(
                                mapOf(
                                    "settledUids" to settled,
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                    }
                }
                dao.removePendingOp(op.opId)
                syncedCount++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Deferred sync op ${op.opId} failed, will retry later: ${e.message}")
            }
        }
        return syncedCount
    }

    private fun jsonToMap(json: JSONObject): Map<String, Any> {
        val map = mutableMapOf<String, Any>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = json.get(k)
            when (v) {
                is JSONArray -> map[k] = (0 until v.length()).map { v.get(it) }
                is JSONObject -> map[k] = jsonToMap(v)
                JSONObject.NULL -> Unit
                else -> map[k] = v
            }
        }
        return map
    }

    private fun generateInviteCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars.random() }.joinToString("")
    }
}

// --- MAPPERS ---

private fun Trip.toCacheEntity(): CachedTripEntity {
    val namesObj = JSONObject()
    memberNames.forEach { (k, v) -> namesObj.put(k, v) }
    return CachedTripEntity(
        id = id,
        ownerId = ownerId,
        memberUidsCsv = memberUids.joinToString(","),
        memberNamesJson = namesObj.toString(),
        title = title,
        destination = destination,
        startDateEpochDay = startDateEpochDay,
        endDateEpochDay = endDateEpochDay,
        budgetAmount = budgetAmount,
        currency = currency,
        inviteCode = inviteCode,
        offlineDownloaded = offlineDownloaded,
        updatedAtMillis = System.currentTimeMillis()
    )
}

private fun CachedTripEntity.toDomain(): Trip {
    val namesMap = mutableMapOf<String, String>()
    runCatching {
        val obj = JSONObject(memberNamesJson)
        obj.keys().forEach { k -> namesMap[k] = obj.getString(k) }
    }
    return Trip(
        id = id,
        ownerId = ownerId,
        memberUids = memberUidsCsv.split(",").filter { it.isNotBlank() },
        memberNames = namesMap,
        title = title,
        destination = destination,
        startDateEpochDay = startDateEpochDay,
        endDateEpochDay = endDateEpochDay,
        budgetAmount = budgetAmount,
        currency = currency,
        inviteCode = inviteCode,
        offlineDownloaded = offlineDownloaded
    )
}

private fun ItineraryStop.toCacheEntity(tripId: String) = CachedStopEntity(
    id = id,
    tripId = tripId,
    userId = userId,
    memberUidsCsv = memberUids.joinToString(","),
    dayNumber = dayNumber,
    dateEpochDay = dateEpochDay,
    timeLabel = timeLabel,
    title = title,
    category = category,
    notes = notes,
    latitude = latitude,
    longitude = longitude,
    estimatedCost = estimatedCost,
    visited = visited
)

private fun CachedStopEntity.toDomain() = ItineraryStop(
    id = id,
    userId = userId,
    memberUids = memberUidsCsv.split(",").filter { it.isNotBlank() },
    dayNumber = dayNumber,
    dateEpochDay = dateEpochDay,
    timeLabel = timeLabel,
    title = title,
    category = category,
    notes = notes,
    latitude = latitude,
    longitude = longitude,
    estimatedCost = estimatedCost,
    visited = visited
)

private fun MemoryEntry.toCacheEntity(tripId: String) = CachedMemoryEntity(
    id = id,
    tripId = tripId,
    userId = userId,
    memberUidsCsv = memberUids.joinToString(","),
    authorName = authorName,
    dateEpochDay = dateEpochDay,
    title = title,
    note = note,
    locationName = locationName,
    mood = mood,
    localPhotoUri = photoUrl,
    photoUrl = photoUrl,
    latitude = latitude,
    longitude = longitude,
    createdAtMillis = createdAt?.toDate()?.time ?: System.currentTimeMillis()
)

private fun CachedMemoryEntity.toDomain() = MemoryEntry(
    id = id,
    userId = userId,
    memberUids = memberUidsCsv.split(",").filter { it.isNotBlank() },
    authorName = authorName,
    dateEpochDay = dateEpochDay,
    title = title,
    note = note,
    locationName = locationName,
    mood = mood,
    photoUrl = photoUrl ?: localPhotoUri,
    latitude = latitude,
    longitude = longitude
)

private fun TripExpense.toCacheEntity(tripId: String) = CachedExpenseEntity(
    id = id,
    tripId = tripId,
    userId = userId,
    memberUidsCsv = memberUids.joinToString(","),
    title = title,
    merchant = merchant,
    category = category,
    amount = amount,
    currency = currency,
    paidByUid = paidByUid,
    paidByName = paidByName,
    splitAmongUidsCsv = splitAmongUids.joinToString(","),
    settledUidsCsv = settledUids.joinToString(","),
    dateEpochDay = dateEpochDay,
    receiptSummary = receiptSummary
)

private fun CachedExpenseEntity.toDomain() = TripExpense(
    id = id,
    userId = userId,
    memberUids = memberUidsCsv.split(",").filter { it.isNotBlank() },
    title = title,
    merchant = merchant,
    category = category,
    amount = amount,
    currency = currency,
    paidByUid = paidByUid,
    paidByName = paidByName,
    splitAmongUids = splitAmongUidsCsv.split(",").filter { it.isNotBlank() },
    settledUids = settledUidsCsv.split(",").filter { it.isNotBlank() },
    dateEpochDay = dateEpochDay,
    receiptSummary = receiptSummary
)
