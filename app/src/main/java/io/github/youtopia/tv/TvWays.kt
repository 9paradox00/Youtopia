package io.github.youtopia.tv

import java.io.IOException
import java.net.InetAddress
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** The ways there are to TVs. Any of them fails with an [IOException] where there's no network, or the TV doesn't answer. */
interface TvWays {
    /**
     * Those in the home network that are on, and have answered in this time. The question may get lost now and then, or every
     * time.
     *
     * @param addresses where there has been one: it's asked there as well
     * @param isEverywhere whether to ask at all the other addresses, too
     */
    suspend fun near(waitMs: Int, addresses: List<InetAddress>, isEverywhere: Boolean): List<NearTv>

    /** Opens YouTube, or SmartTube, on a [tv] nearby. @return where to connect to it from then on, null if it hasn't come */
    suspend fun open(tv: NearTv): Tv?

    /** See [TvRemote.link]. */
    suspend fun link(code: String): Tv?
    suspend fun isOn(tv: Tv): Boolean
    suspend fun connect(tv: Tv): TvLink?

    /** See [TvRemote.resume]. */
    suspend fun resume(left: LeftSession): TvLink?

    /** See [FullRemote]. */
    suspend fun takesFull(address: InetAddress): Boolean
    suspend fun linkFull(address: InetAddress): FullRemote.Linking
    suspend fun connectFull(address: InetAddress, fingerprint: String): FullLink?
}

class RealTvWays(private val finder: TvFinder, private val remote: TvRemote, private val full: FullRemote, private val neighbours: () -> List<InetAddress>) : TvWays {
    override suspend fun near(waitMs: Int, addresses: List<InetAddress>, isEverywhere: Boolean) =
        finder.find(waitMs, if (isEverywhere) (addresses + neighbours()).distinct() else addresses)

    override suspend fun open(tv: NearTv): Tv? {
        val code = UUID.randomUUID().toString()
        finder.open(tv, code)
        // The TV has to tell YouTube of the code first.
        return withTimeoutOrNull(COMES_MS.milliseconds) {
            var found = remote.find(code)
            while (found == null) {
                delay(ASKED_EVERY_MS.milliseconds)
                found = remote.find(code)
            }
            found
        }
    }

    override suspend fun link(code: String) = remote.link(code)
    override suspend fun isOn(tv: Tv) = remote.isOn(tv)
    override suspend fun connect(tv: Tv) = remote.connect(tv)
    override suspend fun resume(left: LeftSession) = remote.resume(left)
    override suspend fun takesFull(address: InetAddress) = full.isThere(address)
    override suspend fun linkFull(address: InetAddress) = full.link(address)
    override suspend fun connectFull(address: InetAddress, fingerprint: String) = full.connect(address, fingerprint)

    private companion object {
        /** YouTube's own app may only be starting. */
        const val COMES_MS = 15_000L
        const val ASKED_EVERY_MS = 300L
    }
}
