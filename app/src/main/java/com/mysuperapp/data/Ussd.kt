package com.mysuperapp.data

import com.mysuperapp.parser.Bank
import com.mysuperapp.parser.Kind
import com.mysuperapp.parser.ParsedSms
import java.math.BigDecimal

enum class UssdAction(val label: String, val field: String? = null, val receiptKind: Kind? = null) {
    SEND("Send money", "Phone number", Kind.TB_TRANSFER),
    AIRTIME("Buy airtime for yourself", receiptKind = Kind.TB_AIRTIME),
    MERCHANT("Pay merchant", "Merchant code", Kind.TB_MERCHANT),
    BALANCE("Check balance"),
    TELEBIRR("telebirr menu"),
    CBE_MOBILE("CBE Mobile Banking menu");

    val ethioTelecom: Boolean get() = this != CBE_MOBILE
}

data class UssdRequest(val action: UssdAction, val target: String, val amount: BigDecimal?) {
    // telebirr shortcuts are published at https://www.ethiotelecom.et/get-start/
    val code: String
        get() = when (action) {
            UssdAction.SEND -> "*127*2*$target*${amount!!.toPlainString()}#"
            UssdAction.AIRTIME -> "*127*3*${amount!!.toPlainString()}#"
            UssdAction.MERCHANT -> "*127*6*$target*${amount!!.toPlainString()}#"
            UssdAction.BALANCE -> "*127*5#"
            UssdAction.TELEBIRR -> "*127#"
            UssdAction.CBE_MOBILE -> "*889#"
        }

    companion object {
        fun prepare(action: UssdAction, target: String = "", amount: String = ""): UssdRequest? {
            val recipient = when (action) {
                UssdAction.SEND -> ethiopianPhone(target) ?: return null
                UssdAction.MERCHANT -> target.trim().takeIf { it.matches(Regex("[0-9]{1,20}")) } ?: return null
                else -> ""
            }
            val money = if (action.receiptKind != null) {
                amount.trim().takeIf { it.matches(Regex("[0-9]{1,9}(?:[.,][0-9]{1,2})?")) }
                    ?.replace(',', '.')?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
                    ?.stripTrailingZeros() ?: return null
            } else null
            return UssdRequest(action, recipient, money)
        }

        fun ethiopianPhone(value: String): String? {
            val digits = value.trim().replace(Regex("[ ()-]"), "")
            return when {
                digits.matches(Regex("0[79][0-9]{8}")) -> digits
                digits.matches(Regex("\\+?251[79][0-9]{8}")) -> "0" + digits.takeLast(9)
                else -> null
            }
        }
    }
}

data class UssdSession(val request: UssdRequest, val startedAt: Long, val afterSmsId: Long) {
    val expiresAt: Long get() = startedAt + 15 * 60_000L

    fun receipt(messages: List<ParsedSms>): ParsedSms? =
        messages.filter { sms ->
            sms.bank == Bank.TELEBIRR && sms.kind == request.action.receiptKind && sms.sms.id > afterSmsId &&
                sms.sms.receivedAt in startedAt..expiresAt && sms.amount?.compareTo(request.amount) == 0 &&
                when (request.action) {
                    UssdAction.SEND -> UssdRequest.ethiopianPhone(sms.recipientId.orEmpty()) == request.target
                    UssdAction.MERCHANT -> sms.recipientId == request.target
                    else -> true
                }
        }.distinctBy { it.reference ?: it.sms.id.toString() }.singleOrNull()
}
