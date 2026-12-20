package dev.streamflow.android.data.network

import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.util.concurrent.TimeUnit

/**
 * Hardened OkHttp-based Downloader for NewPipeExtractor.
 * Enforces TLS 1.2+, SafeDns (anti-DNS-rebinding), SafeRedirectInterceptor (anti-SSRF),
 * and bounded connection/read/call timeouts.
 */
class DownloaderImpl private constructor(private val client: OkHttpClient) : Downloader() {

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (Android 14; Mobile; rv:126.0) Gecko/126.0 Firefox/126.0"

        @Volatile
        private var instance: DownloaderImpl? = null

        fun getInstance(): DownloaderImpl = instance ?: synchronized(this) {
            instance ?: DownloaderImpl(
                OkHttpClient.Builder()
                    .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
                    .dns(SafeDns)
                    .followRedirects(false)
                    .followSslRedirects(false)
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .writeTimeout(15, TimeUnit.SECONDS)
                    .callTimeout(25, TimeUnit.SECONDS)
                    .retryOnConnectionFailure(true)
                    .addInterceptor(SafeRedirectInterceptor())
                    .addInterceptor { chain ->
                        val req = chain.request().newBuilder()
                            .header("User-Agent", USER_AGENT)
                            .build()
                        chain.proceed(req)
                    }
                    .build()
            ).also { instance = it }
        }
    }

    override fun execute(request: NpRequest): NpResponse {
        val builder = Request.Builder().url(request.url())
        request.headers().forEach { (key, values) ->
            values.forEach { builder.addHeader(key, it) }
        }

        val body = request.dataToSend()?.toRequestBody(null)
        builder.method(request.httpMethod(), body)

        val response: Response = client.newCall(builder.build()).execute()
        response.use { res ->
            if (res.code == 429 || res.code == 403) {
                throw ReCaptchaException(
                    "Rate limited by upstream host (${res.code}).",
                    request.url()
                )
            }
            val responseBodyToReturn = res.body?.string() ?: ""
            return NpResponse(
                res.code,
                res.message,
                res.headers.toMultimap(),
                responseBodyToReturn,
                res.request.url.toString()
            )
        }
    }
}
