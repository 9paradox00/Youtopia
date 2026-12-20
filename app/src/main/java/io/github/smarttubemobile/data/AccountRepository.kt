package io.github.smarttubemobile.data

import com.liskovsoft.mediaserviceinterfaces.SignInService
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.sharedutils.prefs.GlobalPreferences
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.rx2.asFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** An account, or one of its channels, the user has signed in to. */
data class UserAccount(
    val name: String,
    val email: String?,
    val avatarUrl: String?,
    val isSelected: Boolean,
    internal val source: Account,
)

/** No selected account means that the app is used without one. */
data class AccountState(val accounts: List<UserAccount>) {
    val selected: UserAccount? get() = accounts.firstOrNull { it.isSelected }
}

class AccountRepository(
    private val service: SignInService = YouTubeServiceManager.instance().signInService,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<AccountState?>(null)

    /** Null until the stored accounts are read: anything loaded earlier would be loaded as for a guest. */
    val state: StateFlow<AccountState?> = _state.asStateFlow()

    // The core holds its listeners weakly, so this has to be a field.
    private val listener = SignInService.OnAccountChange { refresh() }

    init {
        service.addOnAccountChange(listener)
        scope.launch {
            awaitStoredAccounts()
            refresh()
        }
    }

    /**
     * Emits the code to enter on the activation page, then completes once the user has confirmed it there.
     * Cancelling the collection cancels the sign-in.
     */
    fun signIn(): Flow<String> = service.signInObserve().asFlow()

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
            service.accounts.orEmpty().map {
                UserAccount(
                    name = it.name ?: it.email.orEmpty(),
                    email = it.email,
                    avatarUrl = it.avatarImageUrl,
                    isSelected = it.isSelected,
                    source = it,
                )
            }
        )
    }

    /** The core reads them on a thread of its own and doesn't tell when it's done. */
    private suspend fun awaitStoredAccounts() {
        if (GlobalPreferences.sInstance.mediaServiceAccountData.isNullOrEmpty()) return

        withTimeoutOrNull(STORED_ACCOUNTS_TIMEOUT_MS) {
            while (service.accounts.isNullOrEmpty()) delay(POLL_INTERVAL_MS)
            delay(POLL_INTERVAL_MS) // they're added one by one
        }
    }

    private companion object {
        const val STORED_ACCOUNTS_TIMEOUT_MS = 2_000L
        const val POLL_INTERVAL_MS = 20L
    }
}
