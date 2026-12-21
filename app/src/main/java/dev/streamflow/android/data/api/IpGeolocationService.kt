package dev.streamflow.android.data.api

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET

interface IpGeolocationService {
    @GET("json/")
    suspend fun getCountryByIp(): IpGeolocationDto
}

data class IpGeolocationDto(
    @SerializedName("country_code") val countryCode: String? = null,
    @SerializedName("error") val error: Boolean = false
)
