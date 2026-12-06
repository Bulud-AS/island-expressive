package jp.bulud.island

import android.content.Context
import java.text.Normalizer

internal object WalletPurchase {
    const val PACKAGE = "com.google.android.apps.walletnfcrel"
    const val CHANNEL = "tapandpay.transactions.low"
    const val SHOW_AMOUNT_PREF = "wallet_purchase_amount"

    private const val digits = """(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)"""
    private const val beforeAmount = """(?<![0-9.,+−-])"""
    private val yenPrefix = Regex("""(?<![A-Za-z0-9.,+−-])(?:¥|JPY\s*)\s*($digits)(?![0-9.,])""")
    private val yenSuffix = Regex("""$beforeAmount($digits)\s*(?:円|JPY(?![A-Za-z]))""")
    private val signedYen = Regex("""[+−-]\s*(?:(?:¥|JPY)\s*[0-9]|$digits\s*(?:円|JPY))""")
    private val unsupported = Regex("""返金|取消|取り消し|払い戻|払いもど|人民元|\b(?:refund\w*|reversal|reversed|cancell?ed|CNY|RMB)\b""", RegexOption.IGNORE_CASE)

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences("island", Context.MODE_PRIVATE).getBoolean(SHOW_AMOUNT_PREF, false)

    fun yenAmount(vararg fields: CharSequence?): Long? {
        val texts = fields.filterNotNull().map { Normalizer.normalize(it, Normalizer.Form.NFKC) }
        if (texts.any { unsupported.containsMatchIn(it) || signedYen.containsMatchIn(it) }) return null
        val values = texts.flatMap { field ->
            (yenPrefix.findAll(field) + yenSuffix.findAll(field)).map { match ->
                match.groupValues[1].replace(",", "").toLongOrNull()
            }.toList()
        }.distinct()
        return values.singleOrNull()?.takeIf { it > 0L }
    }
}
