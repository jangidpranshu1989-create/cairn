package app.cairn.browser.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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

/** Support / payments: UPI deep link (GPay, PhonePe, Paytm, BHIM…), email and phone/WhatsApp contact. */
object Support {
    val upiId: String get() = BuildConfig.UPI_ID.trim()
    const val EMAIL = BuildConfig.SUPPORT_EMAIL
    const val PHONE = BuildConfig.SUPPORT_PHONE

    /** upi://pay deep link per the NPCI linking spec. Amount is in rupees with 2 decimals. */
    fun upiLink(amount: Int?, note: String = "Support Cairn"): Uri = Uri.Builder().scheme("upi").authority("pay")
        .appendQueryParameter("pa", upiId)
        .appendQueryParameter("pn", BuildConfig.UPI_NAME)
        .apply { if (amount != null && amount > 0) appendQueryParameter("am", "%d.00".format(amount)) }
        .appendQueryParameter("cu", "INR")
        .appendQueryParameter("tn", note)
        .appendQueryParameter("tr", "CAIRN" + System.currentTimeMillis())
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
