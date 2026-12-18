package com.mysuperapp.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.mysuperapp.data.UssdAction
import com.mysuperapp.data.UssdRequest
import com.mysuperapp.parser.Kind

@Composable
internal fun UssdScreen(s: UiState, vm: AppViewModel) {
    val ctx = LocalContext.current
    var action by rememberSaveable { mutableStateOf(UssdAction.SEND) }
    var target by rememberSaveable { mutableStateOf("") }
    var recipientName by rememberSaveable { mutableStateOf<String?>(null) }
    var amount by rememberSaveable { mutableStateOf("") }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var preferSim by rememberSaveable {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { preferSim = it }
    val contact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val uri = it.data?.data ?: return@rememberLauncherForActivityResult
        val numberColumn = ContactsContract.CommonDataKinds.Phone.NUMBER
        val contact = runCatching {
            ctx.contentResolver.query(uri, arrayOf(numberColumn, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) to c.getString(1) else null }
        }.getOrNull()
        val number = contact?.first?.let(UssdRequest::ethiopianPhone)
        if (number == null) error = "Choose a contact with a valid Ethiopian mobile number."
        else {
            target = number
            recipientName = contact.second
            error = null
        }
    }
    val recent = remember(s.ledgers) {
        s.ledgers.values.flatMap { it.entries }.sortedByDescending { it.time }.asSequence()
            .mapNotNull { it.sms }.filter { it.kind == Kind.TB_TRANSFER }
            .mapNotNull { sms -> UssdRequest.ethiopianPhone(sms.recipientId.orEmpty())?.let { it to sms.counterparty } }
            .distinctBy { it.first }.take(5).toList()
    }
    val request = UssdRequest.prepare(action, target, amount)
    fun select(option: UssdAction) {
        if (action != option) {
            action = option
            target = ""
            amount = ""
            recipientName = null
            error = null
        }
    }
    fun closeConfirmation() {
        confirming = false
        if (!action.ethioTelecom) action = UssdAction.SEND
    }

    LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        s.ussdReceipt?.let { receipt ->
            item {
                BpCard {
                    Text("Matching telebirr receipt recorded", fontWeight = FontWeight.Bold, color = Brand.emerald800)
                    receipt.balance?.let { Text("Balance ${Fmt.etb(it, s.hideBalances)}", color = Brand.slate700) }
                }
            }
        }
        if (s.ussdSession != null) item {
            BpCard { Text("Waiting for a matching telebirr receipt. You can check the ledger after completing the session.", color = Brand.slate700) }
        }
        item {
            BpCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionTitle("telebirr", "Prepare an action for your Phone app")
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (option in UssdAction.entries.filter { it.ethioTelecom }) {
                            FilterChip(action == option, onClick = { select(option) }, label = { Text(option.label) })
                        }
                    }
                    action.field?.let { label ->
                        OutlinedTextField(target, { target = it.take(28); recipientName = null; error = null }, Modifier.fillMaxWidth(),
                            label = { Text(label) }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = if (action == UssdAction.SEND) KeyboardType.Phone else KeyboardType.Number))
                    }
                    if (action == UssdAction.SEND) {
                        TextButton(onClick = {
                            try {
                                contact.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                            } catch (_: ActivityNotFoundException) {
                                error = "The contact picker is unavailable. Enter the number above."
                            }
                        }) { Text("Choose contact") }
                        if (recent.isNotEmpty()) {
                            Text("Recent recipients", color = Brand.slate700)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                recent.forEach { (phone, name) ->
                                    val label = name?.let(::cleanName)?.takeUnless { it.all(Char::isDigit) } ?: phone
                                    FilterChip(UssdRequest.ethiopianPhone(target) == phone, onClick = { target = phone; recipientName = label },
                                        label = { Text(label.take(28)) })
                                }
                            }
                        }
                    }
                    if (action.receiptKind != null) {
                        OutlinedTextField(amount, { amount = it.take(13); error = null }, Modifier.fillMaxWidth(),
                            label = { Text("Amount in ETB") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    }
                    error?.let { Text(it, color = Brand.rose600) }
                    PrimaryButton("Review ${action.label.lowercase()}", { confirming = true }, Modifier.fillMaxWidth(), enabled = request != null)
                    TextButton(onClick = {
                        if (preferSim) preferSim = false
                        else if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) preferSim = true
                        else permission.launch(Manifest.permission.READ_PHONE_STATE)
                    }) { Text(if (preferSim) "Ethio telecom SIM preferred · Change" else "Prefer Ethio telecom SIM") }
                }
            }
        }
        item {
            BpCard {
                SectionTitle("CBE", "Mobile Banking · *889#")
                TextButton(onClick = { select(UssdAction.CBE_MOBILE); confirming = true }) { Text("CBE Mobile Banking") }
            }
        }
    }
    if (confirming && request != null) {
        AlertDialog(
            onDismissRequest = ::closeConfirmation,
            title = { Text(request.action.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (request.action == UssdAction.SEND) recipientName?.let { Text(it, fontWeight = FontWeight.Bold) }
                    if (request.target.isNotEmpty()) Text("${request.action.field} · ${request.target}")
                    request.amount?.let { Text(Fmt.etb(it), fontWeight = FontWeight.Bold) }
                    Text("Tap Call in the Phone app. Check the provider’s details and enter your PIN there when prompted.")
                    if (request.action.ethioTelecom) {
                        Text("Choose your Ethio telecom SIM if the Phone app asks.", color = Brand.slate600)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val dial = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", request.code, null))
                    if (request.action.ethioTelecom && preferSim) {
                        ethioPhoneAccount(ctx.getSystemService(TelecomManager::class.java), ctx.getSystemService(TelephonyManager::class.java))
                            ?.let { dial.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
                    }
                    try {
                        ctx.startActivity(dial)
                        vm.trackUssd(request)
                    } catch (_: ActivityNotFoundException) {
                        error = "This device doesn’t have a Phone app that can open the request."
                    } catch (_: SecurityException) {
                        error = "Android couldn’t open the Phone app for this request."
                    }
                    closeConfirmation()
                }) { Text("Open Phone app") }
            },
            dismissButton = { TextButton(onClick = ::closeConfirmation) { Text("Cancel") } },
        )
    }
}

private fun ethioPhoneAccount(telecom: TelecomManager?, telephony: TelephonyManager?): PhoneAccountHandle? =
    runCatching {
        telecom?.callCapablePhoneAccounts?.filter {
            telephony?.createForPhoneAccountHandle(it)?.simOperator == "63601"
        }?.singleOrNull()
    }.getOrNull()
