package io.github.smarttubemobile.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.UserAccount
import io.github.smarttubemobile.ui.appViewModelFactory
import kotlinx.coroutines.launch

class AccountViewModel(private val repository: AccountRepository) : ViewModel() {
    val state = repository.state

    fun select(account: UserAccount?) {
        viewModelScope.launch { repository.select(account) }
    }

    fun remove(account: UserAccount) {
        viewModelScope.launch { repository.remove(account) }
    }

    companion object {
        val Factory = appViewModelFactory { AccountViewModel(it.accounts) }
    }
}
