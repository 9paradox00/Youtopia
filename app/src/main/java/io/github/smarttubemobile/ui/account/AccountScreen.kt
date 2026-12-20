package io.github.smarttubemobile.ui.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.UserAccount
import io.github.smarttubemobile.ui.common.Avatar
import io.github.smarttubemobile.ui.common.BackButton
import io.github.smarttubemobile.ui.common.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(
    onBack: () -> Unit,
    onAddAccount: () -> Unit,
    viewModel: AccountViewModel = appViewModel { app, _ -> AccountViewModel(app.accounts) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<UserAccount?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.account)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        val current = state ?: return@Scaffold

        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            items(current.accounts, key = { it.id }) { account ->
                ListItem(
                    headlineContent = { Text(account.name) },
                    modifier = Modifier.selectable(account.isSelected, role = Role.RadioButton) {
                        viewModel.select(account)
                    },
                    overlineContent = if (account.isSelected) {
                        { Text(stringResource(R.string.current_account)) }
                    } else null,
                    supportingContent = account.email?.let { { Text(it) } },
                    leadingContent = { Avatar(account.avatarUrl, contentDescription = null) },
                    trailingContent = {
                        IconButton(onClick = { removing = account }) {
                            Icon(Icons.Default.Delete, stringResource(R.string.remove_account))
                        }
                    },
                )
            }
            item(key = "guest") {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.no_account)) },
                    modifier = Modifier.selectable(current.selected == null, role = Role.RadioButton) {
                        viewModel.select(null)
                    },
                    supportingContent = { Text(stringResource(R.string.no_account_hint)) },
                    leadingContent = { Avatar(url = null, contentDescription = null) },
                    trailingContent = if (current.selected == null) {
                        { Icon(Icons.Default.Check, contentDescription = null) }
                    } else null,
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text(stringResource(R.string.add_account)) },
                    modifier = Modifier.clickable(onClick = onAddAccount),
                    leadingContent = { Icon(Icons.Default.Add, contentDescription = null) },
                )
            }
        }
    }

    removing?.let { account ->
        AlertDialog(
            onDismissRequest = { removing = null },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.remove(account)
                    removing = null
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) } },
            title = { Text(stringResource(R.string.remove_account_title, account.name)) },
            text = { Text(stringResource(R.string.remove_account_text)) },
        )
    }
}
