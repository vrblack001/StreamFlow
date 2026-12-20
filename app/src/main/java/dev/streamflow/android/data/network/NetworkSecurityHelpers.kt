package dev.streamflow.android.data.network

import dev.streamflow.android.utils.UrlSecurityValidator
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * DNS resolver that rejects private, loopback, link-local, multicast,
 * carrier-grade NAT, and ULA addresses to prevent DNS rebinding SSRF.
 */
object SafeDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = Dns.SYSTEM.lookup(hostname)
        val safe = addresses.filterNot { UrlSecurityValidator.isRestrictedAddress(it) }
        if (safe.isEmpty()) {
            throw UnknownHostException("Blocked restricted host resolution: $hostname")
        }
        return safe
    }
}

/**
 * Validates initial request URLs and manually handles HTTP 301/302/303/307/308 redirects
 * up to 5 hops while verifying every redirect target against SSRF/cleartext rules
 * and stripping Authorization headers on cross-origin hops.
 */
class SafeRedirectInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var currentRequest = chain.request()
        if (!UrlSecurityValidator.isSafeHttpUrlSyntax(currentRequest.url)) {
            throw IOException("Blocked non-HTTPS or unsafe URL")
        }

        var response = chain.proceed(currentRequest)
        var redirectCount = 0

        while (response.code in REDIRECT_CODES && redirectCount < MAX_REDIRECTS) {
            val location = response.header("Location") ?: break
            val targetUrl = currentRequest.url.resolve(location)
                ?: location.toHttpUrlOrNull()
                ?: throw IOException("Malformed redirect location")

            if (!UrlSecurityValidator.isSafeHttpUrlSyntax(targetUrl)) {
                response.close()
                throw IOException("Blocked unsafe redirect target")
            }

            response.close()

            val nextBuilder = currentRequest.newBuilder().url(targetUrl)
            // Strip credentials on cross-origin redirect
            if (targetUrl.host != currentRequest.url.host || targetUrl.port != currentRequest.url.port) {
                nextBuilder.removeHeader("Authorization")
                nextBuilder.removeHeader("Cookie")
            }
            if (response.code == 303 || ((response.code == 301 || response.code == 302) && currentRequest.method == "POST")) {
                nextBuilder.method("GET", null)
            }

            currentRequest = nextBuilder.build()
            response = chain.proceed(currentRequest)
            redirectCount++
        }

        if (response.code in REDIRECT_CODES) {
            response.close()
            throw IOException("Too many redirects")
        }
        return response
    }

    companion object {
        private const val MAX_REDIRECTS = 5
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
