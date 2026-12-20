package io.github.smarttubemobile.ui.account

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.smarttubemobile.data.AccountRepository
import io.github.smarttubemobile.ui.appViewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

sealed interface SignInState {
    data object Loading : SignInState
    data class Code(val code: String) : SignInState
    data class Error(val isNetwork: Boolean) : SignInState
    data object Done : SignInState
}

class SignInViewModel(private val repository: AccountRepository) : ViewModel() {
    private val _state = MutableStateFlow<SignInState>(SignInState.Loading)
    val state = _state.asStateFlow()
    private var job: Job? = null

    init {
        start()
    }

    fun start() {
        job?.cancel()
        _state.value = SignInState.Loading
        job = viewModelScope.launch {
            _state.value = try {
                repository.signIn().collect { _state.value = SignInState.Code(it) }
                SignInState.Done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val isNetwork = generateSequence<Throwable>(e) { it.cause }.any { it is IOException }
                // Not the message: the core puts the device code and the client's secret there.
                Log.e(TAG, "Sign-in failed: ${e.javaClass.simpleName}, network: $isNetwork")
                SignInState.Error(isNetwork)
            }
        }
    }

    companion object {
        private const val TAG = "SignIn"
        val Factory = appViewModelFactory { SignInViewModel(it.accounts) }
    }
}
