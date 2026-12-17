package com.example.data.remote

import com.example.data.model.AppLanguage
import com.example.data.model.WeatherSnapshot
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

data class OpenMeteoResponse(
    val current: CurrentWeather? = null
)

data class CurrentWeather(
    @Json(name = "temperature_2m") val temperature2m: Double = 28.0,
    @Json(name = "weather_code") val weatherCode: Int = 0,
    @Json(name = "wind_speed_10m") val windSpeed10m: Double = 8.0,
    val precipitation: Double = 0.0
)

interface OpenMeteoApi {
    @GET("v1/forecast")
    suspend fun getCurrentWeather(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("current") current: String = "temperature_2m,weather_code,wind_speed_10m,precipitation",
        @Query("timezone") timezone: String = "auto"
    ): OpenMeteoResponse
}

object WeatherService {
    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val api: OpenMeteoApi by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.open-meteo.com/")
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(OpenMeteoApi::class.java)
    }

    suspend fun fetchWeather(
        locationName: String,
        latitude: Double,
        longitude: Double,
        language: AppLanguage
    ): WeatherSnapshot {
        val response = api.getCurrentWeather(latitude, longitude)
        val current = response.current ?: CurrentWeather()
        val isSevere = current.weatherCode >= 65 || current.windSpeed10m >= 35.0 || current.precipitation >= 5.0
        val (alertTitle, alertDetail) = buildAlertCopy(current, language, isSevere)
        return WeatherSnapshot(
            locationName = locationName,
            temperatureC = current.temperature2m,
            conditionCode = current.weatherCode,
            windSpeedKmh = current.windSpeed10m,
            precipitationMm = current.precipitation,
            isSevereAlert = isSevere,
            alertTitle = alertTitle,
            alertDetail = alertDetail,
            fetchedAtMillis = System.currentTimeMillis(),
            isOfflineCached = false
        )
    }

    private fun buildAlertCopy(
        c: CurrentWeather,
        lang: AppLanguage,
        isSevere: Boolean
    ): Pair<String, String> {
        return if (isSevere) {
            when (lang) {
                AppLanguage.INDONESIAN ->
                    "Peringatan Cuaca Buruk" to "Hujan lebat / angin kencang (${c.windSpeed10m.toInt()} km/j). Pertimbangkan destinasi indoor atau tunda perjalanan."
                AppLanguage.JAPANESE ->
                    "悪天候アラート" to "強い雨または強風 (${c.windSpeed10m.toInt()} km/h)。屋内スポットへの変更を検討してください。"
                AppLanguage.KOREAN ->
                    "악천후 경보" to "폭우 또는 강풍 (${c.windSpeed10m.toInt()} km/h). 실내 일정으로 조정을 권장합니다."
                AppLanguage.ENGLISH ->
                    "Severe Weather Alert" to "Heavy rain / strong wind (${c.windSpeed10m.toInt()} km/h). Consider indoor stops or delaying transit."
            }
        } else {
            val desc = weatherCodeLabel(c.weatherCode, lang)
            when (lang) {
                AppLanguage.INDONESIAN -> desc to "Kondisi aman untuk menjelajah (${c.temperature2m.toInt()}°C, angin ${c.windSpeed10m.toInt()} km/j)."
                AppLanguage.JAPANESE -> desc to "観光に適した天気です (${c.temperature2m.toInt()}°C・風速 ${c.windSpeed10m.toInt()} km/h)。"
                AppLanguage.KOREAN -> desc to "여행하기 좋은 날씨입니다 (${c.temperature2m.toInt()}°C, 풍속 ${c.windSpeed10m.toInt()} km/h)."
                AppLanguage.ENGLISH -> desc to "Good conditions for exploring (${c.temperature2m.toInt()}°C, wind ${c.windSpeed10m.toInt()} km/h)."
            }
        }
    }

    fun weatherCodeLabel(code: Int, lang: AppLanguage): String = when (code) {
        0 -> when (lang) {
            AppLanguage.INDONESIAN -> "Cerah"
            AppLanguage.JAPANESE -> "快晴"
            AppLanguage.KOREAN -> "맑음"
            AppLanguage.ENGLISH -> "Clear Sky"
        }
        in 1..3 -> when (lang) {
            AppLanguage.INDONESIAN -> "Berawan"
            AppLanguage.JAPANESE -> "曇り"
            AppLanguage.KOREAN -> "구름 조금"
            AppLanguage.ENGLISH -> "Partly Cloudy"
        }
        in 45..48 -> when (lang) {
            AppLanguage.INDONESIAN -> "Berkabut"
            AppLanguage.JAPANESE -> "霧"
            AppLanguage.KOREAN -> "안개"
            AppLanguage.ENGLISH -> "Foggy"
        }
        in 51..67 -> when (lang) {
            AppLanguage.INDONESIAN -> "Hujan"
            AppLanguage.JAPANESE -> "雨"
            AppLanguage.KOREAN -> "비"
            AppLanguage.ENGLISH -> "Rain"
        }
        in 80..99 -> when (lang) {
            AppLanguage.INDONESIAN -> "Badai / Hujan Deras"
            AppLanguage.JAPANESE -> "雷雨"
            AppLanguage.KOREAN -> "뇌우"
            AppLanguage.ENGLISH -> "Stormy"
        }
        else -> when (lang) {
            AppLanguage.INDONESIAN -> "Cerah Berawan"
            AppLanguage.JAPANESE -> "晴れ"
            AppLanguage.KOREAN -> "대체로 맑음"
            AppLanguage.ENGLISH -> "Fair"
        }
    }
}
