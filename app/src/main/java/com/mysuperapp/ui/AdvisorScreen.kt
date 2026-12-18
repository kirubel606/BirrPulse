package com.mysuperapp.ui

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mysuperapp.advisor.AdvisorLanguage

@Composable
fun AdvisorTab(s: UiState, vm: AppViewModel, onOpenSettings: () -> Unit) {
    val lang = AdvisorLanguage.of(s.aiLanguage)
    var input by rememberSaveable { mutableStateOf("") }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    val startingReply = s.chatBusy && s.chat.lastOrNull()?.answer != null
    LaunchedEffect(s.chatId, s.chat.lastOrNull(), s.chatBusy, s.chatLoading) {
        if (!s.chatLoading && s.chat.isNotEmpty()) {
            list.scrollToItem(s.chat.size * 2 + if (startingReply) 1 else 0)
        }
    }
    if (showHistory) {
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("Chat history") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(s.chatHistory, key = { it.id }) { chat ->
                        val selected = chat.id == s.chatId
                        Text(
                            chat.title,
                            color = if (selected) Brand.emerald800 else Brand.slate800,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clip(CardShape).clickable {
                                if (!selected) {
                                    input = ""
                                    vm.openChat(chat.id)
                                }
                                showHistory = false
                            }.padding(12.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistory = false }) { Text("Close") } },
        )
    }

    Column(Modifier.fillMaxSize()) {
        val canSwitch = !s.chatBusy && !s.chatLoading
        Row(
            Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(enabled = canSwitch && s.chatHistory.isNotEmpty(), onClick = { showHistory = true }) {
                Text("History")
            }
            TextButton(enabled = canSwitch && (s.chatId != null || input.isNotBlank()), onClick = {
                input = ""
                vm.newChat()
            }) { Text("New chat") }
        }
        Row(
            Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AdvisorLanguage.entries.forEach { l ->
                    val on = l == lang
                    Pill(l.label, if (on) Brand.emerald700 else Color.White, if (on) Color.White else Brand.slate600,
                        border = if (on) null else Brand.slate200, modifier = Modifier.clickable { vm.setAiLanguage(l.code) })
                }
            }
        }

        if (s.chatLoading) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Brand.emerald700)
            }
            return@Column
        }
        if (!s.hasApiKey && s.chat.isEmpty()) {
            NoKeyCard(onOpenSettings)
            return@Column
        }

        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Bubble(lang.greeting, fromUser = false) }
            for (exchange in s.chat) {
                item(key = "question-${exchange.id}") { Bubble(exchange.question, fromUser = true) }
                item(key = "answer-${exchange.id}") {
                    if (exchange.answer != null) {
                        Column {
                            Bubble(exchange.answer, fromUser = false, error = exchange.error, formatted = !exchange.error)
                            exchange.via?.let { Text(it, color = Brand.slate400, fontSize = 10.sp, modifier = Modifier.padding(start = 40.dp, top = 2.dp)) }
                        }
                    } else if (s.chatBusy && exchange.id == s.chat.last().id) {
                        Thinking(s.chatStep ?: "Thinking…")
                    } else {
                        Bubble("Reply interrupted. Send your question again to continue.", fromUser = false, error = true)
                    }
                }
            }
            if (startingReply || (s.chat.isEmpty() && s.chatBusy)) item { Thinking(s.chatStep ?: "Thinking…") }
            if (s.chat.isEmpty() && !s.chatBusy) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                        lang.suggestions.forEach { q ->
                            Text(q, color = Brand.emerald800, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Brand.emerald50)
                                    .border(1.dp, Brand.emerald200, RoundedCornerShape(14.dp))
                                    .clickable { vm.sendChat(q) }.padding(horizontal = 12.dp, vertical = 9.dp))
                        }
                    }
                }
            }
        }

        if (!s.hasApiKey) {
            TextButton(onClick = onOpenSettings, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Add an API key in Settings to reply")
            }
            return@Column
        }
        val providers = when {
            s.apiKeyHints.size > 1 -> "Gemini or Groq"
            "groq" in s.apiKeyHints -> "Groq"
            else -> "Gemini"
        }
        Text(
            "Sends recent chat messages and a financial summary to $providers." +
                if (s.aiShareNames) "" else " Transaction names are hidden in the summary.",
            color = Brand.slate400, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 16.dp),
        )
        Row(
            Modifier.fillMaxWidth().background(Color.White).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Brand.slate50)
                    .border(1.dp, Brand.slate200, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                if (input.isEmpty()) Text(lang.placeholder, color = Brand.slate400, fontSize = 14.sp)
                BasicTextField(input, { input = it }, textStyle = TextStyle(fontSize = 14.sp, color = Brand.slate900),
                    maxLines = 5, modifier = Modifier.fillMaxWidth())
            }
            Spacer(Modifier.width(8.dp))
            val can = input.isNotBlank() && !s.chatBusy
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(if (can) Brand.emerald700 else Brand.slate200)
                    .clickable(enabled = can) {
                        val sent = input
                        vm.sendChat(sent) { if (input == sent) input = "" }
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = Color.White, modifier = Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun NoKeyCard(onOpenSettings: () -> Unit) {
    Column(Modifier.padding(16.dp)) {
        Column(Modifier.fillMaxWidth().clip(CardShape).background(Brand.hero).padding(20.dp)) {
            IconTile(BpIcons.Sparkle, Color.White.copy(alpha = 0.12f), Brand.emerald200)
            Spacer(Modifier.height(12.dp))
            Text("Your personal finance adviser", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "Ask in English, አማርኛ or Afaan Oromoo. The adviser reads your CBE and telebirr history and your goals, " +
                    "then gives practical advice. It runs on Google Gemini or Groq with your own free API key.",
                color = Brand.emerald100, fontSize = 13.sp,
            )
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).clickable(onClick = onOpenSettings)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Add a Gemini or Groq key in Settings", color = Brand.emerald800, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun Bubble(text: String, fromUser: Boolean, error: Boolean = false, formatted: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (fromUser) Arrangement.End else Arrangement.Start) {
        if (!fromUser) {
            Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(Brand.logo), contentAlignment = Alignment.Center) {
                Icon(BpIcons.Pulse, null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(8.dp))
        }
        val shape = RoundedCornerShape(18.dp, 18.dp, if (fromUser) 4.dp else 18.dp, if (fromUser) 18.dp else 4.dp)
        SelectionContainer {
            Box(
                modifier = Modifier.widthIn(max = 300.dp).clip(shape)
                    .background(
                        when {
                            fromUser -> Brand.emerald700
                            error -> Brand.rose50
                            else -> Color.White
                        }
                    )
                    .then(if (fromUser) Modifier else Modifier.border(1.dp, Brand.slate200, shape))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (formatted) AdviserMarkdown(text)
                else Text(
                    text, fontSize = 14.sp, lineHeight = 20.sp,
                    color = when {
                        fromUser -> Color.White
                        error -> Brand.rose600
                        else -> Brand.slate800
                    },
                )
            }
        }
    }
}

@Composable
private fun Thinking(step: String) {
    val t = rememberInfiniteTransition(label = "think")
    val a by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 36.dp)) {
        Box(Modifier.size(8.dp).alpha(a).clip(CircleShape).background(Brand.emerald500))
        Spacer(Modifier.width(8.dp))
        Text(step, color = Brand.slate500, fontSize = 12.sp)
    }
}
