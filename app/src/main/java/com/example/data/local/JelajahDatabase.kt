package com.example.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "cached_trips")
data class CachedTripEntity(
    @PrimaryKey val id: String,
    val ownerId: String,
    val memberUidsCsv: String,
    val memberNamesJson: String,
    val title: String,
    val destination: String,
    val startDateEpochDay: Long,
    val endDateEpochDay: Long,
    val budgetAmount: Double,
    val currency: String,
    val inviteCode: String,
    val offlineDownloaded: Boolean,
    val updatedAtMillis: Long
)

@Entity(tableName = "cached_stops")
data class CachedStopEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val userId: String,
    val memberUidsCsv: String,
    val dayNumber: Long,
    val dateEpochDay: Long,
    val timeLabel: String,
    val title: String,
    val category: String,
    val notes: String,
    val latitude: Double,
    val longitude: Double,
    val estimatedCost: Double,
    val visited: Boolean
)

@Entity(tableName = "cached_memories")
data class CachedMemoryEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val userId: String,
    val memberUidsCsv: String,
    val authorName: String,
    val dateEpochDay: Long,
    val title: String,
    val note: String,
    val locationName: String,
    val mood: String,
    val localPhotoUri: String?,
    val photoUrl: String?,
    val latitude: Double,
    val longitude: Double,
    val createdAtMillis: Long
)

@Entity(tableName = "cached_expenses")
data class CachedExpenseEntity(
    @PrimaryKey val id: String,
    val tripId: String,
    val userId: String,
    val memberUidsCsv: String,
    val title: String,
    val merchant: String,
    val category: String,
    val amount: Double,
    val currency: String,
    val paidByUid: String,
    val paidByName: String,
    val splitAmongUidsCsv: String,
    val settledUidsCsv: String,
    val dateEpochDay: Long,
    val receiptSummary: String?
)

@Entity(tableName = "offline_map_regions")
data class OfflineMapRegionEntity(
    @PrimaryKey val tripId: String,
    val regionName: String,
    val centerLat: Double,
    val centerLon: Double,
    val downloadedAtMillis: Long,
    val weatherCacheJson: String?,
    val culinaryCacheJson: String?
)

@Entity(tableName = "pending_sync_ops")
data class PendingSyncEntity(
    @PrimaryKey val opId: String,
    val opType: String, // "ADD_STOP", "TOGGLE_STOP", "ADD_MEMORY", "ADD_EXPENSE", "SETTLE_EXPENSE"
    val tripId: String,
    val targetDocId: String,
    val payloadJson: String,
    val createdAtMillis: Long
)

@Dao
interface TravelCacheDao {
    @Query("SELECT * FROM cached_trips ORDER BY startDateEpochDay DESC")
    fun observeTrips(): Flow<List<CachedTripEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrips(trips: List<CachedTripEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrip(trip: CachedTripEntity)

    @Query("SELECT * FROM cached_stops WHERE tripId = :tripId ORDER BY dayNumber ASC, timeLabel ASC")
    fun observeStops(tripId: String): Flow<List<CachedStopEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStops(stops: List<CachedStopEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStop(stop: CachedStopEntity)

    @Query("DELETE FROM cached_stops WHERE tripId = :tripId AND id NOT IN (:keepIds)")
    suspend fun deleteRemovedStops(tripId: String, keepIds: List<String>)

    @Query("DELETE FROM cached_stops WHERE id = :stopId")
    suspend fun deleteStop(stopId: String)

    @Query("SELECT * FROM cached_memories WHERE tripId = :tripId ORDER BY dateEpochDay DESC, createdAtMillis DESC")
    fun observeMemories(tripId: String): Flow<List<CachedMemoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemories(memories: List<CachedMemoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(memory: CachedMemoryEntity)

    @Query("DELETE FROM cached_memories WHERE id = :memoryId")
    suspend fun deleteMemory(memoryId: String)

    @Query("SELECT * FROM cached_expenses WHERE tripId = :tripId ORDER BY dateEpochDay DESC")
    fun observeExpenses(tripId: String): Flow<List<CachedExpenseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpenses(expenses: List<CachedExpenseEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpense(expense: CachedExpenseEntity)

    @Query("DELETE FROM cached_expenses WHERE id = :expenseId")
    suspend fun deleteExpense(expenseId: String)

    @Query("SELECT * FROM offline_map_regions WHERE tripId = :tripId")
    fun observeOfflineRegion(tripId: String): Flow<OfflineMapRegionEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOfflineRegion(region: OfflineMapRegionEntity)

    @Query("SELECT * FROM pending_sync_ops ORDER BY createdAtMillis ASC")
    fun observePendingOps(): Flow<List<PendingSyncEntity>>

    @Query("SELECT * FROM pending_sync_ops ORDER BY createdAtMillis ASC")
    suspend fun getPendingOpsOnce(): List<PendingSyncEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueuePendingOp(op: PendingSyncEntity)

    @Query("DELETE FROM pending_sync_ops WHERE opId = :opId")
    suspend fun removePendingOp(opId: String)

    @Query("DELETE FROM cached_trips")
    suspend fun clearTrips()
}

@Database(
    entities = [
        CachedTripEntity::class,
        CachedStopEntity::class,
        CachedMemoryEntity::class,
        CachedExpenseEntity::class,
        OfflineMapRegionEntity::class,
        PendingSyncEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class JelajahDatabase : RoomDatabase() {
    abstract fun travelCacheDao(): TravelCacheDao

    companion object {
        @Volatile
        private var INSTANCE: JelajahDatabase? = null

        fun getInstance(context: android.content.Context): JelajahDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: androidx.room.Room.databaseBuilder(
                    context.applicationContext,
                    JelajahDatabase::class.java,
                    "jelajah_offline_db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
