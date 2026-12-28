package io.github.youtopia.data

import com.liskovsoft.mediaserviceinterfaces.MediaItemService
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import io.reactivex.Observable
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/**
 * Something of the core that only knows what [answers] by the methods' names. Anything else is nothing: no list, no text,
 * false, zero, an empty answer from YouTube.
 */
inline fun <reified T : Any> stub(vararg answers: Pair<String, () -> Any?>): T {
    val known = answers.toMap()
    return Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
        when {
            method.name in known -> known.getValue(method.name)()
            method.name == "equals" -> proxy === args[0]
            method.name == "hashCode" -> System.identityHashCode(proxy)
            method.name == "toString" -> T::class.java.simpleName
            else -> when (method.returnType) {
                Boolean::class.java -> false
                Int::class.java -> 0
                Long::class.java -> 0L
                Float::class.java -> 0f
                Observable::class.java -> Observable.empty<Any>()
                else -> null
            }
        }
    } as T
}

/** The core as a source of streams, which counts how often it was told to get others. */
class FakeCore(var info: () -> MediaItemFormatInfo) {
    var renewed = 0
        private set
    var switched = 0
        private set

    val service: ServiceManager = stub(
        "getMediaItemService" to { stub<MediaItemService>("getFormatInfoObserve" to { Observable.fromCallable { info() } }) },
        "switchNextClient" to { renewed++; null },
        "switchNextClientNow" to { switched++; null },
    )

    /** The addresses YouTube doesn't give away. */
    var isRefused: (url: String) -> Boolean = { false }

    /** What's given without a proof, nothing by default. */
    var tv: () -> MediaItemFormatInfo? = { null }
    var headset: () -> MediaItemFormatInfo? = { null }
    var needsAccount = false
    var forgotten = 0
        private set
    var now = 0L
    private val proofless = object : ProoflessClients {
        override suspend fun tv(videoId: String) = this@FakeCore.tv()
        override fun needsAccount() = this@FakeCore.needsAccount
        override suspend fun headset(videoId: String) = this@FakeCore.headset()
        override fun forget() {
            forgotten++
        }
    }
    val streams = StreamRepository(service, { isRefused(it) }, proofless, CoroutineScope(Dispatchers.Default)) { now }

    companion object {
        fun file(url: String): MediaItemFormatInfo = stub(
            "containsMedia" to { true },
            "containsUrlFormats" to { true },
            "createUrlList" to { listOf(url) },
        )

        fun manifest(xml: String): MediaItemFormatInfo = stub(
            "containsMedia" to { true },
            "containsDashFormats" to { true },
            "createMpdStream" to { xml.byteInputStream() },
        )

        fun refusal(reason: String): MediaItemFormatInfo = stub("isUnplayable" to { true }, "getPlayabilityReason" to { reason })
    }
}
