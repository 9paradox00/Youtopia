package io.github.smarttubemobile.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.smarttubemobile.App

/** Creates a view model from the repositories the [App] holds. */
inline fun <reified VM : ViewModel> appViewModelFactory(crossinline create: (App) -> VM) = viewModelFactory {
    initializer { create(this[APPLICATION_KEY] as App) }
}
