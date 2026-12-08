package fr.creafriendly.groupcalendar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.creafriendly.groupcalendar.AppViewModel
import fr.creafriendly.groupcalendar.data.ApiException

@Composable
fun AuthScreen(vm: AppViewModel) {
    val s = LocalStrings.current
    var register by rememberSaveable { mutableStateOf(false) }
    var firstName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by rememberSaveable { mutableStateOf(false) }

    fun submit() {
        error = when {
            register && firstName.isBlank() -> s("first_name")
            email.isBlank() || password.isEmpty() -> s("error_credentials")
            register && password.length < 6 -> s("error_password_short")
            else -> null
        }
        if (error != null) return
        busy = true
        vm.launch(onError = { busy = false }) {
            val auth = try {
                if (register) vm.repo.register(email.trim(), password, firstName.trim(), s.lang) else vm.repo.login(email.trim(), password)
            } catch (e: ApiException) {
                busy = false
                when (e.code) {
                    401 -> { error = s("error_credentials"); return@launch }
                    409 -> { error = s("error_email_taken"); return@launch }
                    else -> throw e
                }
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
                Text(if (register) s("create_account") else s("sign_in"), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                error?.let {
                    Text(it, color = Palette.Red, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().background(Palette.RedLight, RoundedCornerShape(8.dp)).padding(10.dp))
                }
                Column {
                    Label(s("language"))
                    Select(s.lang, Strings.LANGUAGES.toList(), { vm.setLanguage(it) }, Modifier.fillMaxWidth())
                }
                if (register) {
                    OutlinedTextField(firstName, { firstName = it }, label = { Text(s("first_name")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(
                    email, { email = it }, label = { Text(s("email")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                OutlinedTextField(
                    password, { password = it }, label = { Text(s("password")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Button(onClick = ::submit, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    if (busy) CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp)
                    else Text(if (register) s("create_account_btn") else s("sign_in"))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
            Text(if (register) s("have_account") else s("no_account"), color = Palette.Stone500, fontSize = 14.sp)
            TextButton(onClick = { register = !register; error = null }) {
                Text(if (register) s("sign_in") else s("create_one"), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
