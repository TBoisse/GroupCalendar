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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.creafriendly.groupcalendar.AppViewModel
import fr.creafriendly.groupcalendar.Reminders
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
            TextButton(onClick = vm::logout, colors = ButtonDefaults.textButtonColors(contentColor = Palette.Red)) { Text(s("sign_out")) }
        }
    }
}
