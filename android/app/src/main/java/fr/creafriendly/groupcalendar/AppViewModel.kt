package fr.creafriendly.groupcalendar

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import fr.creafriendly.groupcalendar.data.ApiException
import fr.creafriendly.groupcalendar.data.AuthResponse
import fr.creafriendly.groupcalendar.data.InvitePreview
import fr.creafriendly.groupcalendar.data.OfflineException
import fr.creafriendly.groupcalendar.data.Repository
import fr.creafriendly.groupcalendar.data.User
import fr.creafriendly.groupcalendar.ui.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException

/** A suspended account: every request answers 403 with this message, and signing in is refused. */
fun isSuspended(e: ApiException) = e.code == 403 && e.message == "This account is suspended"

sealed interface Screen {
    data object Groups : Screen
    data object Profile : Screen
    data class Calendar(val groupId: Int) : Screen
    data class Settings(val groupId: Int) : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val repo = Repository(app)

    var user by mutableStateOf(repo.savedUser())
        private set
    var strings by mutableStateOf(Strings.load(app, repo.language))
        private set
    val stack = mutableStateListOf<Screen>(Screen.Groups)

    /** Bumped when the network comes back after being offline: screens reload on it. */
    var refreshTick by mutableIntStateOf(0)
        private set

    val offline: Boolean get() = repo.offline

    private var pendingInvite: String? = null

    /** An invite link waiting for the user to confirm (or cancel) joining. */
    var invite by mutableStateOf<Pair<String, InvitePreview>?>(null)
        private set

    private val connectivity = app.getSystemService(ConnectivityManager::class.java)
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            viewModelScope.launch { if (repo.offline) refreshTick++ }
        }
    }

    init {
        runCatching { connectivity.registerDefaultNetworkCallback(networkCallback) }
        if (user != null) {
            launch { user = repo.me() }
            Reminders.refresh(app)
        }
    }

    override fun onCleared() {
        runCatching { connectivity.unregisterNetworkCallback(networkCallback) }
    }

    fun setLanguage(lang: String) {
        repo.language = lang
        strings = Strings.load(getApplication(), lang)
    }

    fun updateUser(updated: User) {
        user = updated
        setLanguage(updated.language)
    }

    fun loggedIn(auth: AuthResponse) {
        repo.saveSession(auth)
        updateUser(auth.user)
        stack.clear()
        stack.add(Screen.Groups)
        Reminders.refresh(getApplication())
        pendingInvite?.let { pendingInvite = null; previewInvite(it) }
    }

    fun logout() {
        invite = null
        Reminders.stop(getApplication())
        repo.clearSession()
        user = null
        stack.clear()
        stack.add(Screen.Groups)
    }

    fun navigate(screen: Screen) {
        stack.add(screen)
    }

    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    /** Opened from an invite link: ask to join now, or right after signing in. Opening a link never joins by itself. */
    fun openInvite(token: String) {
        if (user == null) pendingInvite = token else previewInvite(token)
    }

    private fun previewInvite(token: String) = launch {
        val preview = repo.invitePreview(token)
        if (preview.isMember) openGroup(preview.id) else invite = token to preview
    }

    fun answerInvite(accept: Boolean) {
        val token = invite?.first ?: return
        invite = null
        if (accept) join(token)
    }

    /** Deletes the account once a new admin is named in each group the user is the only admin of. */
    fun deleteAccount(successors: Map<Int, Int>, onError: () -> Unit) = launch(onError = { onError() }) {
        successors.forEach { (groupId, userId) -> repo.setAdmin(groupId, userId, true) }
        repo.deleteAccount()
        logout()
    }

    /** Opened from a reminder. */
    fun openGroup(id: Int) {
        if (user == null) return
        stack.removeAll { it is Screen.Calendar && it.groupId == id }
        navigate(Screen.Calendar(id))
    }

    fun join(token: String) = launch {
        val group = repo.join(token)
        stack.removeAll { it is Screen.Calendar && it.groupId == group.id }
        navigate(Screen.Calendar(group.id))
    }

    fun toast(message: String) {
        Toast.makeText(getApplication(), message, Toast.LENGTH_LONG).show()
    }

    fun showError(e: Throwable) {
        when (e) {
            is ApiException -> when {
                e.code == 401 -> logout()
                isSuspended(e) -> { logout(); toast(strings("error_suspended")) }
                else -> toast(e.message ?: strings("error_generic"))
            }
            is OfflineException -> toast(strings("offline_no_data"))
            is IOException -> toast(strings("error_network"))
            else -> toast(strings("error_generic"))
        }
    }

    /** Runs a request, reporting failures; [onError] runs after the message is shown. */
    fun launch(onError: (Throwable) -> Unit = {}, block: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showError(e)
            onError(e)
        }
    }
}
