package io.github.youtopia.data

import android.app.Application
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RecommendationsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val accounts = MutableStateFlow<AccountState?>(accountsOf(1))
    private var opened = emptySet<String>()
    private val liked = HashSet<String>()
    private var now = 1_000_000_000_000L
    private var channels = emptyList<String>()
    private var uploads: Flow<List<Video>> = flowOf(emptyList())
    private var ages: Flow<Map<String, Duration?>> = flowOf(emptyMap())
    private val published = ArrayList<Video>()
    private var videosOf: (String) -> Flow<List<Video>> = { flowOf(emptyList()) }
    private var watchedAt = emptyMap<String, Long>()
    private var latest: suspend (String) -> List<Video>? = { null }
    private var categories: (String) -> String? = { null }
    private var history: suspend (String?) -> HistoryPage? = { null }

    private inner class Rules(scope: CoroutineScope) {
        val blacklist = Blacklist(folder.root.resolve("blacklist.json"), accounts, scope) { _, _ -> }
        val watched = WatchedVideos(
            folder.root.resolve("watched.json"), accounts, scope, { null }, flowOf(true), { false }, { it in liked }, { 0L },
        )
        val shown = ShownVideos(folder.root.resolve("shown.json"), accounts, scope, { opened }, { now })
        val subscribed = SubscribedVideos(folder.root.resolve("subscribed.json"), accounts, scope, { channels }, { uploads }, { ages }, { published += it }, { now })
        val favourites = FavouriteChannels(folder.root.resolve("favourites.json"), accounts, scope, { history(it) }, { latest(it) }, { true })
        val nextParts = NextParts(folder.root.resolve("series.json"), accounts, scope, { videosOf(it) }, { subscribed.all() }, { watchedAt[it] }, { now })
        val all = Recommendations(blacklist, watched, shown, subscribed, favourites, nextParts, Categories(folder.root.resolve("categories.json"), scope, { categories(it) }), scope, Random(1)) { opened }

        /** The order beside a video called "v". */
        suspend fun beside(videos: List<Video>, isByCategory: Boolean = true): List<String> =
            all.wanted(flowOf(Beside("v", videos, isByCategory))).await { it != null }!!.videos.map { it.id }

        suspend fun show(vararg ids: String) {
            shown.onShown(ids.toList())
            repeat(100) { if (!shown.unopened().containsAll(ids.toSet() - opened)) kotlinx.coroutines.delay(20) }
        }
    }

    private fun group(vararg ids: String, next: (suspend () -> FeedGroup?)? = null) = FeedGroup(null, ids.map { Video(it, it, subtitle = "by $it • 5 views") }, next)
    private fun List<FeedGroup>.ids() = map { group -> group.videos.map { it.id } }

    @Test
    fun `those that have been in sight go after the others`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.show("a", "c", "e")
        opened = setOf("e")
        val feed = rules.all.arranged(flowOf(listOf(group("a", "b")), listOf(group("c", "d", "e")))).toList()
        assertEquals(listOf(listOf(listOf("b")), listOf(listOf("d", "e")), listOf(listOf("a", "c"))), feed.map { it.ids() })
        now += 25 * 60 * 60_000L
        assertEquals(listOf(listOf(listOf("a", "b"))), rules.all.arranged(flowOf(listOf(group("a", "b")))).toList().map { it.ids() })
    }

    @Test
    fun `nothing unwanted comes, on the next pages either`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.watched.onWatched(Video("whole", ""), 100, 100)
        rules.watched.onWatched(Video("whole2", ""), 100, 100)
        rules.blacklist.hide(Video("hidden", ""))
        rules.blacklist.hideChannelOf(Video("x", "", subtitle = "by b"))
        rules.all.unwanted.await { all -> listOf("whole", "whole2", "hidden").all { Video(it, "") in all } && Video("y", "", subtitle = "by b • 1 view") in all }
        rules.show("c")
        // A page with nothing left on it doesn't end the feed.
        val feed = rules.all.arranged(flowOf(listOf(group("a", "b", "whole", next = { group("whole2", next = { group("c", "hidden", "d") }) })))).toList()
        assertEquals(listOf(listOf("a")), feed.single().ids())
        assertEquals(listOf("d", "c"), feed.single().single().next?.invoke()?.videos?.map { it.id })
        assertEquals(true, feed.single().single().videos.single().isRecommended)
    }

    @Test
    fun `what's kept begins with what hasn't been in sight`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.show("a", "b", "c")
        suspend fun arranged(staying: Int, count: Int) = rules.all.arranged(KeptFeed(listOf(group("a", "b", "d"), group("c", "e")), staying), count)
        val feed = arranged(staying = 2, count = 3)
        assertEquals(listOf(listOf("d"), listOf("e"), listOf("a")), feed.groups.ids())
        assertEquals("not the one that has been in sight", 2, feed.staying)
        assertEquals(listOf(listOf("d"), listOf()), arranged(staying = 2, count = 1).groups.ids())
        assertEquals("they're old", 0, arranged(staying = 0, count = 3).staying)
    }

    @Test
    fun `a feed without videos is asked for again, once`() = runBlocking {
        var asked = 0
        fun feed(answers: List<List<FeedGroup>?>) = flow { answers[asked++]?.let { emit(it) } }.neverEmpty()
        assertEquals(listOf(listOf(listOf("a"))), feed(listOf(null, listOf(group("a")))).toList().map { it.ids() })
        asked = 0
        val failure = runCatching { feed(listOf(null, listOf(group()), listOf(group("a")))).toList() }.exceptionOrNull()
        assertEquals(AppError.NoVideos, failure?.toAppError())
        assertEquals(2, asked)
    }

    private fun upload(id: String, channel: String = "fav", isLive: Boolean = false) = Video(id, id, subtitle = "$channel • 1 view", isLive = isLive)
    private fun view(id: String, channel: String, share: Long) = Video(id, id, subtitle = "$channel • 1 view", watched = WatchPosition(share, 100, 1))

    /** Three videos of a channel watched for the most part. */
    private suspend fun Rules.like(channel: String) {
        favourites.learn(List(3) { view("$channel$it", channel, 60) })
        favourites.names.await { channel in it }
    }

    private suspend fun Rules.update() = checkNotNull(subscribed.update()).join()

    @Test
    fun `recent videos of favourite channels are among the first twenty`() = testWithFiles { scope ->
        val rules = Rules(scope)
        channels = listOf("fav", "other")
        uploads = flowOf(List(14) { upload("n$it") } + upload("o", "other") + upload("old") + upload("undated"))
        ages = flowOf(List(14) { "n$it" to 1.days }.toMap() + mapOf("o" to 1.days, "old" to 16.days, "undated" to null))
        opened = setOf("n0")
        rules.like("fav")
        rules.update()
        val dismissal = Dismissal("token")
        val recommended = List(30) { Video("r$it", "", subtitle = "x") } + upload("n5").copy(dismissal = dismissal)
        suspend fun first() = rules.all.arranged(flowOf(listOf(FeedGroup(null, recommended, null)))).toList()[0].single().videos
        val once = first()
        val own = once.filter { it.id.startsWith("n") }
        assertEquals("the newest ones, but for the one opened", List(10) { "n${it + 1}" }.toSet(), own.map { it.id }.toSet())
        assertEquals(own, once.take(20).filter { it.id.startsWith("n") })
        assertEquals("the others stay in their order", List(30) { "r$it" }, once.map { it.id }.filter { it.startsWith("r") })
        assertEquals(dismissal, own.single { it.id == "n5" }.dismissal)
        val isOwn = once.map { it.id.startsWith("n") }
        assertEquals("no more than two in a row", false, isOwn.windowed(3).any { three -> three.all { it } })
        assertEquals("elsewhere each time", false, first().map { it.id } == once.map { it.id })

        // Those that have been in sight wait until the others have been, too.
        rules.all.onShown(List(10) { "n${it + 1}" })
        while (rules.subscribed.queue(setOf("fav")).last().id != "n10") delay(20)
        val next = first().map { it.id }.filter { it.startsWith("n") }.toSet()
        assertEquals(setOf("n11", "n12", "n13") + List(7) { "n${it + 1}" }, next)
        assertEquals("beside a video", listOf("n1", "r"), rules.beside(listOf(Video("r", "", subtitle = "x"), upload("n1"))))
        assertEquals("others may be of more interest", 0, rules.all.arranged(KeptFeed(listOf(group("a")), staying = 1), count = 3).staying)
    }

    @Test
    fun `beside a video those of its category go first, then the favourite channels`() = testWithFiles { scope ->
        val rules = Rules(scope)
        channels = listOf("fav")
        rules.update()
        rules.like("fav")
        rules.all.channels.await { it.isNotEmpty() }
        categories = { if (it.startsWith("m") || it == "v") "Music" else if (it == "unknown") null else "Gaming" }
        val videos = listOf(upload("g", "x"), upload("gf"), upload("unknown", "x"), upload("m", "x"), upload("mf"), upload("m2", "x"))
        assertEquals("nothing is left out", listOf("mf", "m", "m2", "gf", "g", "unknown"), rules.beside(videos))
        assertEquals("not for Shorts", listOf("gf", "mf", "g", "unknown", "m", "m2"), rules.beside(videos, isByCategory = false))
        rules.blacklist.hide(upload("mf"))
        rules.all.unwanted.await { upload("mf") in it }
        assertEquals(listOf("m", "m2", "gf", "g", "unknown"), rules.beside(videos))
    }

    @Test
    fun `beside a video there's nothing watched, nor the last one left unfinished`() = testWithFiles { scope ->
        val rules = Rules(scope)
        fun left(id: String, share: Long) = view(id, "x", share)
        val videos = listOf(left("whole", 100), left("credits", 92), upload("half", "x"), left("begun", 40), upload("new", "x"))
        assertEquals(listOf("half", "begun", "new"), rules.beside(videos))
        rules.watched.unwanted.await { it == setOf("whole", "credits") }
        rules.watched.onWatched(upload("half", "x"), 50, 100)
        rules.watched.unfinished.await { it?.id == "half" }
        assertEquals(listOf("begun", "new"), rules.beside(videos))
        // The open one has begun to play.
        rules.watched.onWatched(upload("v", "x"), 10, 100)
        rules.watched.unfinished.await { it?.id == "v" }
        assertEquals(listOf("begun", "new"), rules.beside(videos))
        val home = rules.all.arranged(flowOf(listOf(FeedGroup(null, videos, null)))).toList().flatten().flatMap { it.videos }.map { it.id }
        assertEquals("on the home screen only what's been watched is left out", listOf("half", "begun", "new"), home)
    }

    @Test
    fun `a liked one that comes again isn't put before others`() = testWithFiles { scope ->
        val rules = Rules(scope)
        channels = listOf("fav")
        uploads = flowOf(listOf(upload("again"), upload("n")))
        ages = flowOf(mapOf("again" to 1.days, "n" to 1.days))
        rules.like("fav")
        rules.update()
        rules.all.channels.await { it.isNotEmpty() }
        categories = { if (it == "g") "Gaming" else "Music" }
        liked += "again"
        val videos = listOf(upload("g", "x"), upload("again"), upload("m", "x"), upload("n"))
        rules.watched.onWatched(upload("again"), 100, 100)
        rules.all.unwanted.await { upload("again") in it }
        assertEquals(listOf("n", "m", "g"), rules.beside(videos))
        // It has been looked at whether it may.
        rules.all.unwanted.await { upload("again") !in it }
        assertEquals("where YouTube has it among the others", listOf("n", "m", "g", "again"), rules.beside(videos))
        suspend fun home(vararg videos: Video) = rules.all.arranged(flowOf(listOf(FeedGroup(null, videos.toList(), null)))).toList().flatten().flatMap { it.videos }.map { it.id }
        assertEquals("not by itself", setOf("g", "n"), home(upload("g", "x")).toSet())
        assertEquals(setOf("g", "n", "again"), home(upload("g", "x"), upload("again")).toSet())
    }

    @Test
    fun `there may be fewer of either`() = testWithFiles { scope ->
        val rules = Rules(scope)
        suspend fun all() = rules.all.arranged(flowOf(listOf(group("a", "b")))).toList().flatten().flatMap { it.videos }.map { it.id }
        uploads = flow { throw java.io.IOException() }
        assertEquals("without the subscriptions there are the others", listOf("a", "b"), all())
        channels = listOf("fav")
        uploads = flowOf(List(4) { upload("n$it") })
        ages = flowOf(List(4) { "n$it" to 1.days }.toMap())
        rules.like("fav")
        rules.update()
        assertEquals(listOf("a", "b", "n0", "n1", "n2", "n3"), all().sorted())

        // Those that have been in sight make up for the ones that are missing.
        val old = List(30) { "o$it" }
        rules.shown.onShown(old)
        while (rules.shown.unopened().size < old.size) delay(20)
        val pages = rules.all.arranged(flowOf(listOf(FeedGroup(null, listOf(Video("a", "")) + old.map { Video(it, "") }, null)))).toList()
        val isOwn = pages.flatten().flatMap { it.videos }.map { it.id.startsWith("n") }
        assertEquals(31 + 4, isOwn.size)
        assertEquals("they're among the first twenty all the same", 4, isOwn.take(20).count { it })
        assertEquals("no more than two in a row", false, isOwn.windowed(3).any { three -> three.all { it } })

        accounts.value = accountsOf(null)
        assertNull("a guest has none", rules.subscribed.update())
    }

    @Test
    fun `new uploads are told from old ones`() = testWithFiles { scope ->
        val rules = Rules(scope)
        suspend fun queue() = rules.subscribed.queue(setOf("fav")).map { it.id }
        uploads = flowOf(listOf(upload("live", isLive = true), upload("a"), upload("b")), listOf(upload("c"), upload("d")))
        ages = flow { throw java.io.IOException() }
        rules.update()
        assertEquals("not without their ages", emptyList<String>(), queue())
        ages = flowOf(mapOf("live" to null, "a" to 1.hours, "b" to 13.days), mapOf("c" to 14.days))
        rules.update()
        assertEquals(listOf("a", "b"), queue())
        ages = flow { error("Not to be asked for again") }
        now += 60 * 60_000L
        uploads = flow {
            emit(listOf(upload("live"), upload("new"), upload("a"), upload("found again")))
            error("There's nothing new further on")
        }
        rules.update()
        assertEquals("one that has ended is new as well", listOf("live", "new", "a", "b"), queue())
        now += 2 * 24 * 60 * 60_000L
        ages = flowOf(mapOf("newer" to 1.days, "live" to 2.days))
        uploads = flowOf(listOf(upload("newer"), upload("live")))
        rules.update()
        assertEquals("their time doesn't change", listOf("newer", "live", "new", "a"), queue())
    }

    @Test
    fun `favourite channels are those watched again and again`() = testWithFiles { scope ->
        val rules = Rules(scope)
        val pages = listOf(
            listOf(view("1", "a", 90), view("2", "a", 50), view("3", "b", 90)),
            emptyList(),
            listOf(view("4", "a", 70), view("4", "a", 70), view("5", "b", 10), view("6", "b", 90), view("7", "c", 90).copy(isShorts = true)),
        )
        history = { token -> (token?.toInt() ?: 0).let { HistoryPage(pages[it], "${it + 1}".takeIf { _ -> it < 2 }) } }
        rules.favourites.sync()
        assertEquals("the one of b that was only opened doesn't count", setOf("a"), rules.favourites.names.await { it.isNotEmpty() })
        history = { error("Once is enough") }
        rules.favourites.sync()
        rules.favourites.learn(listOf(view("8", "b", 90)))
        assertEquals(setOf("a", "b"), rules.favourites.names.await { it.size == 2 })
        // They go as the last ones are of others.
        rules.favourites.learn(List(299) { view("x$it", "x", 90) })
        assertEquals(setOf("x"), rules.favourites.names.await { "a" !in it })
    }

    @Test
    fun `one that publishes rarely is a favourite if most of its last videos were watched`() = testWithFiles { scope ->
        val rules = Rules(scope)
        val asked = ArrayList<String>()
        fun last(id: String, channel: String) = upload(id, channel).copy(channelId = "UC$channel")
        fun channel(vararg shares: Long?) = shares.mapIndexed { i, share -> if (share == null) Video("$i", "") else view("$i", "", share) }
        val channels = mapOf(
            "UCrare" to channel(null, 100, 100, 10, null, 60, 100), // the new one doesn't count
            "UCfew" to channel(90, 90, 10),
            "UCown" to channel(100, 100, 100),
            "UCmuch" to channel(null, null, 100, null, 100, null, 100),
        )
        latest = { asked += it; channels[it] }
        rules.favourites.check(listOf(last("a", "rare"), last("b", "few"), last("c", "own"), last("d", "much"), upload("e", "no id")))
        assertEquals(setOf("rare", "own"), rules.favourites.names.await { "own" in it })
        while (asked.size < 4) delay(20)
        delay(400)
        assertEquals(setOf("rare", "own"), rules.favourites.names.value)
        rules.favourites.check(listOf(last("a", "rare"), last("b2", "few")))
        while (asked.size < 5) delay(20)
        assertEquals("only those with something new are asked for again", "UCfew", asked.last())
    }

    @Test
    fun `the channels take turns`() = testWithFiles { scope ->
        val rules = Rules(scope)
        uploads = flowOf(List(6) { upload("m$it", "many") } + upload("r0", "rare") + upload("f0", "few") + upload("f1", "few") + upload("s", "rare").copy(isShorts = true))
        ages = flowOf((List(6) { "m$it" } + listOf("r0", "f0", "f1", "s")).associateWith { 1.days })
        rules.update()
        suspend fun queue() = rules.subscribed.queue(setOf("many", "rare", "few")).map { it.id }
        assertEquals(listOf("m0", "r0", "f0", "m1", "f1", "m2", "m3", "m4", "m5"), queue())
        assertEquals("the last of each", listOf("m0", "r0", "f0"), published.map { it.id })
        rules.subscribed.onShown(listOf("m0", "m1", "r0"))
        while (queue().last() != "m1") delay(20)
        assertEquals("those in sight wait for the others", listOf("m2", "f0", "m3", "f1", "m4", "m5", "m0", "r0", "m1"), queue())
    }

    @Test
    fun `the next part of what was watched is among the first twenty for three days`() = testWithFiles { scope ->
        val rules = Rules(scope)
        fun part(number: Int) = Video("p$number", "Story #$number", subtitle = "teller • 1 view", channelId = "UC1")
        fun watched(number: Int, share: Long) = part(number).copy(watched = WatchPosition(share, 100, 1))
        val asked = ArrayList<String>()
        videosOf = { asked += it; flowOf(listOf(part(6), part(5)), listOf(part(4), watched(3, 90)), listOf(part(4).copy(id = "older"))) }
        suspend fun next() = rules.nextParts.known().map { it.id }
        suspend fun await(vararg ids: String) { while (next() != ids.toList()) delay(20) }

        rules.nextParts.learn(listOf(watched(3, 90)))
        delay(300)
        assertEquals("it isn't known when that was", emptyList<String>(), next())
        rules.nextParts.learn(listOf(Video("other", "Other", subtitle = "x • 1 view", watched = WatchPosition(90, 100, 1)), watched(4, 20), watched(3, 90)))
        delay(300)
        assertEquals("nor has the fourth been watched yet", emptyList<String>(), next())
        rules.nextParts.learn(listOf(watched(4, 60), watched(3, 90)))
        await("p5")
        assertEquals(listOf("UC1"), asked)
        val feed = rules.all.arranged(flowOf(listOf(FeedGroup(null, List(30) { Video("r$it", "") }, null)))).toList().flatten().flatMap { it.videos }
        assertEquals(1, feed.take(20).count { it.id == "p5" })
        assertEquals(31, feed.size)
        opened = setOf("p5")
        assertEquals("not once it's been opened", 30, rules.all.arranged(flowOf(listOf(FeedGroup(null, List(30) { Video("r$it", "") }, null)))).toList().flatten().sumOf { it.videos.size })

        rules.nextParts.onWatched(part(5), 40, 100)
        rules.nextParts.onWatched(part(5).copy(channelId = null), 60, 100)
        while ("p5" in next()) delay(20)
        rules.nextParts.learn(listOf(watched(5, 60), watched(4, 60)))
        delay(300)
        now += 3 * 60 * 60_000L
        rules.nextParts.learn(listOf(watched(5, 70), watched(4, 60)))
        await("p6")
        now += 4 * 24 * 60 * 60_000L
        assertEquals("it's been too long", emptyList<String>(), next())
    }

    @Test
    fun `what was watched here is known from the first time on`() = testWithFiles { scope ->
        val rules = Rules(scope)
        watchedAt = mapOf("a" to now - 1.days.inWholeMilliseconds, "b" to now - 5.days.inWholeMilliseconds)
        uploads = flowOf(listOf(upload("a2", "x").copy(title = "Guess the thing #2 | Others")))
        ages = flowOf(mapOf("a2" to 1.days))
        rules.update()
        val watched = WatchPosition(90, 100, 1)
        rules.nextParts.learn(listOf(Video("a", "GUESS THE THING | Some", subtitle = "x • 1", watched = watched), Video("b", "Lesson 1", subtitle = "y • 1", watched = watched)))
        while (rules.nextParts.known().map { it.id } != listOf("a2")) delay(20)
    }

    @Test
    fun `how old it is is told in words`() {
        fun assertAge(expected: Duration?, text: String?) = assertEquals(text, expected, ageOf(text))
        assertAge(2.days, "Channel 24 • 298K views • 2 days ago")
        assertAge(1.hours, "Streamed 1 hour ago")
        assertAge(21.days, "x • 3w ago")
        assertAge(60.days, "x • 2 mo. ago")
        assertAge(5.minutes, "5 minutes ago")
        assertAge(40.seconds, "40 seconds ago")
        assertAge(365.days, "1 year ago")
        assertAge(null, "Channel • 298K views")
        assertAge(null, null)
    }

    @Test
    fun `an unfinished one doesn't come first once it's hidden`() = testWithFiles { scope ->
        val rules = Rules(scope)
        rules.watched.onWatched(Video("half", "Half", subtitle = "by half"), 50, 100)
        rules.all.first.await { it?.id == "half" }
        rules.blacklist.hideChannelOf(Video("half", "Half", subtitle = "by half"))
        assertNull(rules.all.first.await { it == null })
    }
}
