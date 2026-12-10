package fr.creafriendly.groupcalendar.data

/** The server's rules (backend/app/auth.py and the API's length limits), checked before sending. */
object Validation {
    const val EMAIL_MAX = 255
    const val PASSWORD_MAX = 128
    const val NAME_MAX = 100
    const val GROUP_DESCRIPTION_MAX = 2000
    const val ITEM_DESCRIPTION_MAX = 5000

    // name@domain.tld: no spaces, quotes or brackets in the name; letters, digits and inner hyphens in the domain labels
    private val email = Regex(
        "[^@\\s\\x00-\\x1f\"<>()\\[\\],;:\\\\]{1,64}@(?:[\\p{L}\\p{N}](?:[\\p{L}\\p{N}_-]{0,61}[\\p{L}\\p{N}])?\\.)+\\p{L}{2,63}",
    )

    fun emailValid(value: String): Boolean {
        val trimmed = value.trim()
        return email.matches(trimmed) && trimmed.substringAfter('@').length <= 253
    }

    /** Password rules in the order the sign-up form lists them: length, digit, special character. */
    fun passwordRules(password: String): List<Boolean> = listOf(
        password.length >= 8,
        password.any { it in '0'..'9' },
        password.any { !it.isLetterOrDigit() && !it.isWhitespace() },
    )

    fun passwordStrong(password: String) = passwordRules(password).all { it }
}
