package io.github.smarttubemobile.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.AccountState
import io.github.smarttubemobile.data.UserAccount
import io.github.smarttubemobile.settings.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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

    /** @param account null to go on without an account */
    fun select(account: UserAccount?) {
        viewModelScope.launch { accounts.select(account) }
    }

    fun remove(account: UserAccount) {
        viewModelScope.launch { accounts.remove(account) }
    }
}
