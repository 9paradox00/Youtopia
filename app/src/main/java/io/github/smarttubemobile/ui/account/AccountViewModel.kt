package io.github.smarttubemobile.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.AccountState
import io.github.smarttubemobile.data.UserAccount
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class AccountViewModel(private val accounts: AccountRepository) : ViewModel() {
    /** Null until the stored accounts are read. */
    val state: StateFlow<AccountState?> = accounts.state

    /** @param account null to go on without an account */
    fun select(account: UserAccount?) {
        viewModelScope.launch { accounts.select(account) }
    }

    fun remove(account: UserAccount) {
        viewModelScope.launch { accounts.remove(account) }
    }
}
