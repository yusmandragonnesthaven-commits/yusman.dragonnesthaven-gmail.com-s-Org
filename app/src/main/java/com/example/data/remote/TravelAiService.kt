package com.example.data.remote

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.AppLanguage
import com.example.data.model.CulinarySpot
import com.example.data.model.HiddenGemSpot
import com.example.data.model.ParsedReceipt
import com.example.data.model.TrafficAlert
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "TravelAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class AiStopDraft(
    val dayNumber: Int,
    val timeLabel: String,
    val title: String,
    val category: String,
    val notes: String,
    val latitude: Double,
    val longitude: Double,
    val estimatedCost: Double
)

data class LocalExploreInsights(
    val trafficAlert: TrafficAlert,
    val culinarySpots: List<CulinarySpot>
)

class TravelAiService {

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private suspend fun streamJson(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptText: String
    ): String {
        return runWithFallback(primary, fallback) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptText).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }
    }

    // 1. Itinerary Generator Schema & Models
    private val itinerarySchema = Schema.obj(
        properties = mapOf(
            "stops" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "dayNumber" to Schema.integer(description = "Day number starting from 1"),
                        "timeLabel" to Schema.string(description = "24-hour time e.g. 09:00"),
                        "title" to Schema.string(description = "Place or activity name"),
                        "category" to Schema.string(description = "Category: Nature, Culture, Culinary, HiddenGem, or Transit"),
                        "notes" to Schema.string(description = "Practical tips and highlight"),
                        "latitude" to Schema.double(description = "Approximate latitude"),
                        "longitude" to Schema.double(description = "Approximate longitude"),
                        "estimatedCost" to Schema.double(description = "Estimated cost in requested currency")
                    )
                ),
                description = "Ordered itinerary stops across the days"
            )
        )
    )

    private fun itineraryConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = itinerarySchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryItineraryModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = itineraryConfig(ThinkingLevel.LOW))
    }

    private val fallbackItineraryModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = itineraryConfig(ThinkingLevel.MINIMAL))
    }

    suspend fun generateBudgetItinerary(
        destination: String,
        days: Int,
        budget: Double,
        currency: String,
        preferences: String,
        language: AppLanguage
    ): List<AiStopDraft> {
        val langName = languageInstruction(language)
        val prompt = """
            Create a practical $days-day travel itinerary for "$destination" with a total budget of $budget $currency.
            Traveler preferences: ${preferences.ifBlank { "scenic spots, authentic local culture, local food, hidden gems" }}.
            Include 3 stops per day (up to ${days.coerceIn(1, 5) * 3} stops total) with realistic coordinates, timing, and cost estimates staying within budget.
            Write all titles, categories, and notes in $langName.
        """.trimIndent()

        val jsonStr = streamJson(primaryItineraryModel, fallbackItineraryModel, prompt)
        if (jsonStr.isBlank()) throw IllegalStateException("AI returned empty itinerary response.")
        val root = JSONObject(jsonStr)
        val arr = root.getJSONArray("stops")
        return (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            AiStopDraft(
                dayNumber = obj.optInt("dayNumber", 1).coerceIn(1, 30),
                timeLabel = obj.optString("timeLabel", "09:00").take(20),
                title = obj.optString("title", "Attraction").take(120),
                category = obj.optString("category", "Attraction").take(40),
                notes = obj.optString("notes", "").take(900),
                latitude = obj.optDouble("latitude", -8.5069),
                longitude = obj.optDouble("longitude", 115.2625),
                estimatedCost = obj.optDouble("estimatedCost", 0.0).coerceAtLeast(0.0)
            )
        }
    }

    // 2. Hidden Gems Schema & Models
    private val hiddenGemsSchema = Schema.obj(
        properties = mapOf(
            "gems" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(description = "Name of hidden gem attraction"),
                        "area" to Schema.string(description = "Neighborhood or district"),
                        "description" to Schema.string(description = "Why it is special and off-the-beaten-path"),
                        "bestTime" to Schema.string(description = "Best time of day to visit"),
                        "estimatedCost" to Schema.double(description = "Estimated ticket/cost"),
                        "latitude" to Schema.double(),
                        "longitude" to Schema.double()
                    )
                )
            )
        )
    )

    private fun gemsConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = hiddenGemsSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryGemsModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = gemsConfig(ThinkingLevel.LOW))
    }

    private val fallbackGemsModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = gemsConfig(ThinkingLevel.MINIMAL))
    }

    suspend fun recommendHiddenGems(
        destination: String,
        preferences: String,
        currency: String,
        language: AppLanguage
    ): List<HiddenGemSpot> {
        val langName = languageInstruction(language)
        val prompt = """
            Recommend 4 authentic hidden gem tourist spots near "$destination" tailored to preferences: "$preferences".
            Avoid mainstream tourist traps; highlight quiet viewpoints, artisan villages, secret waterfalls, or local heritage corners.
            Provide estimated cost in $currency and accurate coordinates.
            Respond in $langName.
        """.trimIndent()

        val jsonStr = streamJson(primaryGemsModel, fallbackGemsModel, prompt)
        if (jsonStr.isBlank()) throw IllegalStateException("AI returned empty hidden gems response.")
        val arr = JSONObject(jsonStr).getJSONArray("gems")
        return (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            HiddenGemSpot(
                name = obj.optString("name", "Hidden Gem"),
                area = obj.optString("area", destination),
                description = obj.optString("description", ""),
                bestTime = obj.optString("bestTime", "07:00"),
                estimatedCost = obj.optDouble("estimatedCost", 0.0).coerceAtLeast(0.0),
                latitude = obj.optDouble("latitude", -8.5069),
                longitude = obj.optDouble("longitude", 115.2625)
            )
        }
    }

    // 3. Local Culinary & Traffic Insights Schema
    private val localInsightsSchema = Schema.obj(
        properties = mapOf(
            "trafficRouteName" to Schema.string(),
            "trafficSeverity" to Schema.enumeration(listOf("SMOOTH", "MODERATE", "HEAVY")),
            "delayMinutes" to Schema.integer(),
            "trafficAdvice" to Schema.string(),
            "culinary" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(),
                        "specialty" to Schema.string(),
                        "distanceLabel" to Schema.string(),
                        "priceRange" to Schema.string(),
                        "rating" to Schema.string(),
                        "latitude" to Schema.double(),
                        "longitude" to Schema.double()
                    )
                )
            )
        )
    )

    private fun insightsConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = localInsightsSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryInsightsModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = insightsConfig(ThinkingLevel.LOW))
    }

    private val fallbackInsightsModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = insightsConfig(ThinkingLevel.MINIMAL))
    }

    suspend fun getLocalInsightsAndCulinary(
        destination: String,
        latitude: Double,
        longitude: Double,
        weatherSummary: String,
        language: AppLanguage
    ): LocalExploreInsights {
        val langName = languageInstruction(language)
        val prompt = """
            For traveler currently near "$destination" (lat=$latitude, lon=$longitude), weather: "$weatherSummary":
            1. Provide realistic road traffic status and route advice for major tourist roads around this area.
            2. Recommend 4 authentic nearby local culinary spots (warung, street food, cafe, or local restaurant) with specialty dish, approximate distance, price range, and coordinates.
            Write all text in $langName.
        """.trimIndent()

        val jsonStr = streamJson(primaryInsightsModel, fallbackInsightsModel, prompt)
        if (jsonStr.isBlank()) throw IllegalStateException("AI returned empty local insights.")
        val root = JSONObject(jsonStr)
        val traffic = TrafficAlert(
            routeName = root.optString("trafficRouteName", destination),
            severity = root.optString("trafficSeverity", "MODERATE"),
            delayMinutes = root.optInt("delayMinutes", 10).coerceAtLeast(0),
            advice = root.optString("trafficAdvice", "")
        )
        val arr = root.getJSONArray("culinary")
        val spots = (0 until arr.length()).map { i ->
            val obj = arr.getJSONObject(i)
            CulinarySpot(
                name = obj.optString("name", "Local Warung"),
                specialty = obj.optString("specialty", ""),
                distanceLabel = obj.optString("distanceLabel", "500 m"),
                priceRange = obj.optString("priceRange", "$$"),
                rating = obj.optString("rating", "4.7"),
                latitude = obj.optDouble("latitude", latitude),
                longitude = obj.optDouble("longitude", longitude)
            )
        }
        return LocalExploreInsights(traffic, spots)
    }

    // 4. Multimodal Receipt Scanner
    private val receiptSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Short expense label"),
            "merchant" to Schema.string(description = "Store or restaurant name"),
            "category" to Schema.string(description = "Food, Transport, Lodging, Ticket, or Shopping"),
            "totalAmount" to Schema.double(description = "Final grand total paid"),
            "currency" to Schema.string(description = "3-letter currency code e.g. IDR, USD, JPY"),
            "summary" to Schema.string(description = "Brief list of purchased items")
        )
    )

    private fun receiptConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = receiptSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryReceiptModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = receiptConfig(ThinkingLevel.LOW))
    }

    private val fallbackReceiptModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = receiptConfig(ThinkingLevel.MINIMAL))
    }

    suspend fun scanReceipt(
        bitmap: Bitmap,
        defaultCurrency: String,
        language: AppLanguage
    ): ParsedReceipt {
        val langName = languageInstruction(language)
        val promptContent = content {
            image(bitmap)
            text(
                """
                Extract the receipt details carefully from this image.
                If currency is unclear, default to $defaultCurrency.
                Write title and summary in $langName.
                """.trimIndent()
            )
        }

        val jsonStr = runWithFallback(primaryReceiptModel, fallbackReceiptModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }
        if (jsonStr.isBlank()) throw IllegalStateException("AI could not read receipt.")
        val obj = JSONObject(jsonStr)
        return ParsedReceipt(
            title = obj.optString("title", "Receipt Expense").take(120),
            merchant = obj.optString("merchant", "Merchant").take(120),
            category = obj.optString("category", "Food").take(40),
            totalAmount = obj.optDouble("totalAmount", 0.0).coerceAtLeast(1.0),
            currency = obj.optString("currency", defaultCurrency).take(6).uppercase(),
            summary = obj.optString("summary", "").take(450)
        )
    }

    // 5. AI Voice Navigation Guidance (Streaming)
    private fun navConfig(level: ThinkingLevel) = generationConfig {
        maxOutputTokens = 1024
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryNavModel by lazy {
        Firebase.ai.generativeModel("gemini-4-hydrogen", generationConfig = navConfig(ThinkingLevel.LOW))
    }

    private val fallbackNavModel by lazy {
        Firebase.ai.generativeModel("gemini-3.5-flash-lite", generationConfig = navConfig(ThinkingLevel.MINIMAL))
    }

    suspend fun generateVoiceNavigationGuidance(
        originLabel: String,
        destinationTitle: String,
        destinationNotes: String,
        weatherSummary: String,
        trafficSummary: String,
        language: AppLanguage,
        onChunk: (String) -> Unit
    ): String {
        val langName = languageInstruction(language)
        val prompt = """
            You are an AI voice travel navigator speaking directly to a traveler.
            Route: From "$originLabel" to "$destinationTitle".
            Destination info: "$destinationNotes".
            Current weather: "$weatherSummary".
            Traffic condition: "$trafficSummary".
            Give clear, friendly, spoken-ready step-by-step navigation cues (3-4 concise sentences, no markdown or bullet symbols) including a safety/weather/traffic tip and one local highlight at arrival.
            Respond strictly in $langName.
        """.trimIndent()

        return runWithFallback(primaryNavModel, fallbackNavModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onChunk(buffer.toString())
                }
            }
            buffer.toString()
        }
    }

    private fun languageInstruction(language: AppLanguage): String = when (language) {
        AppLanguage.INDONESIAN -> "Indonesian (Bahasa Indonesia)"
        AppLanguage.ENGLISH -> "English"
        AppLanguage.JAPANESE -> "Japanese (日本語)"
        AppLanguage.KOREAN -> "Korean (한국어)"
    }
}
