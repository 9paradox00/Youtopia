package io.github.smarttubemobile.ui.account

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.data.AppError
import io.github.smarttubemobile.data.safeDescription
import io.github.smarttubemobile.data.toAppError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface SignInState {
    data object Loading : SignInState
    data class Code(val code: String) : SignInState
    data class Failed(val error: AppError) : SignInState
    data object Done : SignInState
}

class SignInViewModel(private val accounts: AccountRepository) : ViewModel() {
    private val _state = MutableStateFlow<SignInState>(SignInState.Loading)
    val state: StateFlow<SignInState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        start()
    }

    /** Asks for a new code. */
    fun start() {
        job?.cancel()
        _state.value = SignInState.Loading
        job = viewModelScope.launch {
            _state.value = try {
                accounts.signIn().collect { _state.value = SignInState.Code(it) }
                // Without a code the user can't have confirmed anything.
                if (_state.value is SignInState.Code) SignInState.Done else SignInState.Failed(AppError.Unknown)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Sign-in failed: ${e.safeDescription}")
                SignInState.Failed(e.toAppError())
            }
        }
    }

    private companion object {
        const val TAG = "SignIn"
    }
}
