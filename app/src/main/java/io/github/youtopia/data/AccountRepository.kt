package io.github.youtopia.data

import androidx.annotation.Keep
import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount
import com.liskovsoft.mediaserviceinterfaces.SignInService
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.sharedutils.helpers.Helpers
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.asFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * An account, or one of its channels, the user has signed in to.
 *
 * @property handle like "@name", there's no other with it. Null if it isn't known.
 */
data class UserAccount(
    val id: Int,
    val name: String,
    val email: String?,
    val avatarUrl: String?,
    val isSelected: Boolean,
    internal val source: Account,
    val handle: String? = null,
) {
    fun hasWritten(comment: Comment): Boolean = handle != null && comment.author?.removePrefix("@").equals(handle.removePrefix("@"), ignoreCase = true)
}

/** No selected account means the app is used without one. */
data class AccountState(val accounts: List<UserAccount>) {
    val selected: UserAccount? get() = accounts.firstOrNull { it.isSelected }
}

class AccountRepository(private val service: SignInService, scope: CoroutineScope) {
    private val _state = MutableStateFlow<AccountState?>(null)

    /** Null until the stored accounts are read: whatever is loaded before that would be loaded as for a guest. */
    val state: StateFlow<AccountState?> = _state.asStateFlow()

    // The core holds its listeners weakly, so this one has to be kept here. Nothing reads it, and without the annotation
    // R8 takes the field out of the release build.
    @Keep
    private val listener = SignInService.OnAccountChange { refresh() }

    init {
        service.addOnAccountChange(listener)
        scope.launch(Dispatchers.IO) {
            awaitStoredAccounts()
            refresh()
        }
    }

    /**
     * Emits the code to enter on the activation page, then completes once the user has confirmed it there.
     * Cancelling the collection cancels the sign-in.
     */
    fun signIn(): Flow<String> = service.signInObserve().asFlow()
        // Here even the core's way to return nothing is a failure: there's no code.
        .catch { e -> throw AppException(e.toAppError(), e) }
        .onCompletion { e -> if (e == null) refresh() }
        .flowOn(Dispatchers.IO)

    /** @param account null to go on without an account */
    suspend fun select(account: UserAccount?) = withContext(Dispatchers.IO) {
        service.selectAccount(account?.source)
        refresh()
    }

    suspend fun remove(account: UserAccount) = withContext(Dispatchers.IO) {
        service.removeAccount(account.source)
        refresh()
    }

    private fun refresh() {
        _state.value = AccountState(
            service.accounts.orEmpty().filterNotNull().map {
                UserAccount(
                    id = it.id,
                    name = it.name?.takeIf(String::isNotBlank) ?: it.email.orEmpty(),
                    email = it.email,
                    avatarUrl = it.avatarImageUrl,
                    isSelected = it.isSelected,
                    source = it,
                    handle = (it as? YouTubeAccount)?.channelName?.takeIf(String::isNotBlank),
                )
            }
        )
    }

    /**
     * The core reads them on a thread of its own once the app starts, and doesn't tell when it's done: this waits until
     * there are as many as are stored.
     */
    private suspend fun awaitStoredAccounts() {
        val stored = GlobalPreferences.sInstance?.mediaServiceAccountData
        if (stored.isNullOrEmpty()) return
        val count = Helpers.splitArray(stored).size

        withTimeoutOrNull(STORED_ACCOUNTS_TIMEOUT_MS) {
            while (service.accounts.orEmpty().size < count) delay(POLL_INTERVAL_MS)
        }
    }

    private companion object {
        const val STORED_ACCOUNTS_TIMEOUT_MS = 3_000L
        const val POLL_INTERVAL_MS = 20L
    }
}
