package es.teloarreglo

import es.teloarreglo.identity.PHONE_COUNTRIES
import es.teloarreglo.identity.PhoneInput
import es.teloarreglo.identity.SPAIN
import es.teloarreglo.identity.contactPhoneToSave
import es.teloarreglo.identity.countryOf
import es.teloarreglo.identity.formatPhone
import es.teloarreglo.identity.groupDigits
import es.teloarreglo.identity.parsePhoneInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Prefix with flag and «+34 XXX XX XX XX» (#87); what is saved is still the E.164 of the contract (#74). */
class PhoneNumbersTest {
    @Test fun spanishNumbersAreSpacedAsTheIssueAsks() {
        assertEquals("+34 612 34 56 78", formatPhone("+34612345678"))
        assertEquals("+34 612 34 56 78", formatPhone("612345678"))
        assertEquals("+34 985 12 34 56", formatPhone("985 12 34 56"))
    }

    @Test fun otherCountriesGetTheirPrefixAndASensibleGrouping() {
        assertEquals("+1 415 555 2671", formatPhone("+1 (415) 555-2671"))
        assertEquals("+33 6 12 34 56 78", formatPhone("+33612345678"))
        assertEquals("+351 912 345 678", formatPhone("+351912345678"))
        assertEquals("+44 7700 900123", formatPhone("+447700900123"))
        assertEquals("generic: threes, then pairs", "+49 151 234 567 89", formatPhone("+4915123456789"))
    }

    @Test fun whatIsNotAPhoneOrHasAnUnknownPrefixIsShownAsItIs() {
        assertEquals("prefix outside the list: E.164", "+79161234567", formatPhone("+79161234567"))
        assertEquals("free text of a public profile", "985 12", formatPhone(" 985 12 "))
        assertEquals("", formatPhone(""))
    }

    @Test fun genericGroupingNeverLeavesASingleDigit() {
        assertEquals(listOf("123", "45"), groupDigits("12345"))
        assertEquals(listOf("123", "45", "67"), groupDigits("1234567"))
        assertEquals(listOf("123", "456", "78"), groupDigits("12345678"))
        assertEquals(listOf("12", "34"), groupDigits("1234"))
        assertEquals(emptyList<String>(), groupDigits(""))
    }

    @Test fun partialDigitsAreGroupedWhileTyping() {
        assertEquals(listOf("61"), groupDigits("61", SPAIN.groups))
        assertEquals(listOf("612", "3"), groupDigits("6123", SPAIN.groups))
        assertEquals("612 34 56 78", PhoneInput(SPAIN, "612345678").shown)
        assertEquals("extra digits go in one more group", listOf("612", "34", "56", "78", "9"), groupDigits("6123456789", SPAIN.groups))
    }

    @Test fun dialCodesArePrefixFreeAndSpainIsTheDefault() {
        val codes = PHONE_COUNTRIES.map { it.dialCode }
        assertEquals(codes.size, codes.toSet().size)
        codes.forEach { a -> codes.filter { it != a }.forEach { b -> assertFalse("$a starts $b", b.startsWith(a)) } }
        assertEquals(SPAIN, PHONE_COUNTRIES.first())
        assertEquals("🇪🇸", SPAIN.flag)
        assertEquals(SPAIN, parsePhoneInput("").country)
        assertEquals("", parsePhoneInput("").national)
    }

    @Test fun theFieldTextSplitsIntoCountryAndDigitsAndBack() {
        val spanish = parsePhoneInput("+34612345678")
        assertEquals(SPAIN, spanish.country)
        assertEquals("612345678", spanish.national)
        assertEquals("+34612345678", spanish.text)
        val us = parsePhoneInput("+1 (415) 555-2671")
        assertEquals("US", us.country?.iso)
        assertEquals("4155552671", us.national)
        assertEquals("without +, Spanish digits", PhoneInput(SPAIN, "612345678"), parsePhoneInput("612 34 56 78"))
        val unknown = parsePhoneInput("+79161234567")
        assertNull(unknown.country)
        assertEquals("+79161234567", unknown.text)
        assertEquals("FR", countryOf("+33612345678")?.iso)
    }

    @Test fun typingKeepsDigitsAndAPastedNumberPicksItsCountry() {
        val empty = parsePhoneInput("")
        assertEquals("+34612", empty.typing("6 1-2").text)
        assertFalse(empty.hasDigits)
        assertTrue(empty.typing("6").hasDigits)
        assertEquals("+351912345678", empty.typing("+351 912 345 678").text)
        val french = empty.typing("612345678").choose(PHONE_COUNTRIES.first { it.iso == "FR" })
        assertEquals("changing the country keeps the digits", "+33612345678", french.text)
        assertEquals("+34916", parsePhoneInput("+916").choose(SPAIN).text)
    }

    @Test fun whatIsSavedIsTheE164OfTheContract() {
        assertEquals("+34612345678", contactPhoneToSave("+34612345678"))
        assertEquals("old text without prefix", "+34612345678", contactPhoneToSave("612 34 56 78"))
        assertEquals("+14155552671", contactPhoneToSave("+1 (415) 555-2671"))
        assertEquals("the habitual 0 is dropped", "+447700900123", contactPhoneToSave("+4407700900123"))
        assertEquals("+33612345678", contactPhoneToSave("+330612345678"))
        assertEquals("Italy keeps its 0", "+390612345678", contactPhoneToSave("+390612345678"))
        assertEquals("unknown prefix: the contract rule", "+79161234567", contactPhoneToSave("+79161234567"))
    }

    @Test fun spainNeedsNineDigitsStartingWithSixToNine() {
        assertNull(contactPhoneToSave("+34"))
        assertNull(contactPhoneToSave("+3461234567"))
        assertNull(contactPhoneToSave("+346123456789"))
        assertNull("the server would take it, the selector does not", contactPhoneToSave("+34512345678"))
        assertNull(contactPhoneToSave("12345"))
        assertNull(contactPhoneToSave("+1 415"))
    }

    @Test fun theCursorKeepsItsPlaceAmongTheSpacedDigits() {
        val starts = groupStarts("612345678", SPAIN.groups)
        assertEquals(listOf(3, 5, 7), starts)
        assertEquals(0, groupedOffset(0, starts))
        assertEquals("right after a group, before its space", 3, groupedOffset(3, starts))
        assertEquals(5, groupedOffset(4, starts))
        assertEquals(12, groupedOffset(9, starts))
        assertEquals(3, digitOffset(4, starts, 9))
        assertEquals(9, digitOffset(12, starts, 9))
        (0..9).forEach { assertEquals(it, digitOffset(groupedOffset(it, starts), starts, 9)) }
        assertEquals(emptyList<Int>(), groupStarts("", SPAIN.groups))
    }
}
