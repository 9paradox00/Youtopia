package io.github.youtopia.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.youtopia.data.AccountRepository
import io.github.youtopia.data.AccountState
import io.github.youtopia.data.SkipCategory
import io.github.youtopia.data.UserAccount
import io.github.youtopia.settings.Look
import io.github.youtopia.settings.SettingsRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AccountViewModel(
    private val accounts: AccountRepository,
    private val settings: SettingsRepository,
    private val look: Look,
) : ViewModel() {
    /** Null until the stored accounts are read. */
    val state: StateFlow<AccountState?> = accounts.state

    val isLight: StateFlow<Boolean> = look.isLight

    fun setLight(light: Boolean) = look.setLight(light)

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

    val autoplay: StateFlow<Boolean> =
        settings.player.map { it.autoplay }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setAutoplay(enabled: Boolean) {
        viewModelScope.launch { settings.setAutoplay(enabled) }
    }

    val shortsAtOnce: StateFlow<Boolean> = settings.shortsAtOnce.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setShortsAtOnce(enabled: Boolean) {
        viewModelScope.launch { settings.setShortsAtOnce(enabled) }
    }

    val pictureInPicture: StateFlow<Boolean> =
        settings.player.map { it.pictureInPicture }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun setPictureInPicture(enabled: Boolean) {
        viewModelScope.launch { settings.setPictureInPicture(enabled) }
    }

    val pauseOnLeave: StateFlow<Boolean> =
        settings.player.map { it.pauseOnLeave }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setPauseOnLeave(pause: Boolean) {
        viewModelScope.launch { settings.setPauseOnLeave(pause) }
    }

    val pauseOnScreenOff: StateFlow<Boolean> =
        settings.player.map { it.pauseOnScreenOff }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setPauseOnScreenOff(pause: Boolean) {
        viewModelScope.launch { settings.setPauseOnScreenOff(pause) }
    }

    val homeColumns: StateFlow<Int> = settings.homeColumns.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1)

    fun setHomeColumns(columns: Int) {
        viewModelScope.launch { settings.setHomeColumns(columns) }
    }

    val skipCategories: StateFlow<Set<SkipCategory>> =
        settings.player.map { it.skipCategories }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun setSkip(categories: Set<SkipCategory>) {
        viewModelScope.launch { settings.setSkip(categories) }
    }

    /** @param account null to go on without an account */
    fun select(account: UserAccount?) {
        viewModelScope.launch { accounts.select(account) }
    }

    fun remove(account: UserAccount) {
        viewModelScope.launch { accounts.remove(account) }
    }
}
