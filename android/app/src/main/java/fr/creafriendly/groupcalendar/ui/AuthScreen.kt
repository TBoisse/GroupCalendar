package fr.creafriendly.groupcalendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.creafriendly.groupcalendar.AppViewModel
import fr.creafriendly.groupcalendar.data.ApiException
import fr.creafriendly.groupcalendar.data.Validation
import fr.creafriendly.groupcalendar.isSuspended

private val Green = Color(0xFF15803D)
private val StrengthColors = listOf(Color(0xFFEF4444), Color(0xFFFBBF24), Color(0xFF16A34A))

@Composable
fun AuthScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    var register by rememberSaveable { mutableStateOf(false) }
    var firstName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    // Passwords are never saved with the screen state
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by rememberSaveable { mutableStateOf(false) }

    fun submit() {
        error = when {
            register && firstName.isBlank() -> s("first_name")
            email.isBlank() || password.isEmpty() -> s("error_credentials")
            register && !Validation.emailValid(email) -> s("error_email_invalid")
            register && !Validation.passwordStrong(password) -> s("error_password_weak")
            register && password != confirm -> s("error_password_mismatch")
            else -> null
        }
        if (error != null) return
        busy = true
        vm.launch(onError = { busy = false }) {
            val auth = try {
                if (register) vm.repo.register(email.trim(), password, firstName.trim(), s.lang) else vm.repo.login(email.trim(), password)
            } catch (e: ApiException) {
                busy = false
                error = when (e.code) {
                    401 -> s("error_credentials")
                    403 -> if (isSuspended(e)) s("error_suspended") else throw e
                    409 -> s("error_email_taken")
                    422 -> s(if (register) "error_password_weak" else "error_credentials")
                    429 -> s("error_too_many", "minutes" to ((e.retryAfter ?: 900) + 59) / 60)
                    else -> throw e
                }
                return@launch
            }
            vm.loggedIn(auth)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Palette.Stone50).safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Logo(72.dp, Modifier.padding(top = 32.dp))
        Text("GroupCalendar", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Text(s("tagline"), color = Palette.Stone500, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp, bottom = 28.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color.White,
            modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().border(1.dp, Palette.Stone200, RoundedCornerShape(12.dp)),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (register) s("create_account") else s("sign_in"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    // Changing language keeps the first name and email, never the passwords
                    LanguageMenu(s.lang) { vm.setLanguage(it); password = ""; confirm = ""; error = null }
                }
                error?.let {
                    Text(it, color = Palette.Red, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().background(Palette.RedLight, RoundedCornerShape(8.dp)).padding(10.dp))
                }
                val label: @Composable (String) -> Unit = { if (register) RequiredLabel(it) else Text(it) }
                if (register) {
                    OutlinedTextField(
                        firstName, { firstName = it.take(Validation.NAME_MAX) }, label = { label(s("first_name")) },
                        singleLine = true, modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    email, { email = it.take(Validation.EMAIL_MAX) }, label = { label(s("email")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                if (register) {
                    Column {
                        PasswordField(password, { password = it.take(Validation.PASSWORD_MAX) }, label = { label(s("password")) }, Modifier.fillMaxWidth())
                        PasswordStrength(password)
                    }
                    val mismatch = confirm.isNotEmpty() && confirm != password
                    PasswordField(
                        confirm, { confirm = it.take(Validation.PASSWORD_MAX) }, label = { label(s("password_confirm")) }, Modifier.fillMaxWidth(),
                        isError = mismatch,
                        supportingText = if (confirm.isEmpty()) null else {
                            { Text(s(if (mismatch) "password_mismatch" else "password_match"), color = if (mismatch) Palette.Red else Green) }
                        },
                    )
                } else {
                    PasswordField(password, { password = it.take(Validation.PASSWORD_MAX) }, label = { Text(s("password")) }, Modifier.fillMaxWidth())
                }
                Button(onClick = ::submit, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    if (busy) CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp)
                    else Text(if (register) s("create_account_btn") else s("sign_in"))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            Text(if (register) s("have_account") else s("no_account"), color = Palette.Stone500, fontSize = 14.sp)
            TextButton(onClick = { register = !register; error = null; confirm = "" }) {
                Text(if (register) s("sign_in") else s("create_one"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Three bars and the three rules, turning green as the password meets them (same as the web sign-up form). */
@Composable
private fun PasswordStrength(password: String) {
    val s = LocalStrings.current
    val rules = Validation.passwordRules(password)
    val met = rules.count { it }
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i ->
            val color = if (password.isNotEmpty() && i < met) StrengthColors[met - 1] else Palette.Stone200
            Box(Modifier.weight(1f).height(4.dp).background(color, RoundedCornerShape(2.dp)))
        }
    }
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf("length", "digit", "special").forEachIndexed { i, rule ->
            val ok = rules[i]
            val color = if (ok) Green else Palette.Stone500
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).border(1.dp, color, CircleShape), contentAlignment = Alignment.Center) {
                    if (ok) Text("✓", color = color, fontSize = 9.sp, lineHeight = 9.sp)
                }
                Text(s("password_rule_$rule"), color = color, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}
