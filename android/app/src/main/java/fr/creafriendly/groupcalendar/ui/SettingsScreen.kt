@file:OptIn(ExperimentalMaterial3Api::class)

package fr.creafriendly.groupcalendar.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.creafriendly.groupcalendar.AppViewModel
import fr.creafriendly.groupcalendar.Reminders
import fr.creafriendly.groupcalendar.data.Category
import fr.creafriendly.groupcalendar.data.Group
import fr.creafriendly.groupcalendar.data.Member
import fr.creafriendly.groupcalendar.data.Validation
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Composable
fun SettingsScreen(vm: AppViewModel, groupId: Int) {
    val s = LocalStrings.current
    val context = LocalContext.current
    var group by remember { mutableStateOf<Group?>(null) }
    var reload by remember { mutableStateOf(0) }
    var shownMember by remember { mutableStateOf<Member?>(null) }
    // An action on a member waiting for confirmation: (question, button label, action)
    var confirm by remember { mutableStateOf<Triple<String, String, suspend () -> Unit>?>(null) }
    val readOnly = vm.offline

    LaunchedEffect(reload, vm.refreshTick) { vm.launch { group = vm.repo.group(groupId) } }

    fun saved(block: suspend () -> Unit) = vm.launch { block(); reload++ }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(s("group_settings")) },
                    navigationIcon = { IconButton(onClick = vm::back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, s("back_to_calendar")) } },
                )
                OfflineBanner(vm.offline)
            }
        },
    ) { padding ->
        val g = group ?: return@Scaffold
        val me = g.members.firstOrNull { it.id == vm.user?.id }
        // Only the group admins change its settings; everyone keeps their nickname, notifications and the invite link
        val admin = me?.isAdmin == true
        val manage = admin && !readOnly
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            key(g) {
                if (!admin) Text(s("admin_only_note"), fontSize = 14.sp, color = Palette.Stone500)

                Section(s("details")) {
                    var name by remember { mutableStateOf(g.name) }
                    var description by remember { mutableStateOf(g.description) }
                    OutlinedTextField(name, { name = it.take(100) }, label = { Text(s("name")) }, singleLine = true, enabled = manage, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(description, { description = it.take(Validation.GROUP_DESCRIPTION_MAX) }, label = { Text(s("description")) }, minLines = 2, enabled = manage, modifier = Modifier.fillMaxWidth())
                    if (manage) Button(onClick = {
                        saved { vm.repo.updateGroup(g.id, buildJsonObject { put("name", name.trim()); put("description", description.trim()) }) }
                    }, enabled = name.isNotBlank()) { Text(s("save")) }
                }

                Section(s("who_can_edit"), s("who_can_edit_sub")) {
                    Select(
                        g.editPolicy, listOf("all" to s("edit_policy_all"), "creator" to s("edit_policy_creator")),
                        { policy -> saved { vm.repo.updateGroup(g.id, buildJsonObject { put("edit_policy", policy) }) } },
                        Modifier.fillMaxWidth(), enabled = manage,
                    )
                }

                Section(s("auto_list"), s("auto_list_sub")) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(s("auto_list_enable"), Modifier.weight(1f), fontSize = 14.sp)
                        Switch(
                            checked = g.autoList, enabled = manage,
                            onCheckedChange = { on -> saved { vm.repo.updateGroup(g.id, buildJsonObject { put("auto_list", on) }) } },
                            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Contrast, checkedThumbColor = Color.White),
                        )
                    }
                }

                vm.user?.let { user ->
                    Section(s("notifications"), s("notifications_group_sub")) {
                        val allOn = Reminders.enabled(context, user.id)
                        var on by remember { mutableStateOf(Reminders.groupEnabled(context, user.id, g.id)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s("notifications_group_enable"), Modifier.weight(1f), fontSize = 14.sp)
                            Switch(
                                checked = on && allOn, enabled = allOn,
                                onCheckedChange = { on = it; Reminders.setGroupEnabled(context, user.id, g.id, it) },
                                colors = SwitchDefaults.colors(checkedTrackColor = Palette.Contrast, checkedThumbColor = Color.White),
                            )
                        }
                        if (!allOn) Text(s("notifications_all_off"), fontSize = 13.sp, color = Palette.Stone500)
                    }
                }

                Section(s("nickname"), s("nickname_sub")) {
                    var nickname by remember { mutableStateOf(me?.nickname ?: "") }
                    OutlinedTextField(
                        nickname, { nickname = it.take(100) }, singleLine = true, enabled = !readOnly, modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(vm.user?.firstName ?: "") },
                    )
                    if (!readOnly) Button(onClick = { saved { vm.repo.setNickname(g.id, nickname.trim()) } }) { Text(s("save")) }
                }

                Section(s("invite"), s("invite_sub")) {
                    val link = "${vm.repo.baseUrl}/join/${g.inviteUrl.substringAfterLast("/join/")}"
                    Text(link, fontSize = 13.sp, color = Palette.Stone500)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        var copied by remember { mutableStateOf(false) }
                        Button(
                            onClick = {
                                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(g.name, link))
                                copied = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent, contentColor = Palette.Contrast),
                        ) { Text(s(if (copied) "copied" else "copy")) }
                        Button(onClick = {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link).putExtra(Intent.EXTRA_SUBJECT, g.name)
                            context.startActivity(Intent.createChooser(send, s("share")))
                        }) {
                            Icon(Icons.Default.Share, null, Modifier.size(18.dp))
                            Text(" " + s("share"))
                        }
                    }
                    if (manage) {
                        var askRegenerate by remember { mutableStateOf(false) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s("invite_regenerate_sub"), Modifier.weight(1f), fontSize = 13.sp, color = Palette.Stone500)
                            TextButton(onClick = { askRegenerate = true }) { Text(s("invite_regenerate")) }
                        }
                        if (askRegenerate) AlertDialog(
                            onDismissRequest = { askRegenerate = false },
                            containerColor = Color.White,
                            text = { Text(s("invite_regenerate_confirm")) },
                            confirmButton = {
                                TextButton(onClick = { askRegenerate = false; saved { vm.repo.regenerateInvite(g.id) } }) { Text(s("invite_regenerate")) }
                            },
                            dismissButton = { TextButton(onClick = { askRegenerate = false }) { Text(s("cancel")) } },
                        )
                    }
                }

                Section(s("members"), s("members_admin_sub")) {
                    val adminCount = g.members.count { it.isAdmin }
                    Column {
                        g.members.forEachIndexed { i, m ->
                            if (i > 0) HorizontalDivider(color = Palette.Stone100)
                            val isMe = m.id == vm.user?.id
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Row(
                                    Modifier.weight(1f).clickable { shownMember = m }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    MemberAvatar(m, 40.dp)
                                    Column(Modifier.weight(1f)) {
                                        Row {
                                            Text(m.displayName, fontWeight = FontWeight.Medium)
                                            if (isMe) Text(" (${s("you")})", color = Palette.Stone500, fontSize = 14.sp)
                                        }
                                        if (m.nickname != null) Text(m.firstName, color = Palette.Stone500, fontSize = 14.sp)
                                    }
                                    if (m.isAdmin) AdminBadge()
                                }
                                // The last admin keeps the role; an admin cannot remove themselves
                                val canToggle = !(m.isAdmin && adminCount == 1)
                                if (manage && (canToggle || !isMe)) {
                                    var menu by remember { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, null) }
                                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            if (canToggle) DropdownMenuItem(
                                                text = { Text(s(if (m.isAdmin) "admin_remove" else "admin_make")) },
                                                onClick = {
                                                    menu = false
                                                    val action: suspend () -> Unit = { vm.repo.setAdmin(g.id, m.id, !m.isAdmin) }
                                                    if (isMe) confirm = Triple(s("admin_remove_self_confirm"), s("admin_remove"), action)
                                                    else saved(action)
                                                },
                                            )
                                            if (!isMe) DropdownMenuItem(
                                                text = { Text(s("member_remove"), color = Palette.Red) },
                                                onClick = {
                                                    menu = false
                                                    confirm = Triple(s("member_remove_confirm", "name" to m.displayName), s("member_remove")) {
                                                        vm.repo.removeMember(g.id, m.id)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Section(s("colors"), s("colors_sub")) {
                    g.categories.forEach { c -> CategoryRow(vm, c, !manage) { reload++ } }
                    if (manage) NewCategoryRow { name, color -> saved { vm.repo.createCategory(g.id, name, color) } }
                }
            }
        }
    }

    shownMember?.let { MemberDialog(it) { shownMember = null } }
    confirm?.let { (question, label, action) ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = Color.White,
            text = { Text(question) },
            confirmButton = {
                TextButton(onClick = { confirm = null; saved(action) }, colors = ButtonDefaults.textButtonColors(contentColor = Palette.Red)) { Text(label) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(s("cancel")) } },
        )
    }
}

@Composable
private fun AdminBadge() = Text(
    LocalStrings.current("admin"),
    Modifier.clip(RoundedCornerShape(50)).background(Palette.Primary).padding(horizontal = 8.dp, vertical = 2.dp),
    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Palette.Contrast,
)

@Composable
private fun ColorSwatch(color: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.size(40.dp).clip(shape).background(parseColor(color)).border(1.dp, Palette.Stone300, shape).clickable(enabled = enabled, onClick = onClick))
}

@Composable
private fun CategoryRow(vm: AppViewModel, c: Category, readOnly: Boolean, onChanged: () -> Unit) {
    val s = LocalStrings.current
    var name by remember(c) { mutableStateOf(c.name) }
    var color by remember(c) { mutableStateOf(c.color) }
    var picking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ColorSwatch(color, !readOnly) { picking = true }
        OutlinedTextField(name, { name = it.take(50) }, singleLine = true, enabled = !readOnly, modifier = Modifier.weight(1f))
        if (!readOnly) {
            IconButton(onClick = { vm.launch { vm.repo.updateCategory(c.id, name.trim(), color); onChanged() } }, enabled = name.isNotBlank() && (name != c.name || color != c.color)) {
                Icon(Icons.Default.Check, s("save"))
            }
            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, s("delete"), tint = Palette.Red) }
        }
    }
    if (picking) ColorPickerDialog(color, { picking = false }) { color = it; picking = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        containerColor = Color.White,
        text = { Text(s("confirm_delete")) },
        confirmButton = {
            TextButton(onClick = { confirmDelete = false; vm.launch { vm.repo.deleteCategory(c.id); onChanged() } }, colors = ButtonDefaults.textButtonColors(contentColor = Palette.Red)) {
                Text(s("delete"))
            }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(s("cancel")) } },
    )
}

@Composable
private fun NewCategoryRow(onAdd: (String, String) -> Unit) {
    val s = LocalStrings.current
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf("#94b4eb") }
    var picking by remember { mutableStateOf(false) }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ColorSwatch(color, true) { picking = true }
        OutlinedTextField(name, { name = it.take(50) }, singleLine = true, placeholder = { Text(s("new_color_name")) }, modifier = Modifier.weight(1f))
        Button(onClick = { onAdd(name.trim(), color); name = "" }, enabled = name.isNotBlank()) { Text(s("add")) }
    }
    if (picking) ColorPickerDialog(color, { picking = false }) { color = it; picking = false }
}
