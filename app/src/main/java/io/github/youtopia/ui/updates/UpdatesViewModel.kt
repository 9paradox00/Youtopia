package io.github.youtopia.ui.updates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.settings.SettingsRepository
import io.github.youtopia.updates.UpdateRepository
import io.github.youtopia.updates.UpdateState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class UpdatesViewModel(private val updates: UpdateRepository, private val settings: SettingsRepository) : ViewModel() {
    val state: StateFlow<UpdateState> = updates.state

    /** Whether there's a version the user hasn't been told of. Each is offered once, then it waits on the account's screen. */
    val isNew: StateFlow<Boolean> = combine(updates.state, settings.offeredUpdate) { state, offered ->
        state is UpdateState.Available && state.update.versionCode > offered
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setOffered() {
        val update = (state.value as? UpdateState.Available)?.update ?: return
        viewModelScope.launch { settings.setOfferedUpdate(update.versionCode) }
    }

    fun check() = updates.check()
    fun install() = updates.install()
    fun cancel() = updates.cancel()
}
