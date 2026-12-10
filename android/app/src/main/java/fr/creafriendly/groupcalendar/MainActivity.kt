package fr.creafriendly.groupcalendar

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import fr.creafriendly.groupcalendar.ui.AuthScreen
import fr.creafriendly.groupcalendar.ui.CalendarScreen
import fr.creafriendly.groupcalendar.ui.GroupCalendarTheme
import fr.creafriendly.groupcalendar.ui.GroupsScreen
import fr.creafriendly.groupcalendar.ui.InviteDialog
import fr.creafriendly.groupcalendar.ui.LocalStrings
import fr.creafriendly.groupcalendar.ui.ProfileScreen
import fr.creafriendly.groupcalendar.ui.SettingsScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent { App(vm) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** https://gc.creafriendly.fr/join/{token}, or a reminder (opens its group). */
    private fun handleIntent(intent: Intent?) {
        intent?.getIntExtra(Reminders.EXTRA_GROUP, -1)?.takeIf { it >= 0 }?.let { vm.openGroup(it); return }
        val path = intent?.data?.path ?: return
        val token = path.removePrefix("/join/").trim('/')
        if (path.startsWith("/join/") && token.isNotEmpty()) vm.openInvite(token)
    }
}

@Composable
fun App(vm: AppViewModel) {
    GroupCalendarTheme {
        CompositionLocalProvider(LocalStrings provides vm.strings) {
            if (vm.user == null) {
                AuthScreen(vm)
                return@CompositionLocalProvider
            }
            AskNotificationPermission()
            BackHandler(enabled = vm.stack.size > 1) { vm.back() }
            val screen = vm.stack.last()
            key(screen) {
                when (screen) {
                    Screen.Groups -> GroupsScreen(vm)
                    Screen.Profile -> ProfileScreen(vm)
                    is Screen.Calendar -> CalendarScreen(vm, screen.groupId)
                    is Screen.Settings -> SettingsScreen(vm, screen.groupId)
                }
            }
            vm.invite?.let { (_, preview) -> InviteDialog(preview, vm::answerInvite) }
        }
    }
}

/** Reminders need the notification permission on Android 13+: asked once signed in. */
@Composable
private fun AskNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED) launcher.launch(permission)
    }
}
