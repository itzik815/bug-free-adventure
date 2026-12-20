package app.lifeos.domain

/**
 * Recognises a card charge in a bank / credit-card / SMS notification, e.g.
 * "בוצעה עסקה בכרטיס המסתיים ב-1234 בסך 125.90 ש"ח בבית העסק שופרסל".
 * Credits, deposits, OTP codes and balance messages are ignored.
 */
object BankNotice {
    data class Charge(val agorot: Long, val merchant: String, val category: String)

    private val CUE = Regex("""עסק[הא]|חיוב|חויב|רכישה|רכשת|תשלום|שולם|משיכ[הת]|אושרה|בוצעה|הוצאה""")
    private val SKIP = Regex("""זיכוי|זוכה|הופקד|הפקדה|התקבל|העברה נכנסת|קוד אימות|סיסמה|קוד חד|יתרה|לא אושרה|נדחתה|סורבה|בוטלה""")
    private const val NUM = """(\d{1,3}(?:,\d{3})+|\d{1,7})(?:\.(\d{1,2}))?"""
    private const val CUR = """(?:₪|ש״ח|ש"ח|שח|ש''ח|שקלים|שקל|ILS|NIS)"""
    private val AMOUNT = Regex("""$CUR\s?$NUM|$NUM\s?$CUR""")
    private val MERCHANT = Regex("""(?:בבית העסק|בבית עסק|אצל|ב-|ב־|ב\s)\s*([^\d,.\n;:()]{2,30}?)(?=\s*(?:[,.\n;:()]|בתאריך|בסך|בסכום|בכרטיס|ב-\d|$))""")

    fun parse(text: String): Charge? {
        val t = text.replace('\u00A0', ' ').replace(Regex("[\u200E\u200F\u2066-\u2069]"), "")
        if (!CUE.containsMatchIn(t) || SKIP.containsMatchIn(t)) return null
        val m = AMOUNT.find(t) ?: return null
        val whole = (m.groupValues[1].ifEmpty { m.groupValues[3] }).replace(",", "").toLongOrNull() ?: return null
        val frac = m.groupValues[2].ifEmpty { m.groupValues[4] }.padEnd(2, '0').take(2).ifEmpty { "00" }.toLong()
        val agorot = whole * 100 + frac
        if (agorot <= 0 || agorot > 10_000_000_00L) return null
        val merchant = MERCHANT.findAll(t).map { it.groupValues[1].trim() }
            .firstOrNull { it.isNotEmpty() && !Regex("""כרטיס|סך|סכום|תאריך|המסתיים""").containsMatchIn(it) }.orEmpty()
        return Charge(agorot, merchant, Assistant.categoryOf(t))
    }
}
