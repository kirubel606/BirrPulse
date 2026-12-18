package com.mysuperapp.parser

import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Parses CBE and telebirr SMS. Formats were taken from a real inbox (Dec 2024 – Dec 2026).
 *
 * Rules that keep it accurate:
 *  - only official senders count: "CBE" for CBE, "127" for telebirr. Other short codes that
 *    mention telebirr (994/251994 airtime balance, ads) are ignored, so an airtime balance is
 *    never mistaken for the wallet balance;
 *  - one strict pattern per known wording; telebirr messages can carry several balances (wallet,
 *    saving, Sinq saving, bonus), each is assigned to its own account;
 *  - a bank message that matches no pattern is kept as [Kind.UNRECOGNIZED]; its balance is still
 *    read, so the amount comes from the balance change;
 *  - bank-looking messages from phone numbers are never trusted.
 *
 * To support a new wording: add a Regex + branch below, a [Kind], and a test in SmsParserTest.
 */
object SmsParser {
    private const val NUM = """([\d,]+(?:\.\d+)?)"""
    private const val CUR = """(?:ETB|Birr|Br\.?|ብር)"""
    private const val AMT = """$CUR\s*$NUM"""
    private const val TB_PHONE = """\+?[\d*](?:[\d* -]*[\d*])?"""
    private const val MASKED_ACCT = """\d+\*+\d{3,}"""
    private const val ACCT = """(?<![\d*])(?:$MASKED_ACCT|\d{13})(?![\d*])"""
    private const val ACCOUNT_LABEL = """(?:CBE\s+)?account\b\s*(?:(?:no\.?|number)\s*)?[:#]?\s*"""
    private const val DATE =
        """(\d{2}/\d{2}/\d{4} \d{2}:\d{2}:\d{2}|\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}|\d{2}/\d{2}/\d{2} \d{2}:\d{2})"""
    private val IC = RegexOption.IGNORE_CASE
    private val WS = Regex("""\s+""")
    private val DATE_RX = Regex(DATE)
    private val DATE_FORMATS = listOf("dd/MM/yyyy HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "dd/MM/yy HH:mm")
        .map { DateTimeFormatter.ofPattern(it) }

    /** Who may send transaction SMS for each bank (lower case). */
    private val OFFICIAL_SENDERS = mapOf(Bank.CBE to setOf("cbe"), Bank.TELEBIRR to setOf("127"))

    // ---- balance (generic, used for CBE and unknown wordings) ----
    private val BALANCE_PATTERNS = listOf(
        Regex("""\bbal(?:ance)?\b\.?\s*(?:is|was|of|=|:)?\s*:?\s*(?:now\s+)?$CUR\s*$NUM""", IC),
        Regex("""\bbal(?:ance)?\b\.?\s*(?:is|was|of|=|:)?\s*:?\s*(?:now\s+)?$NUM\s*$CUR""", IC),
        Regex("""\bcurrent balance is\s+$NUM""", IC), // CBE sometimes omits "ETB"
    )
    private val NOT_CURRENT_BALANCE = Regex("""(previous|opening|old|prior|before|minimum)\s*(account\s*)?$""", IC)

    // ---- CBE ----
    private val CBE_DEBIT = Regex("""your $ACCOUNT_LABEL($ACCT) has been debited with $AMT""", IC)
    private val CBE_CREDIT = Regex("""your $ACCOUNT_LABEL($ACCT) has been credited with $AMT""", IC)
    private val CBE_TRANSFER = Regex(
        """You have successfully transferred $AMT from (?:your )?$ACCOUNT_LABEL($ACCT) to $ACCOUNT_LABEL($ACCT) \(([^)]+)\)""", IC
    )
    private val CBE_TRANSFER_TO = Regex(
        """You have transf?err?ed $AMT to (.+?) on (\d{2}/\d{2}/\d{4}) at (\d{2}:\d{2}:\d{2}) from your $ACCOUNT_LABEL($ACCT)""", IC
    )
    private val CBE_DEBIT_TXN = Regex("""A debit transaction of $AMT\.?\s*has occurred on your $ACCOUNT_LABEL($ACCT)""", IC)
    private val CBE_RECEIVED = Regex("""You have received $AMT from $ACCOUNT_LABEL($ACCT) \((.+?)\) to your $ACCOUNT_LABEL($ACCT)""", IC)
    private val CBE_LOAN = Regex("""your loan of $AMT has been disbursed to your $ACCOUNT_LABEL($ACCT)""", IC)
    private val CBE_SERVICE = Regex("""(?:Service charge|S\.charge) of\s+$AMT""", IC)
    private val CBE_VAT = Regex("""VAT\s*\(\d+%\) of\s+$AMT""", IC)
    private val CBE_DISASTER = Regex("""Disaster (?:Recovery|Fund)\s*\(\d+%\) of\s+(?:ETB\s*)?$NUM""", IC)
    private val CBE_TOTAL = Regex("""with (?:a )?total of\s+$AMT""", IC)
    private val CBE_FT_REF = Regex("""[?&]id=(FT[A-Z0-9]{10})""")
    private val CBE_RECEIPT_REF = Regex("""mbreciept\.cbe\.com\.et/(v2-[A-Za-z0-9]+)""")
    private val CBE_ACCOUNT_MENTION = Regex("""\b(your\s+)?$ACCOUNT_LABEL($ACCT)""", IC)
    private val CBE_TRANSFER_ROLE = Regex("""\b(from|to|into)\s+(?:your\s+)?(?:$ACCOUNT_LABEL)?($ACCT)""", IC)
    private val CBE_MASKED_MENTION = Regex("""(?<![\d*])$MASKED_ACCT(?![\d*])""")
    private val CBE_TRANSFER_DIRECTION = Regex(
        """(?:\byou\s+(?:have\s+)?(?:successfully\s+)?|^)(received|sent|transf?err?ed)\b""", IC,
    )
    private val URL = Regex("""https?://\S+""", IC)
    private val CBE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")

    // ---- telebirr ----
    private val TB_LABELED_BALANCE = Regex("""([A-Za-z\- ]{0,40}?)\bbalance\s*(?:is|:)?\s*:?\s*ETB\s*$NUM""", IC)
    private val TB_INFO_ONLY = Regex(
        """credit request with|bonus account balance|ETB\s*[\d,.]+\s+airtime from|secret code is|unsuccessful|is cancelled""", IC
    )
    private val TB_SAVING_WITHDRAW = Regex("""You have successfully withdraw $AMT from your (sinq )?saving account""", IC)
    private val TB_SAVING_DEPOSIT = Regex(
        """You have successfully deposited $AMT (?:from your telebirr account )?to your (Sinq )?saving account""", IC
    )
    private val TB_FROM_BANK = Regex("""You have received $AMT by transaction number \w+ on $DATE from (.+?) to your telebirr Account""", IC)
    private val TB_RECEIVED = Regex("""You have received $AMT from (.+?)\s*\(\s*([\d*]+)\s*\)[^.]*?\bon $DATE""", IC)
    private val TB_TO_BANK = Regex(
        """You have transferred $AMT successfully from your telebirr account \d+ to (.+?) account number (\d+)""", IC
    )
    private val TB_TRANSFER = Regex("""You have transferred $AMT to (.+?)\s*\(\s*($TB_PHONE)\s*\)\s*(?:on|at) $DATE""", IC)
    private val TB_TRANSFER_NUMBER = Regex("""You have transferred $AMT to ($TB_PHONE) (?:on|at) $DATE""", IC)
    private val TB_PACKAGE = Regex("""You have paid $AMT for package\s*(.*?)\s*purchase made for (\d+)""", IC)
    private val TB_AIRTIME = Regex("""You have recharged $AMT airtime for (\d+)""", IC)
    private val TB_EDUCATION = Regex("""You have paid $AMT for education payment to \d+ - (.+?) on $DATE""", IC)
    private val TB_LOAN_FUND = Regex("""You have paid $AMT for (.+?) fund \(""", IC)
    private val TB_MERCHANT = Regex("""You have paid $AMT for (.+?) from (\d+) - (.+?) on $DATE""", IC)
    private val TB_BILL_FOR = Regex("""You have paid $AMT to pay bill for (\d+)""", IC)
    private val TB_BILL_TO = Regex("""You have paid $AMT to (.+?)\s*(?:,\s*Bill reference number|with Payment number)\s*([\w-]+)""", IC)
    private val TB_PAID_ANY = Regex("""You have paid $AMT (?:for|to) (.+?) on $DATE""", IC)
    private val TB_ATM = Regex(
        """request to withdraw $AMT from your telebirr account \d+ via secret code \d+ on $DATE using (.+?) with transaction number""", IC
    )
    private val TB_CREDITED = Regex("""Your telebirr account (?:\d+ )?has been credited with $AMT""", IC)
    private val TB_CREDIT_USED = Regex("""successfully completed using ([^.]+)\. You have used $AMT credit amount""", IC)
    private val TB_CREDIT_REPAID = Regex(
        """paid a credit amount of $AMT|outstanding Credit amount has been (?:partially )?paid successfully\. The paid amount is $AMT""", IC
    )
    private val TB_REVERSAL = Regex("""\bis reversed\b""", IC)
    private val TB_REVERSAL_AMOUNT = Regex("""credited with $AMT""", IC)
    private val TB_INSUFFICIENT = Regex("""insufficient balance for the requested transaction""", IC)
    private val TB_FEE = Regex("""service (?:fee|charge)\s*(?:\(including[^)]*\))?\s*is\s+$AMT""", IC)
    private val TB_VAT = Regex("""VAT on the service fee is\s+$AMT""", IC)
    private val TB_REF = Regex("""transaction number (?:is\s+)?([A-Z0-9]{8,})""")

    // ---- keyword guesses for unknown wordings ----
    private const val OUT_WORDS =
        "debited|deducted|paid|payment of|transferred|sent|withdrawn|withdrew|withdrawal of|purchased|bought|charged"
    private const val IN_WORDS = "credited|received|deposited|deposit of|refunded|refund of"
    private val GUESS_AFTER = Regex("""\b($OUT_WORDS|$IN_WORDS)\b[^.\d]{0,40}?$CUR\s*$NUM""", IC)
    private val GUESS_BEFORE = Regex("""$CUR\s*$NUM\s*(?:has been|was|is)?\s*\b($OUT_WORDS|$IN_WORDS)\b""", IC)
    private val IN_SET = Regex("""^(?:$IN_WORDS)$""", IC)

    /** Which messages to keep in the app's store at all. */
    fun isRelevant(sender: String, body: String): Boolean =
        OFFICIAL_SENDERS.values.any { sender.trim().lowercase() in it } || detectBank(body) != null

    /** Bank a message claims to be from, by its wording. */
    fun detectBank(body: String): Bank? {
        val t = body.lowercase()
        return when {
            "banking with cbe" in t || "cbe.com.et" in t -> Bank.CBE
            "telebirr" in t -> Bank.TELEBIRR
            else -> null
        }
    }

    /** Banks send from short codes or names ("CBE", "127"), never from personal phone numbers. */
    fun isTrustedSender(sender: String): Boolean =
        sender.any { it.isLetter() } || sender.count { it.isDigit() } <= 6

    /** First (main) result; see [parseAll]. */
    fun parse(sms: RawSms, zone: ZoneId = ZoneId.systemDefault()): ParsedSms? = parseAll(sms, zone).firstOrNull()

    /** One result per account the message affects (e.g. wallet + saving). Empty if not a bank SMS. */
    fun parseAll(sms: RawSms, zone: ZoneId = ZoneId.systemDefault()): List<ParsedSms> {
        val sender = sms.sender.trim().lowercase()
        val bank = OFFICIAL_SENDERS.entries.firstOrNull { sender in it.value }?.key
        if (bank == null) {
            val claimed = detectBank(sms.body) ?: return emptyList()
            // Bank wording from a personal number: flag it. Other short codes (airtime, ads): ignore.
            return if (isTrustedSender(sms.sender)) emptyList()
            else listOf(ParsedSms(sms, claimed, Kind.UNTRUSTED_SENDER, accountKey = null))
        }
        val t = WS.replace(sms.body, " ").trim()
        val results = when (bank) {
            Bank.CBE -> listOf(parseCbe(sms, t))
            Bank.TELEBIRR -> parseTelebirr(sms, t, zone)
        }
        return results.map { finish(it, t) }
    }

    private fun finish(p: ParsedSms, t: String): ParsedSms = when {
        p.kind != Kind.UNRECOGNIZED -> p
        p.balance == null -> p.copy(kind = Kind.OTHER)
        else -> withGuessedAmount(p, t)
    }

    /** The last balance figure in the message that is not a previous/opening balance. */
    internal fun findBalance(t: String): BigDecimal? {
        val hits = BALANCE_PATTERNS.flatMap { rx -> rx.findAll(t).toList() }
            .filter { m -> !NOT_CURRENT_BALANCE.containsMatchIn(t.substring(maxOf(0, m.range.first - 20), m.range.first)) }
            .sortedBy { it.range.first }
        return hits.lastOrNull()?.let { money(it.groupValues[1]) }
    }

    private fun withGuessedAmount(p: ParsedSms, t: String): ParsedSms {
        GUESS_AFTER.find(t)?.groupValues?.let { g ->
            return p.copy(amount = money(g[2]), direction = p.direction ?: dir(g[1]), amountIsGuess = true)
        }
        GUESS_BEFORE.find(t)?.groupValues?.let { g ->
            return p.copy(amount = money(g[1]), direction = p.direction ?: dir(g[2]), amountIsGuess = true)
        }
        return p
    }

    private fun dir(word: String) = if (IN_SET.matches(word.trim())) Direction.IN else Direction.OUT

    // ------------------------------------------------------------------ CBE

    private fun parseCbe(sms: RawSms, t: String): ParsedSms {
        val balance = findBalance(t)
        val fees = listOfNotNull(CBE_SERVICE.find(t), CBE_VAT.find(t), CBE_DISASTER.find(t))
            .fold(BigDecimal.ZERO) { acc, m -> acc + money(m.groupValues[1]) }
        val total = CBE_TOTAL.find(t)?.let { money(it.groupValues[1]) }
        val ref = CBE_FT_REF.find(t)?.groupValues?.get(1) ?: CBE_RECEIPT_REF.find(t)?.groupValues?.get(1)

        fun make(kind: Kind, account: String?, dir: Direction?, amount: BigDecimal?, party: String? = null,
                 time: Long = sms.receivedAt, guess: Boolean = false) =
            ParsedSms(sms, Bank.CBE, kind, account, dir, amount, fees, total, balance, party, ref, time, guess)

        CBE_DEBIT.find(t)?.groupValues?.let { g ->
            return make(Kind.CBE_DEBIT, Accounts.cbe(g[1]), Direction.OUT, money(g[2]))
        }
        CBE_CREDIT.find(t)?.groupValues?.let { g ->
            return make(Kind.CBE_CREDIT, Accounts.cbe(g[1]), Direction.IN, money(g[2]))
        }
        CBE_TRANSFER.find(t)?.groupValues?.let { g ->
            return make(Kind.CBE_TRANSFER, Accounts.cbe(g[2]), Direction.OUT, money(g[1]), cbeParty(g[4], g[3]))
        }
        CBE_TRANSFER_TO.find(t)?.groupValues?.let { g ->
            val time = sane(runCatching {
                LocalDateTime.parse("${g[3]} ${g[4]}", CBE_TIME).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull(), sms.receivedAt)
            return make(Kind.CBE_TRANSFER_TO, Accounts.cbe(g[5]), Direction.OUT, money(g[1]), g[2].trim(), time)
        }
        CBE_DEBIT_TXN.find(t)?.groupValues?.let { g ->
            return make(Kind.CBE_DEBIT_TXN, Accounts.cbe(g[2]), Direction.OUT, money(g[1]))
        }
        CBE_RECEIVED.find(t)?.groupValues?.let { g ->
            // "from account X (sender) to your account Y": Y is ours, X is the sender's.
            return make(Kind.CBE_RECEIVED, Accounts.cbe(g[4]), Direction.IN, money(g[1]), cbeParty(g[3], g[2]))
        }
        CBE_LOAN.find(t)?.groupValues?.let { g ->
            // A levy is taken from the loan; the balance change is the real amount received.
            return make(Kind.CBE_LOAN, Accounts.cbe(g[2]), Direction.IN, money(g[1]), "CBE loan", guess = true)
        }
        val unknown = make(Kind.UNRECOGNIZED, null, null, null)
        return if (balance == null) unknown else cbeAccountHints(unknown, URL.replace(t, " "))
    }

    private fun cbeParty(name: String, account: String): String {
        val masked = if ('*' in account) account else "${account.first()}********${account.takeLast(4)}"
        return "${name.trim()} ($masked)"
    }

    private fun cbeAccountHints(p: ParsedSms, text: String): ParsedSms {
        val mentions = CBE_ACCOUNT_MENTION.findAll(text).toList()
        val owned = mentions.filter { it.groupValues[1].isNotEmpty() }
            .map { Accounts.cbe(it.groupValues[2]) }.distinct()
        val direction = CBE_TRANSFER_DIRECTION.find(text)?.groupValues?.get(1)?.let(::dir)
        val withDirection = p.copy(direction = direction)
        if (owned.isNotEmpty()) return withDirection.copy(accountKey = owned.singleOrNull())

        val roles = CBE_TRANSFER_ROLE.findAll(text).toList()
        val accounts = (mentions.map { it.groups[2]!! } + roles.map { it.groups[2]!! } +
            CBE_MASKED_MENTION.findAll(text).map { it.groups[0]!! }.toList())
            .sortedBy { it.range.first }.map { Accounts.cbe(it.value) }.distinct()
        if (direction != null) {
            val own = roles.filter { role ->
                val source = role.groupValues[1].equals("from", ignoreCase = true)
                source == (direction == Direction.OUT)
            }
                .map { Accounts.cbe(it.groupValues[2]) }.distinct()
            if (own.isNotEmpty()) return withDirection.copy(accountKey = own.singleOrNull())
            if (accounts.size == 2) {
                val positional = if (direction == Direction.IN) accounts.last() else accounts.first()
                val counterparties = roles.map { Accounts.cbe(it.groupValues[2]) }
                if (positional !in counterparties) return withDirection.copy(accountKey = positional)
            }
        }
        // With transfer roles but no identifiable own side, keep the message in Review.
        return withDirection.copy(accountCandidates = if (roles.isEmpty()) accounts else emptyList())
    }

    // ------------------------------------------------------------------ telebirr

    private class TbBalances(val wallet: BigDecimal?, val saving: BigDecimal?, val sinq: BigDecimal?)

    private fun telebirrBalances(t: String): TbBalances {
        val sinqMessage = "sinq" in t.lowercase()
        var wallet: BigDecimal? = null
        var saving: BigDecimal? = null
        var sinq: BigDecimal? = null
        for (m in TB_LABELED_BALANCE.findAll(t)) {
            val label = m.groupValues[1].lowercase()
            val v = money(m.groupValues[2])
            when {
                "bonus" in label || "credit" in label || "previous" in label -> Unit
                "saving" in label -> if (sinqMessage) sinq = v else saving = v
                else -> wallet = v
            }
        }
        return TbBalances(wallet, saving, sinq)
    }

    private fun parseTelebirr(sms: RawSms, t: String, zone: ZoneId): List<ParsedSms> {
        val b = telebirrBalances(t)
        val fees = listOfNotNull(TB_FEE.find(t), TB_VAT.find(t)).fold(BigDecimal.ZERO) { acc, m -> acc + money(m.groupValues[1]) }
        val ref = TB_REF.find(t)?.groupValues?.get(1)
        val time = sane(DATE_RX.find(t)?.let { parseTime(it.value, zone) }, sms.receivedAt)

        fun leg(kind: Kind, dir: Direction?, amount: BigDecimal?, party: String? = null, guess: Boolean = false,
                account: String = Accounts.TELEBIRR, balance: BigDecimal? = b.wallet,
                legFees: BigDecimal = fees, transfer: String? = null, recipient: String? = null) =
            ParsedSms(sms, Bank.TELEBIRR, kind, account, dir, amount, legFees, null, balance, party, ref, time,
                guess, emptyList(), transfer, recipient)

        if (TB_INFO_ONLY.containsMatchIn(t)) return listOf(leg(Kind.OTHER, null, null, balance = null))

        // Every saving move sends two SMS: the telebirr one (wallet + saving balance) and a "Sinq"
        // (CBE partnership) copy with only the saving balance. The Sinq copy is booked on the same
        // saving account without a wallet leg; the ledger drops it as a duplicate.
        val saving = Accounts.TELEBIRR_SAVING
        TB_SAVING_WITHDRAW.find(t)?.groupValues?.let { g ->
            val a = money(g[1])
            val savingLeg = leg(Kind.TB_SAVING_WITHDRAW, Direction.OUT, a, "telebirr wallet", account = saving,
                balance = b.sinq ?: b.saving, legFees = BigDecimal.ZERO, transfer = Accounts.TELEBIRR)
            if (g[2].isNotBlank()) return listOf(savingLeg)
            return listOf(
                leg(Kind.TB_SAVING_WITHDRAW, Direction.IN, a, Accounts.label(saving), legFees = BigDecimal.ZERO, transfer = saving),
                savingLeg,
            )
        }
        TB_SAVING_DEPOSIT.find(t)?.groupValues?.let { g ->
            val a = money(g[1])
            val savingLeg = leg(Kind.TB_SAVING_DEPOSIT, Direction.IN, a, "telebirr wallet", account = saving,
                balance = b.sinq ?: b.saving, legFees = BigDecimal.ZERO, transfer = Accounts.TELEBIRR)
            if (g[2].isNotBlank()) return listOf(savingLeg)
            return listOf(
                leg(Kind.TB_SAVING_DEPOSIT, Direction.OUT, a, Accounts.label(saving), legFees = BigDecimal.ZERO, transfer = saving),
                savingLeg,
            )
        }
        TB_FROM_BANK.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_FROM_BANK, Direction.IN, money(g[1]), g[3].trim()))
        }
        TB_RECEIVED.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_RECEIVED, Direction.IN, money(g[1]), "${g[2].trim()} (${g[3]})"))
        }
        TB_TO_BANK.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_TO_BANK, Direction.OUT, money(g[1]), g[2].trim()))
        }
        TB_TRANSFER.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_TRANSFER, Direction.OUT, money(g[1]), "${g[2].trim()} (${g[3]})", recipient = g[3]))
        }
        TB_TRANSFER_NUMBER.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_TRANSFER, Direction.OUT, money(g[1]), g[2], recipient = g[2]))
        }
        TB_PACKAGE.find(t)?.groupValues?.let { g ->
            val name = g[2].trim()
            return listOf(leg(Kind.TB_PACKAGE, Direction.OUT, money(g[1]), if (name.isEmpty()) "Package" else "Package: $name"))
        }
        TB_AIRTIME.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_AIRTIME, Direction.OUT, money(g[1]), "Airtime for ${g[2]}"))
        }
        TB_EDUCATION.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_EDUCATION, Direction.OUT, money(g[1]), g[2].trim()))
        }
        TB_LOAN_FUND.find(t)?.groupValues?.let { g ->
            // Taken from the loan before it is paid out: usually no change to the balance.
            return listOf(leg(Kind.TB_LOAN_FUND, Direction.OUT, money(g[1]), "${g[2].trim()} fund", guess = true))
        }
        TB_MERCHANT.find(t)?.groupValues?.let { g ->
            val what = g[2].trim()
            val party = g[4].trim() + if (what.equals("goods purchased", true)) "" else " ($what)"
            return listOf(leg(Kind.TB_MERCHANT, Direction.OUT, money(g[1]), party, recipient = g[3]))
        }
        TB_BILL_FOR.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_BILL, Direction.OUT, money(g[1]), "Bill ${g[2]}"))
        }
        TB_BILL_TO.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_BILL, Direction.OUT, money(g[1]), g[2].trim()))
        }
        TB_ATM.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_ATM, Direction.OUT, money(g[1]), "ATM: ${g[3].trim()}"))
        }
        TB_PAID_ANY.find(t)?.groupValues?.let { g ->
            return listOf(leg(Kind.TB_MERCHANT, Direction.OUT, money(g[1]), g[2].trim()))
        }
        TB_CREDITED.find(t)?.groupValues?.let { g ->
            val party = if ("agent" in t.lowercase()) "Agent deposit" else null
            return listOf(leg(Kind.TB_CREDITED, Direction.IN, money(g[1]), party))
        }
        TB_CREDIT_USED.find(t)?.groupValues?.let { g ->
            // Credit tops up the wallet for a payment; its stated amount doesn't match the balance
            // exactly, so it only explains the balance jump (the balance decides the amount).
            return listOf(leg(Kind.TB_CREDIT_USED, Direction.IN, money(g[2]), "${g[1].trim()} credit", guess = true,
                balance = null, legFees = BigDecimal.ZERO))
        }
        TB_CREDIT_REPAID.find(t)?.groupValues?.let { g ->
            val a = money(g[1].ifEmpty { g[2] })
            return listOf(leg(Kind.TB_CREDIT_REPAID, Direction.OUT, a, "Credit repayment", guess = true,
                balance = null, legFees = BigDecimal.ZERO))
        }
        if (TB_REVERSAL.containsMatchIn(t)) {
            val a = TB_REVERSAL_AMOUNT.find(t)?.let { money(it.groupValues[1]) }
            return listOf(leg(Kind.TB_REVERSAL, Direction.IN, a, "Reversed transaction", guess = true))
        }
        if (TB_INSUFFICIENT.containsMatchIn(t)) {
            // Failed attempt: no money moved, but the balance it states checks the chain.
            return listOf(leg(Kind.TB_BALANCE_INFO, Direction.IN, BigDecimal.ZERO, "Failed (insufficient balance)",
                legFees = BigDecimal.ZERO))
        }
        return listOf(leg(Kind.UNRECOGNIZED, null, null))
    }

    private fun parseTime(s: String, zone: ZoneId): Long? = DATE_FORMATS.firstNotNullOfOrNull { f ->
        runCatching { LocalDateTime.parse(s, f).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
    }

    /** Dates printed in SMS are sometimes wrong (Sinq messages say year 2611): trust them only near arrival. */
    private fun sane(textTime: Long?, receivedAt: Long): Long =
        if (textTime != null && kotlin.math.abs(textTime - receivedAt) <= 2 * 24 * 3600_000L) textTime else receivedAt

    private fun money(s: String) = BigDecimal(s.replace(",", "").trimEnd('.'))
}
