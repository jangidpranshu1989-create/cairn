package app.cairn.chat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.chat.data.Api
import app.cairn.chat.data.Chat
import kotlinx.coroutines.launch

@Composable
fun Welcome() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hasBrowser = remember { browserTrusted(ctx) }
    var email by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var showEmail by remember { mutableStateOf(!hasBrowser) }
    var busy by remember { mutableStateOf(false) }
    val err = Ui.signInError
    Column(Modifier.fillMaxSize().background(C.bg).systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (Ui.welcome) Row(Modifier.fillMaxWidth().padding(top = 8.dp)) { IconButton(onClick = { Ui.welcome = false }) { Icon(Ic.ArrowBack, "Back", tint = C.text) } }
        Spacer(Modifier.height(if (Ui.welcome) 16.dp else 64.dp))
        Box(Modifier.size(76.dp).clip(RoundedCornerShape(24.dp)).background(C.surface2), contentAlignment = Alignment.Center) { Logo(44.dp) }
        Spacer(Modifier.height(22.dp))
        Text("Cairn Chat", style = MaterialTheme.typography.displaySmall, color = C.text)
        Spacer(Modifier.height(8.dp))
        Text("Live answers from the web, files, images and apps, in your language. Works with the Cairn browser.", color = C.muted,
            style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Feature(Ic.Globe, "Live web and news", "Answers with sources, weather, markets and crypto")
            Feature(Ic.FileText, "Files and artifacts", "Word, PDF, Excel, slides, code and live app previews")
            Feature(Ic.Compass, "Built for the Cairn browser", "Ask about any page you're reading, links open in Cairn")
        }
        Spacer(Modifier.height(28.dp))
        if (hasBrowser) {
            Button(onClick = { Ui.act.signInWithBrowser() }, enabled = !Ui.signingIn && !busy, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.accent, contentColor = C.accentInk)) {
                if (Ui.signingIn) CircularProgressIndicator(Modifier.size(18.dp), color = C.accentInk, strokeWidth = 2.dp)
                else { Icon(Ic.Compass, null, Modifier.size(18.dp)); Spacer(Modifier.width(10.dp)); Text("Continue with Cairn browser", fontWeight = FontWeight.SemiBold) }
            }
            Text("Uses the account you're signed in to in the Cairn browser. Confirm with your fingerprint, no password needed.",
                color = C.faint, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            Spacer(Modifier.height(10.dp))
        }
        if (showEmail) {
            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next), shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(pw, { pw = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(), visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done), shape = RoundedCornerShape(14.dp), colors = fieldColors())
            Spacer(Modifier.height(10.dp))
            Button(onClick = {
                busy = true; Ui.signInError = null
                scope.launch { runCatching { Api.login(email, pw) }.onSuccess { Chat.newChat() }.onFailure { Ui.signInError = it.message }; busy = false }
            }, enabled = !busy && email.contains('@') && pw.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (hasBrowser) C.surface2 else C.accent, contentColor = if (hasBrowser) C.text else C.accentInk)) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Sign in", fontWeight = FontWeight.SemiBold)
            }
            Text("No account? Create one free on Cairn Cloud", color = C.agent, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp).clickable { openLink(ctx, Api.base() + "/accounts/") })
        } else OutlinedButton(onClick = { showEmail = true }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
            Icon(Ic.Login, null, Modifier.size(18.dp), tint = C.text); Spacer(Modifier.width(10.dp)); Text("Sign in with email", color = C.text)
        }
        if (!Ui.welcome) TextButton(onClick = {
            busy = true; Ui.signInError = null
            scope.launch { runCatching { Api.startGuest() }.onFailure { Ui.signInError = it.message ?: "Cairn Cloud isn't reachable right now" }; busy = false }
        }, enabled = !busy, modifier = Modifier.padding(top = 6.dp)) { Text("Continue as guest", color = C.muted) }
        err?.let { Text(it, color = C.err, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(24.dp))
        Text("Your chats sync with Cairn Chat on the web and in the browser. Guest chats move to your account when you sign in.", color = C.faint, fontSize = 12.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Feature(icon: ImageVector, title: String, sub: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(16.dp)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(C.agentSoft), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(18.dp), tint = C.agent) }
        Spacer(Modifier.width(12.dp))
        Column { Text(title, color = C.text, style = MaterialTheme.typography.titleSmall); Text(sub, color = C.muted, fontSize = 12.5.sp, lineHeight = 17.sp) }
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.agent, unfocusedBorderColor = C.line2, focusedTextColor = C.text, unfocusedTextColor = C.text,
    cursorColor = C.agent, focusedLabelColor = C.agent, unfocusedLabelColor = C.muted, focusedContainerColor = C.surface, unfocusedContainerColor = C.surface)
