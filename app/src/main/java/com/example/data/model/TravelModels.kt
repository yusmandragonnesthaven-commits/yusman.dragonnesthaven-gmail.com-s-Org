package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class DarkModePreference {
    AUTO, LIGHT, DARK;

    companion object {
        fun fromRaw(raw: String?): DarkModePreference =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class AppLanguage(val code: String, val label: String, val flag: String) {
    INDONESIAN("id", "Bahasa Indonesia", "ID"),
    ENGLISH("en", "English", "EN"),
    JAPANESE("ja", "日本語", "JP"),
    KOREAN("ko", "한국어", "KR");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: INDONESIAN
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val preferredLanguage: String = "id",
    val darkModePreference: String = "AUTO",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Trip(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val title: String = "",
    val destination: String = "",
    val startDateEpochDay: Long = 0L,
    val endDateEpochDay: Long = 0L,
    val budgetAmount: Double = 0.0,
    val currency: String = "IDR",
    val inviteCode: String = "",
    val offlineDownloaded: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ItineraryStop(
    @DocumentId val id: String = "",
    val userId: String = "",
    val memberUids: List<String> = emptyList(),
    val dayNumber: Long = 1L,
    val dateEpochDay: Long = 0L,
    val timeLabel: String = "09:00",
    val title: String = "",
    val category: String = "Attraction",
    val notes: String = "",
    val latitude: Double = -8.5069,
    val longitude: Double = 115.2625,
    val estimatedCost: Double = 0.0,
    val visited: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MemoryEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val memberUids: List<String> = emptyList(),
    val authorName: String = "",
    val dateEpochDay: Long = 0L,
    val title: String = "",
    val note: String = "",
    val locationName: String = "",
    val mood: String = "Happy",
    val photoUrl: String? = null,
    val latitude: Double = -8.5069,
    val longitude: Double = 115.2625,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TripExpense(
    @DocumentId val id: String = "",
    val userId: String = "",
    val memberUids: List<String> = emptyList(),
    val title: String = "",
    val merchant: String = "",
    val category: String = "Food",
    val amount: Double = 0.0,
    val currency: String = "IDR",
    val paidByUid: String = "",
    val paidByName: String = "",
    val splitAmongUids: List<String> = emptyList(),
    val settledUids: List<String> = emptyList(),
    val dateEpochDay: Long = 0L,
    val receiptSummary: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MemberLocation(
    @DocumentId val id: String = "",
    val userId: String = "",
    val memberUids: List<String> = emptyList(),
    val displayName: String = "",
    val latitude: Double = -8.5069,
    val longitude: Double = 115.2625,
    val statusMessage: String = "",
    val sharing: Boolean = true,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

data class SettlementTransfer(
    val fromUid: String,
    val fromName: String,
    val toUid: String,
    val toName: String,
    val amount: Double,
    val currency: String
)

data class WeatherSnapshot(
    val locationName: String,
    val temperatureC: Double,
    val conditionCode: Int,
    val windSpeedKmh: Double,
    val precipitationMm: Double,
    val isSevereAlert: Boolean,
    val alertTitle: String,
    val alertDetail: String,
    val fetchedAtMillis: Long,
    val isOfflineCached: Boolean = false
)

data class TrafficAlert(
    val routeName: String,
    val severity: String, // "SMOOTH", "MODERATE", "HEAVY"
    val delayMinutes: Int,
    val advice: String
)

data class CulinarySpot(
    val name: String,
    val specialty: String,
    val distanceLabel: String,
    val priceRange: String,
    val rating: String,
    val latitude: Double,
    val longitude: Double
)

data class HiddenGemSpot(
    val name: String,
    val area: String,
    val description: String,
    val bestTime: String,
    val estimatedCost: Double,
    val latitude: Double,
    val longitude: Double
)

data class ParsedReceipt(
    val title: String,
    val merchant: String,
    val category: String,
    val totalAmount: Double,
    val currency: String,
    val summary: String
)
