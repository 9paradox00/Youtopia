package io.github.smarttubemobile.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.github.smarttubemobile.ui.account.AccountScreen
import io.github.smarttubemobile.ui.account.SignInScreen
import kotlinx.serialization.Serializable

@Serializable
data object HomeKey : NavKey

@Serializable
data object AccountKey : NavKey

@Serializable
data object SignInKey : NavKey

@Composable
fun AppNavigation() {
    val backStack = rememberNavBackStack(HomeKey)

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.pop() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<HomeKey> {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Button(onClick = { backStack.open(AccountKey) }) { Text("Account") }
                }
            }
            entry<AccountKey> {
                AccountScreen(onBack = { backStack.close(AccountKey) }, onAddAccount = { backStack.open(SignInKey) })
            }
            entry<SignInKey> {
                SignInScreen(onBack = { backStack.close(SignInKey) }, onSignedIn = { backStack.popToFirst() })
            }
        },
    )
}

/** Opens [key] unless it's on top already: a second tap shouldn't open the same screen twice. */
fun NavBackStack<NavKey>.open(key: NavKey) {
    if (lastOrNull() != key) add(key)
}

/** Closes the screen on top, but never the first one: that's what leaves the app. */
fun NavBackStack<NavKey>.pop() {
    if (size > 1) removeAt(lastIndex)
}

/** Closes [key] if it's on top: a second tap on Back shouldn't close the screen under it as well. */
fun NavBackStack<NavKey>.close(key: NavKey) {
    if (lastOrNull() == key) pop()
}

fun NavBackStack<NavKey>.popToFirst() {
    while (size > 1) pop()
}
