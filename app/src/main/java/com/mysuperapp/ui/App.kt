@file:OptIn(ExperimentalMaterial3Api::class)

package com.mysuperapp.ui

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun App(vm: AppViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.onPermissionResult()
    }
    val requestSms = { launcher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)) }
    when {
        !s.permissionGranted && !s.smsSkipped -> PermissionScreen(requestSms, vm::skipSms)
        !s.permissionGranted -> HomeScreen(s, vm, requestSms)
        !s.loadedOnce -> CenteredMessage("Parsing your CBE and telebirr SMS on this phone…", progress = true)
        !s.setupDone || s.editingAccounts -> AccountPickerScreen(
            s = s,
            onSave = vm::saveTracked,
            onCancel = if (s.setupDone) vm::cancelEdit else null,
            onRescan = { vm.refresh(full = true) },
            onMerge = vm::mergeAccounts,
            onUnmerge = vm::unmerge,
        )
        else -> HomeScreen(s, vm, requestSms)
    }
}

// ---------------------------------------------------------------- brand bits

@Composable
fun BrandLogo(size: Dp = 40.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(Brand.logo),
        contentAlignment = Alignment.Center,
    ) { Icon(BpIcons.Pulse, "BirrPulse", tint = Color.White, modifier = Modifier.size(size * 0.55f)) }
}

@Composable
private fun SyncPill(loading: Boolean) {
    val t = rememberInfiniteTransition(label = "sync")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "dot")
    Pill(
        if (loading) "Syncing" else "SMS Sync",
        bg = Brand.emerald50, fg = Brand.emerald700, border = Brand.emerald200,
        leading = { Box(Modifier.size(6.dp).alpha(a).clip(CircleShape).background(Brand.emerald500)) },
    )
}

@Composable
private fun PermissionScreen(onAllow: () -> Unit, onSkip: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Brand.slate50).statusBarsPadding().padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandLogo(72.dp)
        Spacer(Modifier.height(20.dp))
        Text("BirrPulse", style = MaterialTheme.typography.headlineMedium, color = Brand.slate900)
        Text("Your CBE & telebirr money, from SMS", color = Brand.slate500, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(28.dp))
        BpCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(BpIcons.Shield, Brand.emerald50, Brand.emerald700)
                Spacer(Modifier.width(12.dp))
                Text(
                    "BirrPulse reads SMS from CBE and telebirr (127) only. Parsing is 100% on this phone. " +
                        "Only if you use the optional AI adviser is a summary sent to Google Gemini, with your own key.",
                    style = MaterialTheme.typography.bodySmall, color = Brand.slate600,
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        PrimaryButton("Allow SMS access", onAllow, Modifier.fillMaxWidth())
        TextButton(onClick = onSkip) { Text("Use Bills and USSD without SMS") }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Brand.emerald700, contentColor = Color.White),
    ) { Text(text, fontWeight = FontWeight.Bold) }
}

@Composable
fun CenteredMessage(text: String, progress: Boolean = false) {
    Box(Modifier.fillMaxSize().background(Brand.slate50), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(28.dp)) {
            BrandLogo(56.dp)
            Spacer(Modifier.height(16.dp))
            if (progress) CircularProgressIndicator(color = Brand.emerald600, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(12.dp))
            Text(text, textAlign = TextAlign.Center, color = Brand.slate600)
        }
    }
}

// ---------------------------------------------------------------- first-run account picker

@Composable
private fun AccountPickerScreen(
    s: UiState,
    onSave: (Set<String>) -> Unit,
    onCancel: (() -> Unit)?,
    onRescan: () -> Unit,
    onMerge: (String, String) -> Unit,
    onUnmerge: (String) -> Unit,
) {
    var selected by remember(s.accounts, s.tracked) { mutableStateOf(s.tracked.intersect(s.accounts.map { it.key }.toSet()).ifEmpty { s.tracked }) }
    Scaffold(
        containerColor = Brand.slate50,
        bottomBar = {
            Box(Modifier.background(Color.White).navigationBarsPadding().padding(16.dp)) {
                PrimaryButton(
                    if (s.accounts.isEmpty() && !s.loading) "Continue without accounts"
                    else "Track ${selected.size} account${if (selected.size == 1) "" else "s"}",
                    { onSave(selected) }, Modifier.fillMaxWidth(), enabled = selected.isNotEmpty() || (s.accounts.isEmpty() && !s.loading),
                )
            }
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = ContentPad,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
                    BrandLogo()
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (onCancel == null) "Choose accounts" else "Tracked accounts",
                            style = MaterialTheme.typography.titleLarge, color = Brand.slate900)
                        Text("Found in your SMS history", style = MaterialTheme.typography.bodySmall, color = Brand.slate500)
                    }
                    if (onCancel != null) TextButton(onClick = onCancel) { Text("Cancel", color = Brand.emerald700) }
                }
                Text(
                    "Tick the accounts you want in your totals. If one account shows up twice, use “Same account as…”.",
                    style = MaterialTheme.typography.bodyMedium, color = Brand.slate600,
                )
                if (s.loadedOnce) SmsCoverage(s)
                if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Brand.emerald600)
            }
            if (s.accounts.isEmpty()) {
                item {
                    Text("No CBE or telebirr transaction SMS found yet.", color = Brand.slate600,
                        modifier = Modifier.padding(vertical = 24.dp))
                    TextButton(onClick = onRescan) { Text("Scan inbox again", color = Brand.emerald700) }
                }
            }
            items(s.accounts, key = { it.key }) { a ->
                val checked = a.key in selected
                AccountManageCard(
                    a = a, all = s.accounts, on = checked, hide = false,
                    onToggle = { selected = if (checked) selected - a.key else selected + a.key },
                    onMerge = onMerge, onUnmerge = onUnmerge,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- home shell

private data class NavTab(val label: String, val icon: ImageVector)

internal enum class FinanceTool(val title: String, val shortcut: String) {
    BILLS("Bills and reminders", "Bills"),
    REVIEW("Transaction review", "Review"),
    USSD("Smart USSD", "USSD"),
}

private val tabs = listOf(
    NavTab("Overview", Icons.Filled.Home),
    NavTab("Analytics", BpIcons.Chart),
    NavTab("Goals", BpIcons.Flag),
    NavTab("Adviser", BpIcons.Sparkle),
    NavTab("Settings", Icons.Filled.Settings),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeScreen(s: UiState, vm: AppViewModel, requestSms: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var tool by rememberSaveable { mutableStateOf<FinanceTool?>(null) }
    val adviserOpen = tab == 3
    val ctx = LocalContext.current
    val reviewCount = s.review.count { it.accountKey == null || it.accountKey in s.tracked }
    LaunchedEffect(s.notice) {
        s.notice?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show(); vm.clearNotice() }
    }
    LaunchedEffect(s.openBills) {
        if (s.openBills) {
            tool = FinanceTool.BILLS
            vm.requestBills(false)
        }
    }
    BackHandler(enabled = tool != null) { tool = null }
    Scaffold(
        containerColor = Brand.slate50,
        contentWindowInsets = if (adviserOpen || tool != null) WindowInsets.safeDrawing else ScaffoldDefaults.contentWindowInsets,
        topBar = {
            val destination = tool
            if (destination == null) Header(s, vm, showScope = tab <= 1)
            else Row(Modifier.fillMaxWidth().background(Color.White).statusBarsPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { tool = null }) { Text("Back") }
                Text(destination.title, style = MaterialTheme.typography.titleLarge, color = Brand.slate900)
            }
        },
        bottomBar = {
            if (tool != null || (adviserOpen && WindowInsets.isImeVisible)) return@Scaffold
            Column {
                HorizontalDivider(color = Brand.slate200)
                NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                    tabs.forEachIndexed { i, t ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = {
                                if (i == 4 && reviewCount > 0) {
                                    BadgedBox(badge = { Badge(containerColor = Brand.rose600) { Text("$reviewCount") } }) {
                                        Icon(t.icon, null)
                                    }
                                } else Icon(t.icon, null)
                            },
                            label = { Text(t.label, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Brand.emerald700,
                                selectedTextColor = Brand.emerald700,
                                indicatorColor = Brand.emerald50,
                                unselectedIconColor = Brand.slate400,
                                unselectedTextColor = Brand.slate400,
                            ),
                        )
                    }
                }
            }
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
            if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Brand.emerald500, trackColor = Brand.emerald50)
            s.error?.let {
                Text("Error: $it", color = Brand.rose600, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            when (tool) {
                FinanceTool.BILLS -> BillsScreen(s, vm)
                FinanceTool.REVIEW -> TransactionReview(s, vm)
                FinanceTool.USSD -> UssdScreen(s, vm)
                null -> when (tab) {
                    0 -> OverviewTab(s, vm, onTool = { tool = it }, requestSms = requestSms)
                    1 -> AnalyticsTab(s, vm)
                    2 -> GoalsTab(s, vm, onAsk = { q -> tab = 3; vm.sendChat(q) })
                    3 -> AdvisorTab(s, vm, onOpenSettings = { tab = 4 })
                    else -> SettingsTab(s, vm, onReview = { tool = FinanceTool.REVIEW }, onExport = {
                        val where = runCatching { vm.export(ctx) }.getOrElse { "failed: ${it.message}" }
                        Toast.makeText(ctx, "Export saved: $where", Toast.LENGTH_LONG).show()
                    })
                }
            }
        }
    }
}

@Composable
private fun Header(s: UiState, vm: AppViewModel, showScope: Boolean) {
    Column(Modifier.background(Color.White).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            BrandLogo()
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("BirrPulse", style = MaterialTheme.typography.titleLarge, color = Brand.slate900)
                    Spacer(Modifier.width(8.dp))
                    SyncPill(s.loading)
                }
                Text(if (s.permissionGranted) "Monitoring 2 SMS sender IDs · CBE, 127" else "SMS is disconnected",
                    fontSize = 11.sp, color = Brand.slate500)
            }
            HeaderButton(if (s.hideBalances) BpIcons.EyeOff else BpIcons.Eye,
                if (s.hideBalances) "Show balances" else "Hide balances", vm::toggleHideBalances)
            if (s.permissionGranted) HeaderButton(Icons.Filled.Refresh, "Parse SMS") { vm.refresh() }
        }
        if (showScope && s.trackedOrdered.size > 1) ScopeStrip(s, vm)
        HorizontalDivider(color = Brand.slate200)
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, desc: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(horizontal = 4.dp).size(40.dp).clip(RoundedCornerShape(12.dp))
            .border(1.dp, Brand.slate200, RoundedCornerShape(12.dp)).background(Color.White).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Brand.slate600, modifier = Modifier.size(20.dp)) }
}

/** Account scope pills: tap to include/exclude an account from what's shown. */
@Composable
private fun ScopeStrip(s: UiState, vm: AppViewModel) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val all = s.scope == null
        Pill(
            "All accounts",
            bg = if (all) Brand.slate900 else Color.White, fg = if (all) Color.White else Brand.slate600,
            border = if (all) null else Brand.slate200,
            modifier = Modifier.clickable { vm.scopeAll() },
        )
        s.trackedOrdered.forEach { key ->
            val on = key in s.scoped && !all
            Pill(
                Brand.shortName(key) + if (key.startsWith("CBE:")) " " + Brand.mask(key).takeLast(4) else "",
                bg = if (on) Brand.emerald50 else Color.White,
                fg = if (on) Brand.emerald800 else Brand.slate600,
                border = if (on) Brand.emerald300 else Brand.slate200,
                leading = { Box(Modifier.size(8.dp).clip(CircleShape).background(Brand.accountAccent(key))) },
                modifier = Modifier.clickable { if (all) vm.isolate(key) else vm.toggleScope(key) },
            )
        }
        Text("Tap to isolate", fontSize = 10.sp, color = Brand.slate400)
    }
}
