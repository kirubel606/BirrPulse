package com.mysuperapp.ui

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mysuperapp.data.InboxSync
import com.mysuperapp.data.Prefs
import com.mysuperapp.data.SmsStore
import com.mysuperapp.ledger.AccountLedger
import com.mysuperapp.ledger.Entry
import com.mysuperapp.ledger.Ledger
import com.mysuperapp.ledger.AccountResolver
import com.mysuperapp.data.Exporter
import com.mysuperapp.data.Backup
import com.mysuperapp.data.Bill
import com.mysuperapp.data.BillReminders
import com.mysuperapp.data.ChatExchange
import com.mysuperapp.data.ChatStore
import com.mysuperapp.data.ChatSummary
import com.mysuperapp.data.CbeExchangeRates
import com.mysuperapp.data.SmsReceiver
import com.mysuperapp.data.UssdRequest
import com.mysuperapp.data.UssdSession
import com.mysuperapp.data.Goal
import com.mysuperapp.data.Secrets
import com.mysuperapp.advisor.AccountSnapshot
import com.mysuperapp.advisor.AdvisorAgent
import com.mysuperapp.advisor.AdvisorLanguage
import com.mysuperapp.advisor.AdvisorPrompt
import com.mysuperapp.advisor.FinanceTools
import com.mysuperapp.advisor.GeminiBackend
import com.mysuperapp.advisor.GroqBackend
import com.mysuperapp.advisor.LlmBackend
import com.mysuperapp.advisor.LlmException
import android.net.Uri
import com.mysuperapp.ledger.Period
import com.mysuperapp.parser.Accounts
import com.mysuperapp.parser.Bank
import com.mysuperapp.parser.Kind
import com.mysuperapp.parser.ParsedSms
import com.mysuperapp.parser.SmsParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId

data class AccountInfo(
    val key: String,
    val label: String,
    val bank: Bank,
    val messageCount: Int,
    val firstAt: Long,
    val lastAt: Long,
    val latestBalance: BigDecimal?,
    val senders: Set<String>,
    /** Keys the user merged into this account. */
    val mergedFrom: List<String> = emptyList(),
    val primaryCbe: Boolean = false,
)

data class UiState(
    val permissionGranted: Boolean = false,
    val smsSkipped: Boolean = false,
    val loading: Boolean = false,
    val loadedOnce: Boolean = false,
    val setupDone: Boolean = false,
    val editingAccounts: Boolean = false,
    val accounts: List<AccountInfo> = emptyList(),
    val tracked: Set<String> = emptySet(),
    val ledgers: Map<String, AccountLedger> = emptyMap(),
    /** Bank messages with a balance in an unknown wording, plus untrusted senders. */
    val review: List<ParsedSms> = emptyList(),
    /** Bank messages with no balance (ads, notices). */
    val other: List<ParsedSms> = emptyList(),
    /** Not saved: every app start is back on the current year. */
    val period: Period = Period.default(),
    val years: List<Int> = listOf(Period.currentYear()),
    val error: String? = null,
    /** Accounts shown right now (tap a pill/card to isolate). Null = all tracked. Not saved. */
    val scope: Set<String>? = null,
    /** Privacy: hide balances and amounts. */
    val hideBalances: Boolean = false,
    /** When the newest bank SMS arrived. */
    val lastSmsAt: Long? = null,
    val lockEnabled: Boolean = false,
    val lastBackupAt: Long = 0L,
    /** Bank SMS kept in the app's own store (survives deleting them from the SMS app). */
    val storedCount: Int = 0,
    val backupBusy: Boolean = false,
    /** One-off message to show as a toast (backup/restore results). */
    val notice: String? = null,
    val goals: List<Goal> = emptyList(),
    val bills: List<Bill> = emptyList(),
    val openBills: Boolean = false,
    val reviewDecisions: Map<String, String> = emptyMap(),
    val ussdSession: UssdSession? = null,
    val ussdReceipt: ParsedSms? = null,
    // AI adviser
    val chatId: Long? = null,
    val chat: List<ChatExchange> = emptyList(),
    val chatHistory: List<ChatSummary> = emptyList(),
    val chatLoading: Boolean = true,
    val chatBusy: Boolean = false,
    val chatStep: String? = null,
    /** provider -> last 4 chars of its saved key. */
    val apiKeyHints: Map<String, String> = emptyMap(),
    val aiProvider: String = "gemini",
    /** provider -> preferred model. */
    val aiModel: Map<String, String> = emptyMap(),
    /** provider -> usable models, best first. */
    val aiModels: Map<String, List<String>> = emptyMap(),
    val aiLanguage: String = "en",
    val aiShareNames: Boolean = false,
    val aiTesting: Boolean = false,
) {
    val hasApiKey: Boolean get() = apiKeyHints.isNotEmpty()
    /** Tracked accounts that have data, in a stable order (CBE first, then telebirr). */
    val trackedOrdered: List<String>
        get() = accounts.map { it.key }.filter { it in tracked }

    /** Accounts currently in view. */
    val scoped: Set<String>
        get() = scope?.intersect(tracked)?.takeIf { it.isNotEmpty() } ?: tracked

    val scopedEntries: List<Entry>
        get() = entriesFor(scoped)

    fun entriesFor(keys: Set<String>): List<Entry> = keys.flatMap { key ->
        ledgers[key]?.entries.orEmpty().map { entry ->
            val category = reviewDecisions["category:${entry.id}"]
            if (category == null) entry else entry.copy(categoryOverride = category)
        }
    }

    /** Entries that only move money between two accounts in view (not counted as in/out). */
    val separateTransfers: Set<String> by lazy { reviewDecisions.filterValues { it == "separate" }.keys }
    val trackedTransferPairs: List<Ledger.TransferPair> by lazy { Ledger.transferPairs(entriesFor(tracked)) }
    val internalIds: Set<String> by lazy { Ledger.internalIds(scopedEntries, scoped, separateTransfers, trackedTransferPairs) }

    fun entriesIn(period: Period = this.period): List<Entry> =
        scopedEntries.filter { period.contains(it.time) && it.change.signum() != 0 }.sortedByDescending { it.time }

    val scopedBalance: BigDecimal
        get() = scoped.mapNotNull { ledgers[it]?.latestBalance }.fold(BigDecimal.ZERO, BigDecimal::add)
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = SmsStore.get(app)
    private val prefs = Prefs(app)
    private val _state = MutableStateFlow(
        UiState(
            permissionGranted = hasPermission(), smsSkipped = prefs.smsSkipped,
            setupDone = prefs.setupDone, tracked = prefs.trackedAccounts,
            lockEnabled = prefs.lockEnabled, lastBackupAt = prefs.lastBackupAt,
            goals = store.goals(), bills = store.bills(), reviewDecisions = store.reviewDecisions(),
            ussdSession = prefs.ussdSession,
            apiKeyHints = Secrets(app).let { s -> listOf("gemini", "groq").mapNotNull { p -> s.hint(p)?.let { p to it } }.toMap() },
            aiProvider = prefs.aiProvider,
            aiModel = listOf("gemini", "groq").associateWith { prefs.aiModel(it) },
            aiLanguage = prefs.aiLanguage, aiShareNames = prefs.aiShareNames,
        )
    )
    val state: StateFlow<UiState> = _state
    private var loadJob: Job? = null
    private val secrets = Secrets(app)
    private val agent = AdvisorAgent()
    private val chatStore = ChatStore(app)
    private val cbeFeed = CbeExchangeRates(app)
    private val _cbeRates = MutableStateFlow(CbeRatesState())
    internal val cbeRates: StateFlow<CbeRatesState> = _cbeRates

    init {
        loadChat()
        viewModelScope.launch {
            SmsReceiver.updates.collect {
                loadJob?.join()
                if (hasPermission()) refresh()
            }
        }
    }

    internal fun refreshCbeRates() {
        if (_cbeRates.value.loading) return
        _cbeRates.update { it.copy(loading = true, failed = false) }
        viewModelScope.launch {
            try {
                if (_cbeRates.value.sheet == null) {
                    val cached = withContext(Dispatchers.IO) { cbeFeed.cached() }
                    _cbeRates.update { it.copy(sheet = cached) }
                }
                val sheet = withContext(Dispatchers.IO) { cbeFeed.refresh() }
                _cbeRates.value = CbeRatesState(sheet = sheet)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("CbeExchangeRates", "Could not update the public rate sheet", e)
                _cbeRates.update { it.copy(failed = true) }
            } finally {
                _cbeRates.update { it.copy(loading = false) }
            }
        }
    }

    fun requestBills(open: Boolean) = _state.update { it.copy(openBills = open) }

    fun scheduleBills() {
        viewModelScope.launch(Dispatchers.IO) { BillReminders.schedule(getApplication()) }
    }

    fun saveBill(bill: Bill) = changeBills(bill.id) { store.saveBill(bill) }
    fun deleteBill(bill: Bill) = changeBills(bill.id) { store.deleteBill(bill.id) }
    fun payBill(bill: Bill) = changeBills(bill.id) { store.saveBill(bill.markPaid(), previous = bill) }

    private fun changeBills(id: Long, write: () -> Unit) {
        viewModelScope.launch {
            try {
                val bills = withContext(Dispatchers.IO) {
                    val app = getApplication<Application>()
                    write()
                    BillReminders.dismiss(app, id)
                    BillReminders.schedule(app)
                    store.bills()
                }
                _state.update { it.copy(bills = bills) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(notice = "Couldn’t update the bill. Try again.") }
            }
        }
    }

    fun setReviewDecision(id: String, decision: String?) {
        viewModelScope.launch {
            try {
                val decisions = withContext(Dispatchers.IO) {
                    store.setReviewDecision(id, decision)
                    store.reviewDecisions()
                }
                _state.update { it.copy(reviewDecisions = decisions) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(notice = "Couldn’t save the review decision.") }
            }
        }
    }

    fun trackUssd(request: UssdRequest) {
        if (request.action.receiptKind == null) return
        val session = UssdSession(request, System.currentTimeMillis(), store.maxSmsId())
        prefs.ussdSession = session
        _state.update { it.copy(ussdSession = session, ussdReceipt = null) }
    }

    // ---------------------------------------------------------------- goals

    private fun reloadGoals() = _state.update { it.copy(goals = store.goals()) }

    fun saveGoal(g: Goal) { store.saveGoal(g); reloadGoals() }

    fun deleteGoal(id: Long) { store.deleteGoal(id); reloadGoals() }

    /** Cross a goal off (bought / paid), or bring it back. */
    fun toggleGoalDone(g: Goal) = saveGoal(g.copy(doneAt = if (g.done) null else System.currentTimeMillis()))

    // ---------------------------------------------------------------- AI settings

    fun setAiLanguage(code: String) { prefs.aiLanguage = code; _state.update { it.copy(aiLanguage = code) } }
    fun setAiShareNames(on: Boolean) { prefs.aiShareNames = on; _state.update { it.copy(aiShareNames = on) } }

    fun setAiProvider(p: String) {
        prefs.aiProvider = p
        _state.update { it.copy(aiProvider = p) }
    }

    fun setAiModel(provider: String, m: String) {
        prefs.setAiModel(provider, m)
        _state.update { it.copy(aiModel = it.aiModel + (provider to m)) }
    }

    private fun backend(provider: String, key: String): LlmBackend =
        if (provider == "groq") GroqBackend(key, prefs.aiModel(provider)) else GeminiBackend(key, prefs.aiModel(provider))

    fun removeApiKey(provider: String) {
        secrets.setApiKey(provider, null)
        _state.update { it.copy(apiKeyHints = it.apiKeyHints - provider, aiModels = it.aiModels - provider, notice = "API key removed") }
    }

    /** Saves a key (encrypted on this phone); Groq keys start with gsk_, anything else is treated as Gemini. */
    fun saveApiKey(key: String) {
        val k = key.trim()
        if (k.length < 20) { _state.update { it.copy(notice = "That doesn't look like an API key") }; return }
        val provider = if (k.startsWith("gsk_")) "groq" else "gemini"
        secrets.setApiKey(provider, k)
        setAiProvider(provider)
        _state.update { it.copy(apiKeyHints = it.apiKeyHints + (provider to (secrets.hint(provider) ?: ""))) }
        testApiKey(provider)
    }

    /** Checks the key by listing its models, and picks the best one for chat. */
    fun testApiKey(provider: String) {
        val key = secrets.apiKey(provider) ?: return
        _state.update { it.copy(aiTesting = true) }
        viewModelScope.launch {
            val msg = try {
                val b = backend(provider, key)
                val ranked = withContext(Dispatchers.IO) { b.rank(b.listModels()) }
                if (ranked.isEmpty()) throw LlmException("No chat models available for this key.", 404)
                val current = prefs.aiModel(provider)
                val model = current.takeIf { it in ranked } ?: ranked.first()
                setAiModel(provider, model)
                _state.update { it.copy(aiModels = it.aiModels + (provider to ranked)) }
                "${b.label} key works · using $model"
            } catch (e: LlmException) {
                if (e.badKey) {
                    secrets.setApiKey(provider, null)
                    _state.update { it.copy(apiKeyHints = it.apiKeyHints - provider) }
                }
                e.message ?: "Key check failed"
            }
            _state.update { it.copy(aiTesting = false, notice = msg) }
        }
    }

    // ---------------------------------------------------------------- adviser chat

    fun newChat() {
        if (_state.value.chatBusy || _state.value.chatLoading) return
        _state.update { it.copy(chatId = null, chat = emptyList()) }
    }

    fun openChat(id: Long) {
        if (_state.value.chatBusy || _state.value.chatLoading || _state.value.chatId == id) return
        loadChat(id)
    }

    private fun loadChat(id: Long? = null) {
        _state.update { it.copy(chatLoading = true) }
        viewModelScope.launch {
            try {
                val (history, chatId, exchanges) = withContext(Dispatchers.IO) {
                    if (id != null) chatStore.markOpened(id)
                    val history = chatStore.chats()
                    val chatId = id ?: history.firstOrNull()?.id
                    Triple(history, chatId, chatId?.let(chatStore::exchanges).orEmpty())
                }
                _state.update { it.copy(chatHistory = history, chatId = chatId, chat = exchanges) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(notice = "Couldn't open saved Adviser chats") }
            } finally {
                _state.update { it.copy(chatLoading = false) }
            }
        }
    }

    fun sendChat(text: String, onSaved: () -> Unit = {}) {
        val q = text.trim()
        val s0 = _state.value
        if (q.isEmpty() || s0.chatBusy || s0.chatLoading) return
        val providers = listOf(prefs.aiProvider, if (prefs.aiProvider == "groq") "gemini" else "groq")
            .mapNotNull { p -> secrets.apiKey(p)?.let { p to it } }
        if (providers.isEmpty()) {
            _state.update { it.copy(notice = "Add a Gemini or Groq API key in Settings first") }
            return
        }
        _state.update { it.copy(chatBusy = true, chatStep = "Thinking…") }
        viewModelScope.launch {
            try {
                val (chatId, exchange) = withContext(Dispatchers.IO) { chatStore.addQuestion(s0.chatId, q) }
                _state.update {
                    val summary = it.chatHistory.firstOrNull { chat -> chat.id == chatId }
                        ?: ChatSummary(chatId, q.lineSequence().first().take(120))
                    it.copy(chatId = chatId, chat = s0.chat + exchange,
                        chatHistory = listOf(summary) + it.chatHistory.filter { chat -> chat.id != chatId })
                }
                onSaved()
                val answered = try {
                    withContext(Dispatchers.IO) {
                        val s = _state.value
                        val tools = financeTools(s)
                        val system = AdvisorPrompt.system(AdvisorLanguage.of(s.aiLanguage), tools.contextSummary())
                        val attempts = providers.flatMap { (p, key) ->
                            val b = backend(p, key)
                            val known = s.aiModels[p] ?: runCatching { b.rank(b.listModels()) }.getOrDefault(emptyList())
                                .also { list -> if (list.isNotEmpty()) _state.update { st -> st.copy(aiModels = st.aiModels + (p to list)) } }
                            val preferred = prefs.aiModel(p).ifEmpty { known.firstOrNull().orEmpty() }
                            (listOf(preferred) + known).filter { it.isNotEmpty() }.distinct().take(3).map { b to it }
                        }
                        if (attempts.isEmpty()) throw LlmException("No AI model available. Test your key in Settings.")
                        agent.ask(attempts, q, system, tools, s0.chat.mapNotNull(ChatExchange::completedTurn)) { label ->
                            _state.update { it.copy(chatStep = label) }
                        }
                    }.let { exchange.copy(answer = it.text, via = it.via) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    exchange.copy(answer = e.message ?: "Something went wrong", error = true)
                }
                val saved = try {
                    withContext(Dispatchers.IO) { chatStore.saveAnswer(answered) }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                _state.update {
                    it.copy(chat = s0.chat + answered, chatBusy = false, chatStep = null,
                        notice = if (saved) it.notice else "Couldn't save the Adviser reply")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(notice = "Couldn't save your Adviser message") }
            } finally {
                _state.update { it.copy(chatBusy = false, chatStep = null) }
            }
        }
    }
    /** The adviser sees every tracked account (not just the ones isolated on screen). */
    private fun financeTools(s: UiState): FinanceTools {
        val entries = s.entriesFor(s.tracked)
        val snapshots = s.trackedOrdered.map { k ->
            AccountSnapshot(k, Accounts.label(k), s.ledgers[k]?.latestBalance, s.ledgers[k]?.latestBalanceAt)
        }
        return FinanceTools(
            entries, Ledger.internalIds(entries, s.tracked, s.separateTransfers, s.trackedTransferPairs),
            snapshots, store.goals(), s.aiShareNames,
            onAddGoal = { title, amount, deadline, note ->
                val g = Goal(title = title, amount = amount, deadline = deadline, note = note)
                store.saveGoal(g)
                reloadGoals()
                g
            },
        )
    }

    fun setLockEnabled(on: Boolean) {
        prefs.lockEnabled = on
        _state.update { it.copy(lockEnabled = on) }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }

    /** Writes an encrypted backup of every stored bank SMS + settings to [uri] (e.g. a Google Drive file). */
    fun backupTo(uri: Uri, password: CharArray) {
        _state.update { it.copy(backupBusy = true) }
        viewModelScope.launch {
            val msg = try {
                val n = withContext(Dispatchers.IO) {
                    val messages = store.all().map { Backup.Message(it.sender, it.body, it.receivedAt) }
                    val payload = Backup.Payload(
                        System.currentTimeMillis(), messages, prefs.trackedAccounts, prefs.accountAliases, prefs.setupDone, store.goals(),
                    )
                    val bytes = Backup.encrypt(payload, password)
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                    messages.size
                }
                val now = System.currentTimeMillis()
                prefs.lastBackupAt = now
                _state.update { it.copy(lastBackupAt = now) }
                "Backup saved: $n bank SMS, encrypted"
            } catch (e: Exception) {
                "Backup failed: ${e.message ?: e}"
            } finally {
                password.fill(' ')
            }
            _state.update { it.copy(backupBusy = false, notice = msg) }
        }
    }

    /** Merges a backup file into the store (nothing is deleted; duplicates are skipped). */
    fun restoreFrom(uri: Uri, password: CharArray) {
        _state.update { it.copy(backupBusy = true) }
        viewModelScope.launch {
            val msg = try {
                val (added, total) = withContext(Dispatchers.IO) {
                    val bytes = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    val p = Backup.decrypt(bytes, password)
                    val added = store.insert(p.messages.map { SmsStore.Row(null, it.sender, it.body, it.receivedAt) })
                    prefs.accountAliases = p.aliases + prefs.accountAliases
                    store.mergeGoals(p.goals)
                    if (p.setupDone && !prefs.setupDone) {
                        prefs.trackedAccounts = p.tracked
                        prefs.setupDone = true
                    } else if (p.tracked.isNotEmpty()) {
                        prefs.trackedAccounts = prefs.trackedAccounts + p.tracked
                    }
                    added to p.messages.size
                }
                _state.update { it.copy(tracked = prefs.trackedAccounts, setupDone = prefs.setupDone, goals = store.goals()) }
                refresh(force = true)
                "Restored $added new of $total bank SMS"
            } catch (e: Backup.WrongPassword) {
                e.message!!
            } catch (e: Backup.NotABackup) {
                e.message!!
            } catch (e: Exception) {
                "Restore failed: ${e.message ?: e}"
            } finally {
                password.fill(' ')
            }
            _state.update { it.copy(backupBusy = false, notice = msg) }
        }
    }

    private fun hasPermission() =
        ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun onResume() {
        val granted = hasPermission()
        _state.update { it.copy(permissionGranted = granted) }
        if (granted) refresh()
        scheduleBills()
    }

    fun onPermissionResult() = onResume()

    fun skipSms() {
        prefs.smsSkipped = true
        _state.update { it.copy(smsSkipped = true) }
    }

    fun setPeriod(p: Period) = _state.update { it.copy(period = p) }

    fun editAccounts() = _state.update { it.copy(editingAccounts = true) }

    fun toggleHideBalances() = _state.update { it.copy(hideBalances = !it.hideBalances) }

    /** Add/remove an account from the current view (at least one stays). */
    fun toggleScope(key: String) = _state.update { s ->
        val cur = s.scoped
        val next = if (key in cur) cur - key else cur + key
        s.copy(scope = if (next.isEmpty() || next == s.tracked) null else next)
    }

    /** Show only this account; tapping it again shows all. */
    fun isolate(key: String) = _state.update { s ->
        s.copy(scope = if (s.scope == setOf(key)) null else setOf(key))
    }

    fun scopeAll() = _state.update { it.copy(scope = null) }

    /** Accounts tab switch: include/exclude an account from tracking (saved). */
    fun setTracked(key: String, on: Boolean) {
        val next = if (on) prefs.trackedAccounts + key else prefs.trackedAccounts - key
        if (next.isEmpty()) return
        prefs.trackedAccounts = next
        _state.update { it.copy(tracked = next, scope = it.scope?.let { sc -> if (on) sc else sc - key }) }
    }

    fun cancelEdit() = _state.update { it.copy(editingAccounts = false) }

    /** "These two are the same account": fold [from] into [into] and recompute. */
    fun mergeAccounts(from: String, into: String) {
        if (from == into) return
        prefs.accountAliases = prefs.accountAliases + (from to into)
        val tracked = prefs.trackedAccounts - from + into
        if (prefs.setupDone) prefs.trackedAccounts = tracked
        _state.update { it.copy(tracked = if (it.setupDone) tracked else it.tracked - from + into) }
        refresh(force = true)
    }

    fun unmerge(from: String) {
        prefs.accountAliases = prefs.accountAliases - from
        refresh(force = true)
    }

    /** Builds the Review-page export, saves it to Downloads and opens the share sheet. */
    fun export(context: android.content.Context): String {
        val s = _state.value
        return Exporter.saveAndShare(context, Exporter.buildText(s.review, s.other))
    }

    fun saveTracked(keys: Set<String>) {
        prefs.trackedAccounts = keys
        prefs.setupDone = true
        _state.update { it.copy(tracked = keys, setupDone = true, editingAccounts = false) }
    }

    fun refresh(full: Boolean = false, force: Boolean = false) {
        if (loadJob?.isActive == true) {
            if (!force) return
            loadJob?.cancel()
        }
        loadJob = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val result = withContext(Dispatchers.IO) { load(full) }
                val session = _state.value.ussdSession
                val receipt = if (result.ussdSession == session) result.ussdReceipt else null
                val expired = session != null && System.currentTimeMillis() > session.expiresAt
                if (receipt != null || expired) prefs.ussdSession = null
                _state.update { s ->
                    // On first setup, tick every discovered account; the user unticks what they don't want.
                    val found = result.accounts.map { it.key }.toSet()
                    var tracked = if (s.setupDone) s.tracked.mapTo(mutableSetOf()) {
                        result.mergedKeys[it] ?: it
                    } else found
                    // Drop accounts that no longer exist (e.g. wrongly detected by an older version).
                    if (s.setupDone && found.isNotEmpty()) {
                        val cleaned = tracked.intersect(found)
                        tracked = cleaned.ifEmpty { found }
                        if (tracked != s.tracked) prefs.trackedAccounts = tracked
                    }
                    s.copy(
                        loading = false, loadedOnce = true,
                        accounts = result.accounts, ledgers = result.ledgers,
                        review = result.review, other = result.other, years = result.years,
                        tracked = tracked,
                        scope = s.scope?.mapTo(mutableSetOf()) { result.mergedKeys[it] ?: it },
                        lastSmsAt = result.lastSmsAt, storedCount = result.storedCount,
                        ussdSession = if (receipt != null || expired) null else s.ussdSession,
                        ussdReceipt = receipt ?: s.ussdReceipt,
                        notice = when {
                            receipt != null -> "Matching telebirr receipt recorded"
                            expired -> "No matching receipt found. Check telebirr before retrying."
                            else -> s.notice
                        },
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, loadedOnce = true, error = e.message ?: e.toString()) }
            }
        }
    }

    private class Loaded(
        val accounts: List<AccountInfo>,
        val ledgers: Map<String, AccountLedger>,
        val review: List<ParsedSms>,
        val other: List<ParsedSms>,
        val years: List<Int>,
        val lastSmsAt: Long?,
        val storedCount: Int,
        val mergedKeys: Map<String, String>,
        val ussdSession: UssdSession?,
        val ussdReceipt: ParsedSms?,
    )

    private fun load(full: Boolean): Loaded {
        // First start of this install with data already present = restored by Android's Google backup
        // (or an upgrade). Inbox ids from another phone mean nothing here, so re-link by content.
        val marker = java.io.File(getApplication<Application>().noBackupFilesDir, "install.marker")
        var fullSync = full
        if (!marker.exists()) {
            if (store.count() > 0) store.detachInboxIds()
            marker.writeText(System.currentTimeMillis().toString())
            fullSync = true
        }
        InboxSync.sync(getApplication(), store, fullSync)
        val aliases = prefs.accountAliases
        val inbox = AccountResolver.resolveInbox(store.all().flatMap { SmsParser.parseAll(it) }, aliases)
        val parsed = inbox.messages
        val ledgers = Ledger.build(parsed)
        val accounts = parsed
            .filter { it.accountKey != null && it.kind != Kind.OTHER }
            .groupBy { it.accountKey!! }
            .map { (key, msgs) ->
                AccountInfo(
                    key = key, label = Accounts.label(key), bank = msgs.first().bank,
                    messageCount = msgs.size,
                    firstAt = msgs.minOf { it.occurredAt }, lastAt = msgs.maxOf { it.occurredAt },
                    latestBalance = ledgers[key]?.latestBalance,
                    senders = msgs.map { it.sms.sender }.toSortedSet(),
                    mergedFrom = aliases.filterValues { it == key }.keys.sorted(),
                    primaryCbe = key == inbox.primaryCbe,
                )
            }
            .sortedWith(compareByDescending<AccountInfo> { it.primaryCbe }.thenByDescending { it.lastAt })
        val review = parsed
            .filter { it.kind == Kind.UNRECOGNIZED || it.kind == Kind.UNTRUSTED_SENDER }
            .sortedByDescending { it.occurredAt }
        val other = parsed.filter { it.kind == Kind.OTHER }.sortedByDescending { it.occurredAt }
        val zone = ZoneId.systemDefault()
        val years = (ledgers.values.flatMap { l -> l.entries.map { Instant.ofEpochMilli(it.time).atZone(zone).year } } +
            Period.currentYear()).distinct().sortedDescending()
        val lastSmsAt = accounts.maxOfOrNull { it.lastAt }
        val session = prefs.ussdSession
        val receipt = session?.receipt(ledgers.values.flatMap { it.entries.mapNotNull(Entry::sms) })
        return Loaded(accounts, ledgers, review, other, years, lastSmsAt, store.count(), inbox.mergedKeys, session, receipt)
    }
}
