package io.github.smarttubemobile.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.AccountState
import io.github.smarttubemobile.data.UserAccount
import io.github.smarttubemobile.settings.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AccountViewModel(
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    /** Null until the stored accounts are read. */
    val state: StateFlow<AccountState?> = accounts.state

    val reduceTransparency: StateFlow<Boolean> =
        settings.reduceTransparency.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setReduceTransparency(reduce: Boolean) {
        viewModelScope.launch { settings.setReduceTransparency(reduce) }
    }

    val touchFeedback: StateFlow<Boolean> =
        settings.touchFeedback.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setTouchFeedback(enabled: Boolean) {
        viewModelScope.launch { settings.setTouchFeedback(enabled) }
    }

    val keepHistory: StateFlow<Boolean> =
        settings.player.map { it.keepHistory }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setKeepHistory(keep: Boolean) {
        viewModelScope.launch { settings.setKeepHistory(keep) }
    }

    /** @param account null to go on without an account */
    fun select(account: UserAccount?) {
        viewModelScope.launch { accounts.select(account) }
    }

    fun remove(account: UserAccount) {
        viewModelScope.launch { accounts.remove(account) }
    }
}
