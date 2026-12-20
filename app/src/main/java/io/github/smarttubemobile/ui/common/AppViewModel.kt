package io.github.smarttubemobile.ui.common

import androidx.compose.runtime.Composable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.smarttubemobile.App
import io.github.smarttubemobile.AppContainer

/** A view model of the screen it's called from, made of what the app holds. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    key: String? = null,
    noinline create: (AppContainer, SavedStateHandle) -> VM,
): VM = viewModel(key = key) {
    create((this[APPLICATION_KEY] as App).container, createSavedStateHandle())
}
