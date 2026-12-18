package com.mysuperapp.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.parser.Accounts
import com.mysuperapp.parser.Bank
import com.mysuperapp.parser.Kind
import java.time.LocalDate

// ---------------------------------------------------------------- SMS rules (review + export)

@Composable
fun RulesTab(s: UiState, onExport: () -> Unit, onReview: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val review = s.review.filter { it.accountKey == null || it.accountKey in s.tracked }
    var showOther by rememberSaveable { mutableStateOf(false) }
    val parsed = s.ledgers.values.sumOf { it.entries.count { e -> e.sms != null } }
    LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(CardShape).background(Brand.forest).padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(BpIcons.Code, Color.White.copy(alpha = 0.08f), Brand.emerald400)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("On-device regex SMS engine", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        Text("100% local parsing on this phone", color = Brand.emerald300, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EngineStat("Stored", "${s.storedCount}", Modifier.weight(1f))
                    EngineStat("Parsed", "$parsed", Modifier.weight(1f))
                    EngineStat("Unknown", "${review.size}", Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Text("Trusted senders", color = Brand.emerald400, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("CBE", Color.White.copy(alpha = 0.08f), Color.White, border = Color.White.copy(alpha = 0.15f))
                    Pill("127 · telebirr", Color.White.copy(alpha = 0.08f), Color.White, border = Color.White.copy(alpha = 0.15f))
                }
            }
        }
        item {
            BpCard {
                SectionTitle("Unrecognized formats", "Export them and share, so the parser can learn them")
                TextButton(onClick = onReview) { Text("Open Transaction Review") }
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Export all formats to one text file", onExport, Modifier.fillMaxWidth(),
                    enabled = s.review.isNotEmpty() || s.other.isNotEmpty())
                Spacer(Modifier.height(8.dp))
                Text(
                    if (review.isEmpty()) "Every bank SMS with a balance was understood. Nothing to review."
                    else "These messages use wording the app doesn’t fully recognize. When the account is clear, " +
                        "BirrPulse can work out the amount from the balance change.",
                    color = Brand.slate600, fontSize = 13.sp,
                )
            }
        }
        items(review, key = { "r:" + it.sms.id }) { p ->
            val untrusted = p.kind == Kind.UNTRUSTED_SENDER
            BpCard(padding = 14.dp) {
                Pill(p.kind.label, if (untrusted) Brand.rose50 else Brand.amber50, if (untrusted) Brand.rose600 else Brand.amber700)
                if (untrusted) Text("Real banks don't send from phone numbers. This could be a scam; it is not counted.",
                    color = Brand.rose600, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                if (p.kind == Kind.UNRECOGNIZED && p.accountKey == null && p.bank == Bank.CBE) {
                    Text("BirrPulse couldn’t tell which CBE account this balance belongs to.",
                        color = Brand.slate600, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text("${p.sms.sender} · ${Fmt.dateTime(p.occurredAt)}" + (p.accountKey?.let { " · " + Accounts.label(it) } ?: ""),
                    color = Brand.slate500, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Text(p.sms.body, color = Brand.slate700, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brand.slate50).padding(10.dp))
                TextButton(onClick = { clipboard.setText(AnnotatedString(p.sms.body)) }) {
                    Text("Copy text", color = Brand.emerald700, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (s.other.isNotEmpty()) {
            item {
                TextButton(onClick = { showOther = !showOther }) {
                    Text((if (showOther) "Hide" else "Show") + " ${s.other.size} other bank messages (no balance, not counted)",
                        color = Brand.slate600)
                }
            }
            if (showOther) items(s.other, key = { "o:" + it.sms.id }) { p ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(12.dp)) {
                    Text("${p.sms.sender} · ${Fmt.dateTime(p.occurredAt)}", color = Brand.slate400, fontSize = 11.sp)
                    Text(p.sms.body, color = Brand.slate700, fontSize = 12.sp, maxLines = 3)
                }
            }
        }
    }
}

@Composable
private fun EngineStat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f)).padding(10.dp)) {
        Text(value, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        Text(label, color = Brand.emerald300, fontSize = 11.sp)
    }
}

// ---------------------------------------------------------------- accounts + security + backup

@Composable
fun SettingsTab(s: UiState, vm: AppViewModel, onExport: () -> Unit, onReview: () -> Unit) {
    var section by rememberSaveable { mutableStateOf(0) }
    val reviewCount = s.review.count { it.accountKey == null || it.accountKey in s.tracked }
    Column {
        Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Segmented(listOf("General", "SMS rules" + if (reviewCount > 0) " ($reviewCount)" else ""), section, { section = it },
                Modifier.fillMaxWidth())
        }
        if (section == 0) GeneralSettings(s, vm) else RulesTab(s, onExport, onReview)
    }
}

@Composable
private fun GeneralSettings(s: UiState, vm: AppViewModel) {
    LazyColumn(contentPadding = ContentPad, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { AiCard(s, vm) }
        item {
            SectionTitle("Accounts manager", "${s.tracked.size} of ${s.accounts.size} tracked") {
                if (s.tracked.size < s.accounts.size) {
                    TextButton(onClick = { s.accounts.forEach { vm.setTracked(it.key, true) } }) {
                        Text("Enable all", color = Brand.emerald700, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        items(s.accounts, key = { it.key }) { a ->
            val on = a.key in s.tracked
            AccountManageCard(a, s.accounts, on, s.hideBalances, onToggle = { vm.setTracked(a.key, !on) },
                onMerge = vm::mergeAccounts, onUnmerge = vm::unmerge)
        }
        item {
            OutlinedButton(onClick = { vm.refresh(full = true, force = true) }, enabled = s.permissionGranted,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)) {
                Text("Re-scan whole inbox", color = Brand.emerald700, fontWeight = FontWeight.Bold)
            }
        }
        item { SecurityCard(s, vm) }
        item { BackupCard(s, vm) }
    }
}

@Composable
fun AccountManageCard(
    a: AccountInfo,
    all: List<AccountInfo>,
    on: Boolean,
    hide: Boolean,
    onToggle: () -> Unit,
    onMerge: (String, String) -> Unit,
    onUnmerge: (String) -> Unit,
) {
    BpCard(padding = 0.dp) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Brand.accountGradient(a.key)),
                contentAlignment = Alignment.Center) {
                Text(Brand.shortName(a.key).take(3).uppercase(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (a.primaryCbe) "${a.label} · Primary" else a.label,
                    fontWeight = FontWeight.Bold, color = Brand.slate900, fontSize = 15.sp)
                Text("${a.messageCount} SMS · ${Fmt.month(a.firstAt)} – ${Fmt.month(a.lastAt)}", color = Brand.slate500, fontSize = 12.sp)
                Text(Fmt.etb(a.latestBalance, hide), color = Brand.slate800, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
            Switch(
                checked = on, onCheckedChange = { onToggle() },
                colors = SwitchDefaults.colors(checkedTrackColor = Brand.emerald600, checkedThumbColor = Color.White,
                    uncheckedTrackColor = Brand.slate200, uncheckedThumbColor = Color.White, uncheckedBorderColor = Brand.slate200),
            )
        }
        MergeControls(a, all, onMerge, onUnmerge)
    }
}

/** "This is the same account as…" for duplicates, and undo for earlier merges. */
@Composable
private fun MergeControls(
    a: AccountInfo,
    all: List<AccountInfo>,
    onMerge: (String, String) -> Unit,
    onUnmerge: (String) -> Unit,
) {
    // Only CBE masks can be duplicates; telebirr wallet and saving are genuinely different accounts.
    val others = all.filter { it.key != a.key && Accounts.isCbe(it.key) && Accounts.isCbe(a.key) }
    if (others.isEmpty() && a.mergedFrom.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    HorizontalDivider(color = Brand.slate100)
    Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
        a.mergedFrom.forEach { from ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Includes ${Accounts.label(from)}", color = Brand.slate500, fontSize = 12.sp,
                    modifier = Modifier.weight(1f).padding(start = 6.dp))
                TextButton(onClick = { onUnmerge(from) }) { Text("Undo", color = Brand.rose600) }
            }
        }
        if (others.isNotEmpty()) {
            Box {
                TextButton(onClick = { open = true }) { Text("Same account as…", color = Brand.emerald700) }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    others.forEach { o ->
                        DropdownMenuItem(
                            text = { Text("${o.label}  (${o.messageCount} msgs)") },
                            onClick = { open = false; onMerge(a.key, o.key) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityCard(s: UiState, vm: AppViewModel) {
    val lock = LocalAppLock.current
    val ctx = LocalContext.current
    BpCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(Icons.Filled.Lock, Brand.emerald50, Brand.emerald700)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("App lock", fontWeight = FontWeight.Bold, color = Brand.slate900, fontSize = 15.sp)
                Text("Fingerprint, face or phone PIN to open BirrPulse", color = Brand.slate500, fontSize = 12.sp)
            }
            Switch(
                checked = s.lockEnabled,
                onCheckedChange = { want ->
                    if (lock == null) return@Switch
                    val why = lock.unavailableReason()
                    if (why != null) {
                        Toast.makeText(ctx, why, Toast.LENGTH_LONG).show()
                        return@Switch
                    }
                    lock.authenticate(
                        if (want) "Turn on app lock" else "Turn off app lock",
                        "Confirm it's you",
                        onSuccess = { vm.setLockEnabled(want) },
                    )
                },
                colors = SwitchDefaults.colors(checkedTrackColor = Brand.emerald600, checkedThumbColor = Color.White,
                    uncheckedTrackColor = Brand.slate200, uncheckedThumbColor = Color.White, uncheckedBorderColor = Brand.slate200),
            )
        }
        if (s.lockEnabled) {
            Spacer(Modifier.height(8.dp))
            Text("Locks again after 1 minute in the background. Tap the eye in the header to hide amounts in public.",
                color = Brand.slate500, fontSize = 12.sp)
        }
    }
}

@Composable
private fun BackupCard(s: UiState, vm: AppViewModel) {
    // Password is asked first, then the system picker (choose Google Drive) creates/opens the file.
    var askFor by remember { mutableStateOf<String?>(null) } // "backup" | "restore"
    var pending by remember { mutableStateOf<CharArray?>(null) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val pw = pending; pending = null
        if (uri != null && pw != null) vm.backupTo(uri, pw)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pw = pending; pending = null
        if (uri != null && pw != null) vm.restoreFrom(uri, pw)
    }
    val stale = s.lastBackupAt == 0L || System.currentTimeMillis() - s.lastBackupAt > 7L * 24 * 3600 * 1000

    BpCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(BpIcons.Shield, Brand.emerald50, Brand.emerald700)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Google cloud backup", fontWeight = FontWeight.Bold, color = Brand.slate900, fontSize = 15.sp)
                Text("Keep your financial history if you lose or change your phone", color = Brand.slate500, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        BackupLine(true, "Automatic Google backup",
            "Android backs up BirrPulse's data to your Google account daily (end-to-end encrypted with your screen lock) " +
                "and restores it when you reinstall or set up a new phone.")
        Spacer(Modifier.height(8.dp))
        BackupLine(!stale, "Encrypted backup file",
            if (s.lastBackupAt == 0L) "Never saved. Save one to Google Drive now."
            else "Last saved ${Fmt.ago(s.lastBackupAt)}." + if (stale) " Save a fresh one." else "")
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryButton(if (s.backupBusy) "Working…" else "Back up now", { askFor = "backup" }, Modifier.weight(1f),
                enabled = !s.backupBusy)
            OutlinedButton(onClick = { askFor = "restore" }, enabled = !s.backupBusy, modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp)) {
                Text("Restore", color = Brand.emerald700, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("In the picker, choose “Drive” to save to Google Drive. ${s.storedCount} bank SMS will be included.",
            color = Brand.slate400, fontSize = 11.sp)
    }

    askFor?.let { mode ->
        PasswordDialog(
            confirm = mode == "backup",
            onDismiss = { askFor = null },
            onOk = { pw ->
                askFor = null
                pending = pw
                if (mode == "backup") create.launch("BirrPulse-backup-${LocalDate.now()}.bpbackup")
                else open.launch(arrayOf("*/*"))
            },
        )
    }
}

@Composable
private fun BackupLine(ok: Boolean, title: String, body: String) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (ok) Brand.emerald50 else Brand.amber50)
            .border(1.dp, if (ok) Brand.emerald100 else Brand.amber100, RoundedCornerShape(14.dp)).padding(10.dp),
    ) {
        Icon(if (ok) Icons.Filled.Check else Icons.Filled.Warning, null,
            tint = if (ok) Brand.emerald700 else Brand.amber700, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = if (ok) Brand.emerald800 else Brand.amber700)
            Text(body, fontSize = 12.sp, color = Brand.slate600)
        }
    }
}

@Composable
private fun PasswordDialog(confirm: Boolean, onDismiss: () -> Unit, onOk: (CharArray) -> Unit) {
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val error = when {
        pw.length < 6 -> "At least 6 characters"
        confirm && pw != pw2 -> "Passwords don't match"
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text(if (confirm) "Backup password" else "Backup password", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (confirm) "The file is encrypted with this password. Without it the backup can't be opened — " +
                        "nobody can recover it, so keep it safe."
                    else "Enter the password you used when you saved the backup.",
                    fontSize = 13.sp, color = Brand.slate600,
                )
                OutlinedTextField(pw, { pw = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (confirm) OutlinedTextField(pw2, { pw2 = it }, label = { Text("Repeat password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (pw.isNotEmpty() && error != null) Text(error, color = Brand.rose600, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { onOk(pw.toCharArray()) }, enabled = error == null) {
                Text(if (confirm) "Choose where to save" else "Choose file", color = Brand.emerald700, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Brand.slate500) } },
    )
}


// ---------------------------------------------------------------- AI adviser settings

@Composable
private fun AiCard(s: UiState, vm: AppViewModel) {
    val ctx = LocalContext.current
    var key by remember { mutableStateOf("") }
    var modelsOpen by remember { mutableStateOf(false) }
    val providers = listOf("gemini" to "Google Gemini", "groq" to "Groq")
    val sel = s.aiProvider
    val selLabel = providers.first { it.first == sel }.second
    val hint = s.apiKeyHints[sel]
    BpCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(BpIcons.Sparkle, Brand.emerald50, Brand.emerald700)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("AI financial adviser", fontWeight = FontWeight.Bold, color = Brand.slate900, fontSize = 15.sp)
                Text("Use a Google Gemini or Groq API key", color = Brand.slate500, fontSize = 12.sp)
            }
            if (s.hasApiKey) Pill("Connected", Brand.emerald50, Brand.emerald700, border = Brand.emerald200)
        }
        Spacer(Modifier.height(12.dp))
        Segmented(
            providers.map { (id, name) -> name + if (id in s.apiKeyHints) " ✓" else "" },
            providers.indexOfFirst { it.first == sel }, { vm.setAiProvider(providers[it].first) }, Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        if (hint == null) {
            OutlinedTextField(
                key, { key = it }, label = { Text("Paste your $selLabel API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            )
            Spacer(Modifier.height(8.dp))
            PrimaryButton(if (s.aiTesting) "Checking…" else "Save & test key", { vm.saveApiKey(key); key = "" },
                Modifier.fillMaxWidth(), enabled = key.isNotBlank() && !s.aiTesting)
            val (url, text) = if (sel == "groq") "https://console.groq.com/keys" to "Get a free key at console.groq.com/keys"
                else "https://aistudio.google.com/apikey" to "Get a free key at aistudio.google.com/apikey"
            TextButton(onClick = {
                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            }) { Text(text, color = Brand.emerald700, fontSize = 12.sp) }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$selLabel key ••••$hint", fontFamily = FontFamily.Monospace, color = Brand.slate700, fontSize = 13.sp,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { vm.testApiKey(sel) }, enabled = !s.aiTesting) {
                    Text(if (s.aiTesting) "Checking…" else "Test", color = Brand.emerald700)
                }
                TextButton(onClick = { vm.removeApiKey(sel) }) { Text("Remove", color = Brand.rose600) }
            }
            val models = s.aiModels[sel].orEmpty()
            Box {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Brand.slate50)
                        .border(1.dp, Brand.slate200, RoundedCornerShape(12.dp))
                        .clickable { if (models.isEmpty()) vm.testApiKey(sel) else modelsOpen = true }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Model", color = Brand.slate500, fontSize = 12.sp, modifier = Modifier.width(56.dp))
                    Text(s.aiModel[sel].orEmpty().ifEmpty { "Auto" }, color = Brand.slate900, fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text("Change", color = Brand.emerald700, fontSize = 12.sp)
                }
                DropdownMenu(expanded = modelsOpen, onDismissRequest = { modelsOpen = false }) {
                    models.forEach { m ->
                        DropdownMenuItem(text = { Text(m) }, onClick = { vm.setAiModel(sel, m); modelsOpen = false })
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "If a model is busy or out of free quota, the adviser automatically tries other models" +
                (if (s.apiKeyHints.size > 1) " and your other key." else ". Add both keys for the best reliability."),
            color = Brand.slate500, fontSize = 11.sp,
        )
        Spacer(Modifier.height(12.dp))
        Text("Adviser language", color = Brand.slate500, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            com.mysuperapp.advisor.AdvisorLanguage.entries.forEach { l ->
                val on = l.code == s.aiLanguage
                Pill(l.label, if (on) Brand.emerald700 else Color.White, if (on) Color.White else Brand.slate600,
                    border = if (on) null else Brand.slate200, modifier = Modifier.clickable { vm.setAiLanguage(l.code) })
            }
        }
        if (sel == "groq" && s.aiLanguage != "en") {
            Text("Tip: Gemini usually writes better Amharic and Afaan Oromoo than Groq's models.",
                color = Brand.amber700, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Share names with the adviser", color = Brand.slate900, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Lets it say who you pay most. Off = only amounts, dates and categories are sent.",
                    color = Brand.slate500, fontSize = 11.sp)
            }
            Switch(
                checked = s.aiShareNames, onCheckedChange = vm::setAiShareNames,
                colors = SwitchDefaults.colors(checkedTrackColor = Brand.emerald600, checkedThumbColor = Color.White,
                    uncheckedTrackColor = Brand.slate200, uncheckedThumbColor = Color.White, uncheckedBorderColor = Brand.slate200),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("Keys are encrypted with this phone's keystore and never included in backups. SMS text itself is never sent.",
            color = Brand.slate400, fontSize = 11.sp)
    }
}
