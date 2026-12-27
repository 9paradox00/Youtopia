package io.github.youtopia.data

import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** For what's kept in files: they're written on threads of their own, in real time. */
fun testWithFiles(block: suspend CoroutineScope.(scope: CoroutineScope) -> Unit) = runBlocking {
    val scope = CoroutineScope(Dispatchers.Unconfined + Job())
    try {
        block(scope)
    } finally {
        scope.cancel()
    }
}

suspend fun <T> Flow<T>.await(isIt: (T) -> Boolean): T = withTimeout(5_000) { first(isIt) }

/** @param selected the id of one of them, null for a guest */
fun accountsOf(selected: Int?) = AccountState(
    listOf(1, 2).map { id ->
        UserAccount(
            id, "name", null, null, id == selected,
            Proxy.newProxyInstance(Account::class.java.classLoader, arrayOf(Account::class.java)) { _, _, _ -> null } as Account,
        )
    },
)
