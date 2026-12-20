package io.github.smarttubemobile.ui.account

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.smarttubemobile.R
import io.github.smarttubemobile.data.UserAccount

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountScreen(
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    viewModel: AccountViewModel = viewModel(factory = AccountViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var removing by remember { mutableStateOf<UserAccount?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.account)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                },
            )
        },
    ) { padding ->
        val current = state ?: return@Scaffold

        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            items(current.accounts.size) { index ->
                val account = current.accounts[index]
                ListItem(
                    headlineContent = { Text(account.name) },
                    supportingContent = account.email?.let { { Text(it) } },
                    leadingContent = { Avatar(account.avatarUrl, contentDescription = null) },
                    trailingContent = {
                        IconButton(onClick = { removing = account }) {
                            Icon(Icons.Default.Delete, stringResource(R.string.remove_account))
                        }
                    },
                    overlineContent = if (account.isSelected) {
                        { Text(stringResource(R.string.current_account)) }
                    } else null,
                    modifier = Modifier.selectable(account.isSelected, role = Role.RadioButton) {
                        viewModel.select(account)
                    },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.no_account)) },
                    supportingContent = { Text(stringResource(R.string.no_account_hint)) },
                    leadingContent = { Avatar(url = null, contentDescription = null) },
                    trailingContent = if (current.selected == null) {
                        { Icon(Icons.Default.Check, contentDescription = null) }
                    } else null,
                    modifier = Modifier.selectable(current.selected == null, role = Role.RadioButton) {
                        viewModel.select(null)
                    },
                )
                HorizontalDivider()
                ListItem(
                    headlineContent = { Text(stringResource(R.string.add_account)) },
                    leadingContent = { Icon(Icons.Default.Add, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onSignIn),
                )
            }
        }
    }

    removing?.let { account ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.remove_account_title, account.name)) },
            text = { Text(stringResource(R.string.remove_account_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.remove(account)
                    removing = null
                }) { Text(stringResource(R.string.remove)) }
            },
            dismissButton = {
                TextButton(onClick = { removing = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
