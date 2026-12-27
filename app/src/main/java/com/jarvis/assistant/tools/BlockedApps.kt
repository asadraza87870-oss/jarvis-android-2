package com.jarvis.assistant.tools

/**
 * Code-enforced safety checks for screen automation and tool execution.
 * Blocks banking, payment, wallet, authenticator, password-manager apps, sensitive fields,
 * and Luhn-valid payment card numbers. Flags risky action labels for explicit confirmation.
 */
object BlockedApps {
    private val BLOCKED_KEYWORDS = listOf(
        "bank", "banking", "upi", "paytm", "phonepe", "gpay", "tez", "bhim", "cred",
        "paypal", "stripe", "razorpay", "wallet", "venmo", "cashapp", "robinhood",
        "zerodha", "groww", "upstox", "binance", "coinbase", "metamask",
        "authenticator", "authy", "1password", "bitwarden", "lastpass", "dashlane",
        "keepass", "passkey", "keychain", "password"
    )

    private val BLOCKED_PACKAGES = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
        "com.dreamplug.androidapp",
        "com.google.android.apps.walletnfcrel",
        "com.google.android.apps.authenticator2",
        "com.azure.authenticator",
        "com.agilebits.onepassword",
        "com.x8bit.bitwarden",
        "com.lastpass.lpandroid",
        "com.whatsapp.w4b.payments",
        "com.paypal.android.p2pmobile"
    )

    private val SENSITIVE_FIELD_KEYWORDS = listOf(
        "password", "passwd", "passcode", "pin", "cvv", "cvc", "card number",
        "routing number", "account number", "otp", "one-time", "aadhaar", "ssn", "pan number"
    )

    private val RISKY_ACTION_KEYWORDS = listOf(
        "send", "post", "publish", "pay", "buy", "purchase", "order",
        "place order", "book", "checkout", "confirm payment", "transfer",
        "delete", "remove", "unsend", "erase", "format"
    )

    fun isBlockedApp(packageName: String?, appName: String? = null): Boolean {
        val pkg = packageName?.lowercase().orEmpty()
        val label = appName?.lowercase().orEmpty()
        if (pkg in BLOCKED_PACKAGES) return true
        return BLOCKED_KEYWORDS.any { kw ->
            pkg.contains(kw) || label.contains(kw)
        }
    }

    fun isSensitiveField(label: String?, isPasswordNode: Boolean): Boolean {
        if (isPasswordNode) return true
        val lower = label?.lowercase().orEmpty()
        return SENSITIVE_FIELD_KEYWORDS.any { lower.contains(it) }
    }

    fun requiresConfirmation(label: String?): Boolean {
        val lower = label?.lowercase()?.trim().orEmpty()
        if (lower.isEmpty()) return false
        return RISKY_ACTION_KEYWORDS.any { kw ->
            lower == kw || lower.contains(" $kw") || lower.contains("$kw ")
        }
    }

    /**
     * Checks whether the input contains a 13-19 digit sequence passing the Luhn checksum.
     */
    fun containsCardNumber(text: String): Boolean {
        val digitRuns = Regex("(?:\\d[ -]?){12,18}\\d").findAll(text)
        for (match in digitRuns) {
            val digits = match.value.filter { it.isDigit() }
            if (digits.length in 13..19 && passesLuhn(digits)) {
                return true
            }
        }
        return false
    }

    private fun passesLuhn(digits: String): Boolean {
        var sum = 0
        var doubleNext = false
        for (i in digits.length - 1 downTo 0) {
            var n = digits[i] - '0'
            if (doubleNext) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            doubleNext = !doubleNext
        }
        return sum % 10 == 0
    }
}
