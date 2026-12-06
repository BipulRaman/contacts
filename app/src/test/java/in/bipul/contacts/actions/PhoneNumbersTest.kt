package `in`.bipul.contacts.actions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PhoneNumbersTest {

    @Test
    fun `numbers without a country code get the default country's`() {
        assertEquals("+919876543210", PhoneNumbers.e164("98765 43210", "IN"))
        assertEquals("+919876543210", PhoneNumbers.e164("098765-43210", "in"))
        assertEquals("+16502530000", PhoneNumbers.e164("(650) 253-0000", "US"))
        assertEquals("+442079460958", PhoneNumbers.e164("+44 20 7946 0958", "IN"))
        assertEquals("+442079460958", PhoneNumbers.e164("0044 20 7946 0958", "IN"))
    }

    @Test
    fun `WhatsApp gets the international number as digits only`() {
        assertEquals("919876543210", PhoneNumbers.whatsApp("098765 43210", "IN"))
        assertEquals("442079460958", PhoneNumbers.whatsApp("+44 (0)20 7946 0958", "US"))
        assertEquals("919876543210", PhoneNumbers.whatsApp("+91 98765 43210 ext. 12", "US"))
        assertNull(PhoneNumbers.whatsApp("12345", "IN"))
    }

    @Test
    fun `the same phone is recognised however it's written`() {
        assertTrue(PhoneNumbers.same("+91 98765 43210", "098765 43210", "IN"))
        assertTrue(PhoneNumbers.same("+1 650-253-0000", "650.253.0000", "US"))
        assertFalse(PhoneNumbers.same("+91 98765 43210", "+91 98765 43211", "IN"))
        assertEquals(PhoneNumbers.key("+91 98765 43210", "IN"), PhoneNumbers.key("9876543210", "IN"))
    }

    @Test
    fun `numbers are grouped for display the way their country writes them`() {
        assertEquals("+91 98765 43210", PhoneNumbers.format("+919876543210", "IN"))
        assertEquals("not a number", PhoneNumbers.format("not a number", "IN"))
    }

    @Test
    fun `saved numbers carry their country code, the picked country's when typed without one`() {
        assertEquals("+91 98765 43210", PhoneNumbers.withCountryCode("98765 43210", "IN"))
        assertEquals("+91 98765 43210", PhoneNumbers.withCountryCode("+91 098765 43210", "IN"))
        assertEquals("+44 20 7946 0958", PhoneNumbers.withCountryCode("+44 020 7946 0958", "IN"))
        assertTrue(PhoneNumbers.withCountryCode("+44 07700 900123", "IN").startsWith("+44 7700"))
        assertEquals("+1 650-253-0000", PhoneNumbers.withCountryCode("6502530000", "US"))
        assertEquals("+91 98765 43210 ext. 12", PhoneNumbers.withCountryCode("98765 43210 ext. 12", "IN"))
        assertTrue(PhoneNumbers.withCountryCode("12345678", "IN").startsWith("+91"))
        // Short and service codes are only dialled as they are.
        assertEquals("121", PhoneNumbers.withCountryCode("+91 121", "IN"))
        assertEquals("*123#", PhoneNumbers.withCountryCode("*123#", "IN"))
    }

    @Test
    fun `a typed plus and code names the country`() {
        assertEquals(44 to "7700 900123", CallingCodes.split("+44 7700 900123"))
        assertNull(CallingCodes.split("+4"))
        assertEquals("GB" to "7700 900123", PhoneNumbers.parts("+44 7700 900123", "IN"))
        assertEquals("IN" to "98765 43210", PhoneNumbers.parts("98765 43210", "IN"))
        assertEquals("US", CallingCodes.region(1))
        assertEquals("CA", CallingCodes.region(1, preferred = "CA"))
        assertEquals(91, CallingCodes.of("in"))
        assertEquals("\uD83C\uDDEE\uD83C\uDDF3", CallingCodes.flag("IN"))
    }
}
