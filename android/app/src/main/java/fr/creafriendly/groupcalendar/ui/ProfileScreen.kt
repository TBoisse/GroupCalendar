@file:OptIn(ExperimentalMaterial3Api::class)

package fr.creafriendly.groupcalendar.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.creafriendly.groupcalendar.AppViewModel
import fr.creafriendly.groupcalendar.Reminders
import fr.creafriendly.groupcalendar.data.Group
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ProfileScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    val user = vm.user ?: return
    val context = LocalContext.current
    var firstName by remember { mutableStateOf(user.firstName) }
    var language by remember { mutableStateOf(user.language) }
    val readOnly = vm.offline

    LaunchedEffect(vm.refreshTick) {
        vm.launch {
            val me = vm.repo.me()
            vm.updateUser(me)
            firstName = me.firstName
            language = me.language
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        vm.launch {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } } ?: return@launch
            vm.updateUser(vm.repo.uploadPhoto(bytes, mime))
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(s("profile")) },
                    navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
                )
                OfflineBanner(vm.offline)
            }
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Section(s("photo"), s("photo_sub")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Avatar(user.photoUrl, user.firstName.ifEmpty { user.email }, 80.dp)
                    if (!readOnly) Button(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Text(s("change_photo"))
                    }
                }
            }
            Section(s("identity")) {
                OutlinedTextField(
                    firstName, { firstName = it.take(100) }, label = { Text(s("first_name")) }, singleLine = true,
                    enabled = !readOnly, modifier = Modifier.fillMaxWidth(),
                )
                Column {
                    Label(s("language"))
                    Select(language, Strings.LANGUAGES.toList(), { language = it }, Modifier.fillMaxWidth(), enabled = !readOnly)
                }
                Column {
                    Label(s("email"))
                    Text(user.email, color = Palette.Stone500, fontSize = 14.sp)
                }
                if (!readOnly) Button(
                    onClick = { vm.launch { vm.updateUser(vm.repo.updateMe(firstName.trim(), language)) } },
                    enabled = firstName.isNotBlank(),
                ) { Text(s("save")) }
            }
            Section(s("notifications"), s("notifications_sub")) {
                var on by remember { mutableStateOf(Reminders.enabled(context, user.id)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s("notifications_enable"), Modifier.weight(1f), fontSize = 14.sp)
                    Switch(
                        checked = on,
                        onCheckedChange = { on = it; Reminders.setEnabled(context, user.id, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Palette.Contrast, checkedThumbColor = Color.White),
                    )
                }
            }
            var askSignOut by remember { mutableStateOf(false) }
            var askDelete by remember { mutableStateOf(false) }
            Row {
                TextButton(onClick = { askSignOut = true }, colors = ButtonDefaults.textButtonColors(contentColor = Palette.Red)) { Text(s("sign_out")) }
                if (!readOnly) TextButton(onClick = { askDelete = true }, colors = ButtonDefaults.textButtonColors(contentColor = Palette.Red)) {
                    Text(s("delete_account"))
                }
            }
            if (askSignOut) SignOutDialog(onDismiss = { askSignOut = false }, onConfirm = vm::logout)
            if (askDelete) DeleteAccountDialog(vm, onDismiss = { askDelete = false })
        }
    }
}

/** "No" is the highlighted answer: signing out is never one tap away. */
@Composable
private fun SignOutDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val s = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        text = { Text(s("sign_out_confirm"), fontSize = 17.sp) },
        confirmButton = {
            Button(onClick = onDismiss, colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.Contrast)) {
                Text(s("sign_out_no"))
            }
        },
        dismissButton = {
            TextButton(onClick = onConfirm, colors = ButtonDefaults.textButtonColors(contentColor = Palette.Stone500)) { Text(s("sign_out_yes")) }
        },
    )
}

/** Groups the user is the only admin of while others remain: one of them must be named admin first. */
fun groupsNeedingAdmin(groups: List<Group>, userId: Int): List<Group> = groups.filter { g ->
    g.members.size > 1 && g.members.any { it.id == userId && it.isAdmin } && g.members.none { it.id != userId && it.isAdmin }
}

/**
 * Deletion is only possible once the confirmation word (SUPPRIMER, DELETE, ELIMINAR) is typed,
 * and a new admin is picked for each group the user is the only admin of.
 */
@Composable
private fun DeleteAccountDialog(vm: AppViewModel, onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val word = s("delete_account_word")
    val userId = vm.user?.id ?: return
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var successions by remember { mutableStateOf<List<Group>?>(null) }
    val successors = remember { mutableStateMapOf<Int, Int>() }
    LaunchedEffect(Unit) { vm.launch(onError = { onDismiss() }) { successions = groupsNeedingAdmin(vm.repo.groups(), userId) } }
    val ready = successions?.all { it.id in successors } == true
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Color.White,
        title = { Text(s("delete_account")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s("delete_account_warning"), fontSize = 14.sp, color = Palette.Stone500)
                OutlinedTextField(
                    typed, { typed = it.take(30) }, label = { Text(s("delete_account_type", "word" to word)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
                )
                successions.orEmpty().forEach { g ->
                    Column {
                        Label(s("delete_account_successor", "group" to g.name))
                        val options = listOf<Int?>(null).map { it to s("delete_account_successor_pick") } +
                            g.members.filter { it.id != userId }.map { it.id to it.displayName }
                        Select(successors[g.id], options, { id -> if (id == null) successors.remove(g.id) else successors[g.id] = id }, Modifier.fillMaxWidth(), enabled = !busy)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { busy = true; vm.deleteAccount(successors.toMap(), onError = { busy = false }) },
                enabled = !busy && ready && typed.trim() == word,
                colors = ButtonDefaults.buttonColors(containerColor = Palette.Red, contentColor = Color.White),
            ) { Text(s("delete_account")) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text(s("cancel")) } },
    )
}
