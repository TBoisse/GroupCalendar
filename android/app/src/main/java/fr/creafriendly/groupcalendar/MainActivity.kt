package fr.creafriendly.groupcalendar

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import fr.creafriendly.groupcalendar.ui.AuthScreen
import fr.creafriendly.groupcalendar.ui.CalendarScreen
import fr.creafriendly.groupcalendar.ui.GroupCalendarTheme
import fr.creafriendly.groupcalendar.ui.GroupsScreen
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

    /** https://gc.creafriendly.fr/join/{token} */
    private fun handleIntent(intent: Intent?) {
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
        }
    }
}
