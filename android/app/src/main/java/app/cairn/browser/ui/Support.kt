package app.cairn.browser.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cairn.browser.BuildConfig
import app.cairn.browser.browser.Browser
import app.cairn.browser.data.Plan

/** Support / payments: UPI deep link (GPay, PhonePe, Paytm, BHIM…), email and phone/WhatsApp contact. */
object Support {
    val upiId: String get() = BuildConfig.UPI_ID.trim()
    const val EMAIL = BuildConfig.SUPPORT_EMAIL
    const val PHONE = BuildConfig.SUPPORT_PHONE

    /** upi://pay deep link per the NPCI linking spec. Amount is in rupees with 2 decimals. */
    fun upiLink(amount: Int?, note: String = "Support Cairn", ref: String = "CAIRN" + System.currentTimeMillis()): Uri = Uri.Builder().scheme("upi").authority("pay")
        .appendQueryParameter("pa", upiId)
        .appendQueryParameter("pn", BuildConfig.UPI_NAME)
        .apply { if (amount != null && amount > 0) appendQueryParameter("am", "%d.00".format(amount)) }
        .appendQueryParameter("cu", "INR")
        .appendQueryParameter("tn", note)
        .appendQueryParameter("tr", ref)
        .build()

    /** Opens the user's UPI app picker. Returns false (and copies the UPI ID) when no UPI app is installed. */
    fun pay(ctx: Context, amount: Int?): Boolean {
        if (upiId.isBlank()) { Browser.activity.toast("UPI payments will be available soon"); return false }
        val i = Intent(Intent.ACTION_VIEW, upiLink(amount))
        val apps = runCatching { ctx.packageManager.queryIntentActivities(i, 0) }.getOrDefault(emptyList())
        if (apps.isEmpty()) {
            copyText(ctx, "UPI ID", upiId)
            Browser.activity.toast("No UPI app found. UPI ID copied: $upiId")
            return false
        }
        return runCatching { ctx.startActivity(Intent.createChooser(i, "Pay with").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrElse { false }
    }

    fun email(ctx: Context, subject: String = "Cairn support") = launch(ctx, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$EMAIL"))
        .putExtra(Intent.EXTRA_EMAIL, arrayOf(EMAIL)).putExtra(Intent.EXTRA_SUBJECT, subject)
        .putExtra(Intent.EXTRA_TEXT, "\n\n—\nCairn ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.MODEL}"), EMAIL)

    fun call(ctx: Context) = launch(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:$PHONE")), PHONE)
    fun whatsapp(ctx: Context) = launch(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/${PHONE.filter { it.isDigit() }}?text=" + Uri.encode("Hi, I need help with Cairn"))), PHONE)

    private fun launch(ctx: Context, i: Intent, fallback: String) {
        try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: ActivityNotFoundException) { copyText(ctx, "Contact", fallback); Browser.activity.toast("Copied $fallback") }
    }
}

@Composable
fun SupportScreen() {
    val ctx = LocalContext.current
    ScreenHeader("Support & contact", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        Row2(Ic.WorkspacePremium, if (Plan.isPro) "Cairn Pro is active" else "Get Cairn Pro", if (Plan.isPro) "Until ${Plan.untilLabel()}" else "Unlimited agent from ₹199/month · browsing is free",
            tint = C.agent, onClick = { Ui.go("settings/pro") })
        // Payment card
        Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.surface2).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Payments, null, tint = C.agent, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(10.dp))
                Text("Support Cairn", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text("Cairn is free and private. If it helps you, chip in with UPI. It keeps the AI servers running.",
                color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(14.dp))
            var amount by remember { mutableStateOf(99) }
            var custom by remember { mutableStateOf("") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(49, 99, 199, 499).forEach { a -> Chip("₹$a", selected = custom.isBlank() && amount == a) { amount = a; custom = "" } }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(custom, { v -> custom = v.filter { it.isDigit() }.take(6) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Other amount (₹)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = fieldColors())
            Spacer(Modifier.height(14.dp))
            val amt = custom.toIntOrNull()?.takeIf { it > 0 } ?: amount
            PrimaryButton(if (Support.upiId.isBlank()) "UPI coming soon" else "Pay ₹$amt with UPI", Modifier.fillMaxWidth(),
                enabled = Support.upiId.isNotBlank() && amt in 1..100000, icon = Ic.Payments) { Support.pay(ctx, amt) }
            if (Support.upiId.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("UPI ID: ${Support.upiId}", color = C.faint, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    IconBtn(Ic.ContentCopy, "Copy UPI ID", tint = C.faint, size = 34.dp) { copyText(ctx, "UPI ID", Support.upiId); Browser.activity.toast("UPI ID copied") }
                }
                Text("Opens GPay, PhonePe, Paytm, BHIM or any UPI app. Cairn never sees your bank details.", color = C.faint, fontSize = 11.5.sp, lineHeight = 16.sp)
            }
        }
        SectionLabel("Contact")
        Group {
            Row2(Ic.Mail, "Email support", Support.EMAIL, onClick = { Support.email(ctx) }); Divider()
            Row2(Ic.QuestionAnswer, "WhatsApp", "+91 85294 18454", onClick = { Support.whatsapp(ctx) }); Divider()
            Row2(Ic.Phone, "Call", "+91 85294 18454", onClick = { Support.call(ctx) }); Divider()
            Row2(Ic.WarningAmber, "Report a bug", "Sends your app version so we can fix it faster", onClick = { Support.email(ctx, "Cairn bug report") })
        }
    }
}

/** Cairn Pro: plans (monthly / 6 months / annual), today's usage and UPI checkout. Browsing is always free. */
@Composable
fun ProScreen() {
    Plan.version
    ScreenHeader("Cairn Pro", { Ui.back() })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 28.dp)) {
        // Status
        Column(Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (Plan.isPro) C.agent.copy(alpha = 0.12f) else C.surface2).padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.WorkspacePremium, null, tint = C.agent, modifier = Modifier.size(22.dp)); Spacer(Modifier.width(10.dp))
                Text(if (Plan.isPro) "Pro · ${Plan.current?.name ?: ""}" else "Free plan", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Text(if (Plan.isPro) "Active until ${Plan.untilLabel()}. Unlimited agent use (fair use)." else "Browsing, Cairn Search, translation, reader and downloads are free forever. The AI agent has a daily limit.",
                color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(12.dp))
            UsageBar("Agent tasks today", Plan.used("task"), Plan.limit("task"))
            Spacer(Modifier.height(8.dp))
            UsageBar("AI answers today", Plan.used("chat"), Plan.limit("chat"))
        }
        SectionLabel(if (Plan.isPro) "Extend your plan" else "Choose a plan")
        var pick by remember { mutableStateOf(Plan.tiers[2]) }
        Plan.tiers.forEach { t ->
            val on = pick == t
            Row(Modifier.padding(horizontal = 16.dp, vertical = 5.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(if (on) C.agent.copy(alpha = 0.10f) else C.surface).border(if (on) 2.dp else 1.dp, if (on) C.agent else C.line, RoundedCornerShape(16.dp))
                .clickable { pick = t }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.name, color = C.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        if (t.id == "annual") { Spacer(Modifier.width(8.dp)); Text("Best value", color = C.accentInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(C.accent).padding(horizontal = 8.dp, vertical = 2.dp)) }
                    }
                    Text(t.note, color = C.muted, fontSize = 12.5.sp)
                }
                Text("₹${"%,d".format(t.price)}", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(10.dp))
        Column(Modifier.padding(horizontal = 16.dp)) {
            PrimaryButton("Pay ₹${"%,d".format(pick.price)} with UPI", Modifier.fillMaxWidth(), icon = Ic.Payments) { Plan.pay(pick) }
            Spacer(Modifier.height(8.dp))
            SecondaryButton("Already paid? Enter UPI reference", Modifier.fillMaxWidth()) { Plan.askUtr = pick }
            Spacer(Modifier.height(10.dp))
            Text("Pays ${Support.upiId} through GPay, PhonePe, Paytm, BHIM or any UPI app. One-time payment, no auto-debit: renew whenever you like and the time adds up. Questions: ${Support.EMAIL}.",
                color = C.faint, fontSize = 11.5.sp, lineHeight = 16.sp)
        }
        SectionLabel("What you get")
        Group {
            listOf("Unlimited agent tasks: shopping, forms, bookings" to Ic.Bot, "Unlimited AI answers, summaries and mind maps" to Ic.Sparkle,
                "Circle to search and file reading without limits" to Ic.Lasso, "Priority help on WhatsApp and email" to Ic.QuestionAnswer).forEachIndexed { i, (s, ic) ->
                if (i > 0) Divider(); Row2(ic, s)
            }
        }
    }
    Plan.askUtr?.let { t -> UtrDialog(t) }
    LaunchedEffect(Unit) { Plan.paying = null }
}

@Composable
private fun UsageBar(label: String, used: Int, limit: Int) {
    Row { Text(label, color = C.muted, fontSize = 12.sp, modifier = Modifier.weight(1f)); Text(if (Plan.isPro) "$used" else "$used / $limit", color = C.text, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
    Spacer(Modifier.height(4.dp))
    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)).background(C.line)) {
        Box(Modifier.fillMaxWidth((used.toFloat() / limit.coerceAtLeast(1)).coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(if (used >= limit) C.err else C.agent))
    }
}

@Composable
private fun UtrDialog(t: Plan.Tier) {
    var utr by remember { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { Plan.askUtr = null }, containerColor = C.surface,
        title = { Text("Confirm your payment", color = C.text, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                Text("If you paid ₹${t.price} to ${Support.upiId}, enter the 12-digit UPI reference number (UTR / UPI Ref No.) from your payment app. Cairn Pro ${t.name} starts right away.",
                    color = C.muted, fontSize = 13.sp, lineHeight = 18.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(utr, { utr = it.filter { c -> c.isLetterOrDigit() }.take(22); bad = false }, singleLine = true, isError = bad,
                    label = { Text("UPI reference number") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = fieldColors())
                if (bad) Text("Enter the 12-digit reference shown after payment", color = C.err, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton({ if (!Plan.confirmUtr(t, utr)) bad = true }) { Text("Activate", color = C.agent, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton({ Plan.askUtr = null }) { Text("Cancel", color = C.muted) } })
}
