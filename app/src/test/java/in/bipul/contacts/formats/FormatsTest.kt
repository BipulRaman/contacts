package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import `in`.bipul.contacts.data.Phone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class FormatsTest {

    @Test
    fun `reads Thunderbird's LDIF with base64 values and folded lines`() {
        val name = Base64.getEncoder().encodeToString("Zoë Müller".toByteArray())
        val ldif = """
            version: 1

            dn: cn=Zoë Müller,mail=zoe@example.de
            objectclass: top
            objectclass: person
            objectclass: mozillaAbPersonAlpha
            givenName: Zo
             ë
            sn: Müller
            cn:: $name
            mail: zoe@example.de
            mozillaSecondEmail: z.m@work.example
            mobile: +49 151 2345 6789
            telephoneNumber: +49 30 123456
            mozillaHomeStreet: Hauptstraße 1
            mozillaHomeLocalityName: Berlin
            mozillaHomePostalCode: 10115
            mozillaHomeCountryName: Germany
            company: Beispiel GmbH
            title: Designerin
            birthyear: 1991
            birthmonth: 03
            birthday: 07
            description: Met in Lisbon

            dn: cn=Team
            objectclass: groupOfNames
            member: cn=Zoë Müller,mail=zoe@example.de
        """.trimIndent()
        val c = Ldif.read(ldif).single().contact
        assertEquals("Zoë" to "Müller", c.givenName to c.familyName)
        assertEquals(listOf(Email("zoe@example.de", Labels.HOME), Email("z.m@work.example", Labels.OTHER)), c.emails)
        assertEquals(listOf(Phone("+49 151 2345 6789", Labels.MOBILE), Phone("+49 30 123456", Labels.WORK)), c.phones)
        assertEquals(Address(street = "Hauptstraße 1", city = "Berlin", postcode = "10115", country = "Germany"), c.addresses.single())
        assertEquals("Beispiel GmbH" to "Designerin", c.company to c.jobTitle)
        assertEquals(PartialDate(1991, 3, 7), c.birthday?.date)
        assertEquals("Met in Lisbon", c.notes)
    }

    @Test
    fun `LDIF export reads back`() {
        val back = Ldif.read(Ldif.write(listOf(RICH))).single().contact
        assertEquals(RICH.givenName to RICH.familyName, back.givenName to back.familyName)
        assertEquals(RICH.emails.take(2).map { it.address }, back.emails.map { it.address })
        assertEquals("+91 98765 43210", back.phones.first { it.label == Labels.MOBILE }.number)
        assertEquals(RICH.addresses.first().city, back.addresses.first { it.label == Labels.HOME }.city)
        assertEquals(RICH.birthday?.date, back.birthday?.date)
        assertTrue(back.notes.startsWith(RICH.notes))
    }

    @Test
    fun `Excel workbook round-trips rows exactly, numbers and dates included`() {
        val rows = listOf(listOf("First Name", "Phone 1 - Value", "Notes"), listOf("Zoë", "+49 151 2345", "a & b <c>\nline two"), listOf("", "007", " padded "))
        assertEquals(rows.map { r -> r.map { it } }, Xlsx.readRows(Xlsx.write(rows)).map { r -> r + List(3 - r.size) { "" } })
    }

    @Test
    fun `reads numbers stored as numbers and dates stored as serials, as Excel saves them`() {
        val sheet = """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>
            <row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c></row>
            <row r="2"><c r="A2" t="s"><v>3</v></c><c r="B2"><v>9.87654321E9</v></c><c r="C2" s="1"><v>33615</v></c></row>
            </sheetData></worksheet>"""
        val strings = """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><si><t>Name</t></si><si><t>Mobile</t></si>
            <si><t>Birthday</t></si><si><r><t>Asha </t></r><r><t>Rao</t></r></si></sst>"""
        val styles = """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><cellXfs count="2">
            <xf numFmtId="0"/><xf numFmtId="14"/></cellXfs></styleSheet>"""
        val bytes = zip(
            "xl/workbook.xml" to """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="S" sheetId="1" r:id="rId7"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId7" Type="worksheet" Target="worksheets/data.xml"/></Relationships>""",
            "xl/worksheets/data.xml" to sheet,
            "xl/sharedStrings.xml" to strings,
            "xl/styles.xml" to styles,
        )
        assertEquals(listOf(listOf("Name", "Mobile", "Birthday"), listOf("Asha Rao", "9876543210", "1992-01-12")), Xlsx.readRows(bytes))
        val c = Formats.read(bytes).contacts.single().contact
        assertEquals("Asha" to "Rao", c.givenName to c.familyName)
        assertEquals(PartialDate(1992, 1, 12), c.birthday?.date)
    }

    @Test
    fun `Excel export reads back like the Google CSV layout it uses`() {
        val file = Formats.read(Formats.write(ExportFormat.EXCEL, listOf(RICH), emptyList()) { null })
        assertEquals(ImportFormat.EXCEL, file.format)
        assertEquals(RICH.portable().copy(uid = ""), file.contacts.single().contact.portable())
    }

    @Test
    fun `JSON backup restores everything, photos and empty labels included`() {
        val photo = byteArrayOf(1, 2, 3, 4)
        val bytes = Formats.write(ExportFormat.JSON, listOf(RICH), listOf("Family", "Close friends", "Unused")) { photo }
        val file = Formats.read(bytes)
        assertEquals(ImportFormat.BACKUP, file.format)
        assertEquals(listOf("Family", "Close friends", "Unused"), file.labels)
        assertEquals(RICH.portable(), file.contacts.single().contact.portable())
        assertArrayEquals(photo, file.contacts.single().photo)
    }

    @Test
    fun `contacts saved before open ones existed come back hidden, and open ones stay open`() {
        val old = """{"format":"in.bipul.contacts.backup","version":1,"contacts":[{"uid":"a","given":"Asha"}]}"""
        assertTrue(Formats.read(old.toByteArray()).contacts.single().contact.hidden)
        val bytes = Formats.write(ExportFormat.JSON, listOf(RICH, RICH.copy(uid = "hidden-one", hidden = true)), emptyList()) { null }
        assertEquals(listOf(false, true), Formats.read(bytes).contacts.map { it.contact.hidden })
    }

    @Test
    fun `recognises each format from the content`() {
        val vcard = VCardWriter.write(listOf(RICH), VCardVersion.V30)
        assertEquals(ImportFormat.VCARD, Formats.read(byteArrayOf(-17, -69, -65) + vcard.toByteArray()).format)
        assertEquals(ImportFormat.LDIF, Formats.read(Ldif.write(listOf(RICH)).toByteArray()).format)
        assertEquals(ImportFormat.GOOGLE_CSV, Formats.read(GoogleCsv.write(listOf(RICH)).toByteArray()).format)
        // Outlook's "Unicode" CSV is UTF-16 with a byte-order mark.
        val outlook = OutlookCsv.write(listOf(RICH)).removePrefix("\uFEFF")
        val utf16 = byteArrayOf(-1, -2) + outlook.toByteArray(StandardCharsets.UTF_16LE)
        val read = Formats.read(utf16)
        assertEquals(ImportFormat.OUTLOOK_CSV, read.format)
        assertEquals(RICH.givenName, read.contacts.single().contact.givenName)
    }

    @Test
    fun `old Windows-1252 files decode`() {
        val csv = "Name,Phone\nJosé Müller,+34 600 000 000\n".toByteArray(charset("windows-1252"))
        assertEquals("José", Formats.read(csv).contacts.single().contact.givenName)
    }

    @Test(expected = UnreadableFileException::class)
    fun `binary files are refused`() {
        Formats.read(byteArrayOf(0x25, 0x50, 0x44, 0x46, 0, 1, 2, 0, 0, 3, 0, 0, 0, 4, 5, 0))
    }

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, text) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
