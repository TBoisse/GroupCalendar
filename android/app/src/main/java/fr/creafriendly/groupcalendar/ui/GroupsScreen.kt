@file:OptIn(ExperimentalMaterial3Api::class)

package fr.creafriendly.groupcalendar.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.creafriendly.groupcalendar.AppViewModel
import fr.creafriendly.groupcalendar.Screen
import fr.creafriendly.groupcalendar.data.Group
import fr.creafriendly.groupcalendar.data.InvitePreview
import fr.creafriendly.groupcalendar.data.Validation

@Composable
fun GroupsScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    var groups by remember { mutableStateOf<List<Group>?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var joining by remember { mutableStateOf(false) }

    fun load() {
        refreshing = true
        vm.launch(onError = { refreshing = false }) {
            groups = vm.repo.groups()
            refreshing = false
        }
    }
    LaunchedEffect(vm.refreshTick) { load() }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Logo(30.dp)
                            Text("GroupCalendar", fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
                        }
                    },
                    actions = {
                        if (!vm.offline) TextButton(onClick = { joining = true }) { Text(s("join")) }
                        vm.user?.let { u ->
                            IconButton(onClick = { vm.navigate(Screen.Profile) }) { Avatar(u.photoUrl, u.firstName.ifEmpty { u.email }, 32.dp) }
                        }
                    },
                )
                OfflineBanner(vm.offline)
            }
        },
        floatingActionButton = {
            if (!vm.offline) ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text(s("new_group")) })
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = ::load, modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
                item {
                    Text(s("your_groups"), fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text(s("your_groups_sub"), fontSize = 14.sp, color = Palette.Stone500)
                }
                val list = groups
                if (list != null && list.isEmpty()) item {
                    Surface(shape = RoundedCornerShape(10.dp), color = Color.White, modifier = Modifier.fillMaxWidth().border(1.dp, Palette.Stone200, RoundedCornerShape(10.dp))) {
                        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(s("no_group"), fontWeight = FontWeight.SemiBold)
                            Text(s("no_group_sub"), color = Palette.Stone500, fontSize = 14.sp, textAlign = TextAlign.Center)
                            if (!vm.offline) TextButton(onClick = { joining = true }) { Text(s("join_group")) }
                        }
                    }
                }
                items(list.orEmpty(), key = { it.id }) { g -> GroupCard(g) { vm.navigate(Screen.Calendar(g.id)) } }
            }
        }
    }

    if (creating) NewGroupDialog(onDismiss = { creating = false }) { name, description, policy ->
        vm.launch {
            val group = vm.repo.createGroup(name, description, policy)
            creating = false
            vm.navigate(Screen.Calendar(group.id))
        }
    }
    if (joining) JoinDialog(onDismiss = { joining = false }) { link ->
        joining = false
        vm.join(inviteToken(link))
    }
}

/** Accepts a full invite link (…/join/TOKEN) or the bare token. */
fun inviteToken(link: String): String = link.trim().substringAfterLast("/join/").substringBefore("?").trim('/')

@Composable
private fun GroupCard(g: Group, onClick: () -> Unit) {
    val s = LocalStrings.current
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        modifier = Modifier.fillMaxWidth().border(1.dp, Palette.Stone200, RoundedCornerShape(10.dp)).clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(g.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                if (g.description.isNotEmpty()) Text(g.description, color = Palette.Stone500, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box {
                    g.members.take(5).forEachIndexed { i, m ->
                        MemberAvatar(m, 28.dp, Modifier.offset(x = (i * 20).dp).border(2.dp, Color.White, CircleShape))
                    }
                }
                val n = g.members.size
                Text(
                    s(if (n > 1) "member_many" else "member_one", "n" to n),
                    color = Palette.Stone500, fontSize = 14.sp,
                    modifier = Modifier.padding(start = (8 + 20 * (minOf(n, 5) - 1) + 28).dp),
                )
            }
        }
    }
}

@Composable
private fun NewGroupDialog(onDismiss: () -> Unit, onCreate: (String, String, String) -> Unit) {
    val s = LocalStrings.current
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var policy by remember { mutableStateOf("all") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(s("new_group")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(100) }, label = { Text(s("name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(description, { description = it.take(Validation.GROUP_DESCRIPTION_MAX) }, label = { Text(s("description")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Column {
                    Label(s("who_can_edit"))
                    Select(policy, listOf("all" to s("edit_policy_all"), "creator" to s("edit_policy_creator")), { policy = it }, Modifier.fillMaxWidth())
                    Text(s("who_can_edit_sub"), fontSize = 12.sp, color = Palette.Stone500, modifier = Modifier.padding(top = 4.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(name.trim(), description.trim(), policy) }, enabled = name.isNotBlank()) { Text(s("create")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s("cancel")) } },
    )
}

@Composable
private fun JoinDialog(onDismiss: () -> Unit, onJoin: (String) -> Unit) {
    val s = LocalStrings.current
    var link by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(s("join_group")) },
        text = { OutlinedTextField(link, { link = it }, label = { Text(s("invite_link")) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onJoin(link) }, enabled = inviteToken(link).isNotEmpty()) { Text(s("join")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s("cancel")) } },
    )
}

/** Opened from an invite link: says which group it is and joins only if the user agrees. */
@Composable
fun InviteDialog(preview: InvitePreview, onAnswer: (Boolean) -> Unit) {
    val s = LocalStrings.current
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        containerColor = Color.White,
        title = {
            Column {
                Text(s("join_prompt"), fontSize = 14.sp, color = Palette.Stone500)
                Text(preview.name)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (preview.description.isNotEmpty()) Text(preview.description, fontSize = 14.sp, maxLines = 4)
                Text(s(if (preview.memberCount > 1) "member_many" else "member_one", "n" to preview.memberCount), fontSize = 13.sp, color = Palette.Stone500)
            }
        },
        confirmButton = { Button(onClick = { onAnswer(true) }) { Text(s("join_button")) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(s("cancel")) } },
    )
}
