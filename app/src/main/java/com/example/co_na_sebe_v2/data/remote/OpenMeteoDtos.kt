package com.example.co_na_sebe_v2.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ForecastResponseDto(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    @SerialName("utc_offset_seconds")
    val utcOffsetSeconds: Int = 0,
    val timezone: String? = null,
    val hourly: HourlyBlockDto = HourlyBlockDto(),
)

@Serializable
data class HourlyBlockDto(
    val time: List<String> = emptyList(),
    @SerialName("apparent_temperature")
    val apparentTemperature: List<Double?> = emptyList(),
    @SerialName("temperature_2m")
    val temperature2m: List<Double?> = emptyList(),
    @SerialName("precipitation_probability")
    val precipitationProbability: List<Int?> = emptyList(),
    val precipitation: List<Double?> = emptyList(),
    @SerialName("weather_code")
    val weatherCode: List<Int?> = emptyList(),
)

@Serializable
data class GeocodingResponseDto(
    val results: List<GeocodingResultDto>? = null,
)

@Serializable
data class GeocodingResultDto(
    val id: Long,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val country: String? = null,
    val admin1: String? = null,
    val timezone: String? = null,
)
