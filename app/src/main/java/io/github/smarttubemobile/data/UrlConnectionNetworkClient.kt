package io.github.smarttubemobile.data

import coil3.network.NetworkClient
import coil3.network.NetworkHeaders
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.NetworkResponseBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.buffer
import okio.source
import java.net.HttpURLConnection
import java.net.URL

/** Loads images for Coil with the platform's HTTP client: the core pins OkHttp to 3.x, Coil's module needs 4.x. */
class UrlConnectionNetworkClient : NetworkClient {
    override suspend fun <T> executeRequest(
        request: NetworkRequest,
        block: suspend (response: NetworkResponse) -> T,
    ): T = withContext(Dispatchers.IO) {
        val requestMillis = System.currentTimeMillis()
        val connection = URL(request.url).openConnection() as HttpURLConnection

        try {
            connection.requestMethod = request.method
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            for ((name, values) in request.headers.asMap()) {
                values.forEach { connection.addRequestProperty(name, it) }
            }

            val code = connection.responseCode
            val headers = NetworkHeaders.Builder().apply {
                // The status line comes as a header without a name.
                for ((name, values) in connection.headerFields) {
                    if (name != null) values.forEach { add(name, it) }
                }
            }.build()
            val stream = if (code >= 400) connection.errorStream else connection.inputStream

            block(
                NetworkResponse(
                    code = code,
                    requestMillis = requestMillis,
                    responseMillis = System.currentTimeMillis(),
                    headers = headers,
                    body = stream?.let { NetworkResponseBody(it.source().buffer()) },
                )
            )
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TIMEOUT_MS = 15_000
    }
}
