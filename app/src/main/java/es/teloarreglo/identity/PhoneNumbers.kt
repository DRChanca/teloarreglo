package es.teloarreglo.identity

/**
 * How a phone is written and shown (#87): a country with its flag and prefix, Spain (+34) by default, and the
 * national digits grouped as «+34 XXX XX XX XX». Only presentation and input: what is saved is still the E.164
 * of [normalizeContactPhone], as `docs/telefono-contrato.md` requires.
 */

/**
 * A country of the prefix selector. [iso] is ISO 3166-1 alpha-2 (the flag and the localized name come from it);
 * [dialCode] the country calling code without «+»; [groups] how its national number is spaced, null for the
 * generic grouping; [trunkZero] whether a leading 0 written by habit (07700…, 06…) is dropped before saving.
 */
data class PhoneCountry(val iso: String, val dialCode: String, val groups: List<Int>? = null, val trunkZero: Boolean = false) {
    /** The flag emoji, made of the two regional indicator letters of [iso]. */
    val flag: String get() = iso.uppercase().map { Character.toChars(0x1F1E6 + (it - 'A')).concatToString() }.joinToString("")
    val prefix: String get() = "+$dialCode"
}

val SPAIN = PhoneCountry("ES", "34", groups = listOf(3, 2, 2, 2))

/**
 * The selector's countries: Spain first, then the neighbours and the countries most people in Asturias call
 * from. Dial codes are prefix-free (no code starts another one), so a number splits back into one country.
 * Countries sharing +1 or +7 are represented by one entry.
 */
val PHONE_COUNTRIES: List<PhoneCountry> = listOf(
    SPAIN,
    PhoneCountry("PT", "351", listOf(3, 3, 3)),
    PhoneCountry("FR", "33", listOf(1, 2, 2, 2, 2), trunkZero = true),
    PhoneCountry("AD", "376"),
    PhoneCountry("GB", "44", listOf(4, 6), trunkZero = true),
    PhoneCountry("IE", "353", trunkZero = true),
    PhoneCountry("DE", "49", trunkZero = true),
    PhoneCountry("IT", "39"),
    PhoneCountry("BE", "32", trunkZero = true),
    PhoneCountry("NL", "31", trunkZero = true),
    PhoneCountry("CH", "41", listOf(2, 3, 2, 2), trunkZero = true),
    PhoneCountry("AT", "43", trunkZero = true),
    PhoneCountry("PL", "48", listOf(3, 3, 3)),
    PhoneCountry("RO", "40", listOf(3, 3, 3), trunkZero = true),
    PhoneCountry("UA", "380", listOf(2, 3, 2, 2), trunkZero = true),
    PhoneCountry("MA", "212", listOf(3, 2, 2, 2), trunkZero = true),
    PhoneCountry("US", "1", listOf(3, 3, 4)),
    PhoneCountry("MX", "52", listOf(2, 4, 4)),
    PhoneCountry("CU", "53"),
    PhoneCountry("CO", "57", listOf(3, 3, 4)),
    PhoneCountry("VE", "58", listOf(3, 3, 4), trunkZero = true),
    PhoneCountry("PE", "51", listOf(3, 3, 3)),
    PhoneCountry("EC", "593", trunkZero = true),
    PhoneCountry("AR", "54", trunkZero = true),
    PhoneCountry("CL", "56", listOf(1, 4, 4)),
    PhoneCountry("UY", "598"),
    PhoneCountry("BR", "55", listOf(2, 5, 4)),
    PhoneCountry("CN", "86"),
)

/** [digits] split by [groups] (the rest, if longer, in one more group), or by threes ending in pairs. */
fun groupDigits(digits: String, groups: List<Int>? = null): List<String> {
    if (digits.isEmpty()) return emptyList()
    if (groups != null) {
        val parts = mutableListOf<String>()
        var at = 0
        for (size in groups) {
            if (at >= digits.length) break
            parts += digits.substring(at, minOf(at + size, digits.length))
            at += size
        }
        if (at < digits.length) parts += digits.substring(at)
        return parts
    }
    // Generic: threes while more than four remain, then the last four as two pairs (or the 2–3 left).
    val parts = mutableListOf<String>()
    var rest = digits
    while (rest.length > 4) { parts += rest.take(3); rest = rest.drop(3) }
    if (rest.length == 4) { parts += rest.take(2); parts += rest.drop(2) } else parts += rest
    return parts
}

/** The country whose dial code starts [e164] (a «+» and digits), or null when none of the list does. */
fun countryOf(e164: String): PhoneCountry? =
    if (!e164.startsWith('+')) null else PHONE_COUNTRIES.firstOrNull { e164.startsWith(it.prefix) }

/**
 * A phone for reading: «+34 612 34 56 78», «+1 415 555 2671». Accepts anything a person may have written: what
 * [normalizeContactPhone] accepts is grouped behind its prefix; a prefix outside the list stays in E.164, as its
 * length is unknown; anything else (a public profile phone written another way) comes back trimmed, as it was.
 */
fun formatPhone(raw: String): String {
    val e164 = normalizeContactPhone(raw) ?: return raw.trim()
    val country = countryOf(e164) ?: return e164
    return (listOf(country.prefix) + groupDigits(e164.drop(country.prefix.length), country.groups)).joinToString(" ")
}

/**
 * What the contact phone field holds, split for the selector: [country] and the [national] digits typed after
 * it. A null [country] is a number with a prefix outside the list: [national] then keeps the whole «+…».
 */
data class PhoneInput(val country: PhoneCountry?, val national: String) {
    /** Back to the single text the screens keep: «+<code><digits>», or the «+…» of an unknown prefix. */
    val text: String get() = if (country == null) national else country.prefix + national

    /** True when there is something to save beyond the prefix. */
    val hasDigits: Boolean get() = national.any { it.isDigit() }

    /** National digits as shown while typing: grouped like [formatPhone] (an unknown prefix as typed). */
    val shown: String get() = if (country == null) national else groupDigits(national, country.groups).joinToString(" ")

    /** [typed] in the national field: a pasted «+…» picks its own country; otherwise only digits stay. */
    fun typing(typed: String): PhoneInput =
        if (typed.trimStart().startsWith('+')) parsePhoneInput(typed) else copy(national = typed.filter { it.isDigit() })

    fun choose(other: PhoneCountry): PhoneInput =
        PhoneInput(other, if (country == null) national.filter { it.isDigit() } else national)
}

/**
 * Splits what a screen keeps: «+34612345678» → Spain and «612345678». Without «+» (an old draft, a test, a
 * number pasted without prefix) the text is taken as Spanish digits, Spain being the default.
 */
fun parsePhoneInput(text: String): PhoneInput {
    val trimmed = text.trim()
    if (!trimmed.startsWith('+')) return PhoneInput(SPAIN, trimmed.filter { it.isDigit() })
    val compact = "+" + trimmed.filter { it.isDigit() }
    val country = countryOf(compact) ?: return PhoneInput(null, compact)
    return PhoneInput(country, compact.drop(country.prefix.length))
}

/**
 * The E.164 to save for what was typed, or null when it cannot be a phone. Same acceptance as
 * [normalizeContactPhone] (the server's rule), with two checks of the selector on top: with Spain chosen the
 * number must be one of 9 digits starting with 6, 7, 8 or 9, and in the countries that dial a leading 0 inside
 * the country (07700…, 06…) that 0 is dropped, as it is never dialled after the prefix.
 */
fun contactPhoneToSave(typed: String): String? {
    if (!typed.trim().startsWith('+')) return normalizeContactPhone(typed)
    val input = parsePhoneInput(typed)
    val country = input.country ?: return normalizeContactPhone(input.national)
    val national = if (country.trunkZero) input.national.removePrefix("0") else input.national
    if (country == SPAIN && !Regex("[6-9][0-9]{8}").matches(national)) return null
    return normalizeContactPhone(country.prefix + national)
}
