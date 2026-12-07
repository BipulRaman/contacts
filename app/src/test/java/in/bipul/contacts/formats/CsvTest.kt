package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Relation
import `in`.bipul.contacts.data.Website
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CsvTest {

    private fun read(csv: String) = CsvImport.read(Csv.parse(csv))

    @Test
    fun `parses quoted fields with commas, quotes and line breaks, and semicolon-separated files`() {
        val rows = Csv.parse("a,\"b, c\",\"say \"\"hi\"\"\"\r\n\"multi\nline\",,x\r\n")
        assertEquals(listOf(listOf("a", "b, c", "say \"hi\""), listOf("multi\nline", "", "x")), rows)
        assertEquals(listOf(listOf("Name", "Phone"), listOf("Ana", "+34 600 000 000")), Csv.parse("\uFEFFName;Phone\nAna;+34 600 000 000\n"))
        assertEquals(listOf(listOf("x", "y")), Csv.parse("x\ty"))
    }

    @Test
    fun `writes values back exactly`() {
        val rows = listOf(listOf("plain", "with, comma", "with \"quote\"", "two\nlines", " padded "))
        assertEquals(rows, Csv.parse(Csv.write(rows)))
    }

    @Test
    fun `with names kept whole, a file's name parts are joined into First name, but a backup stays as saved`() {
        val csv = "Name Prefix,First Name,Middle Name,Last Name,Name Suffix,Phone 1 - Value\nDr,Rahul,Kumar,Sharma,PhD,+91 98765 43210\n"
        val c = Formats.read(csv.toByteArray()).withWholeNames().contacts.single().contact
        assertEquals(listOf("", "Dr Rahul Kumar Sharma, PhD", "", "", ""), listOf(c.prefix, c.givenName, c.middleName, c.familyName, c.suffix))
        val backup = JsonBackup.write(listOf(Contact(uid = "a", givenName = "Rahul", familyName = "Sharma")), emptyList(), { null })
        assertEquals("Sharma", Formats.read(backup.toByteArray()).withWholeNames().contacts.single().contact.familyName)
    }

    @Test
    fun `reads Google Contacts' CSV export`() {
        val csv = "First Name,Middle Name,Last Name,Phonetic First Name,Phonetic Middle Name,Phonetic Last Name,Name Prefix," +
            "Name Suffix,Nickname,File As,Organization Name,Organization Title,Organization Department,Birthday,Notes,Photo," +
            "Labels,E-mail 1 - Label,E-mail 1 - Value,Phone 1 - Label,Phone 1 - Value,Phone 2 - Label,Phone 2 - Value," +
            "Address 1 - Label,Address 1 - Formatted,Address 1 - Street,Address 1 - City,Address 1 - PO Box,Address 1 - Region," +
            "Address 1 - Postal Code,Address 1 - Country,Address 1 - Extended Address,Website 1 - Label,Website 1 - Value," +
            "Event 1 - Label,Event 1 - Value,Relation 1 - Label,Relation 1 - Value\n" +
            "Rahul,,Sharma,,,,,,,,Acme,Engineer,,--05-17,\"Met at, the conf\",https://lh3.example/x,* myContacts ::: Family ::: * starred," +
            "* Home,rahul@example.com,Mobile,+91 98765 43210 ::: +91 91234 56789,Work,080 4000 1234," +
            "Home,\"12 MG Road\nBengaluru\",12 MG Road,Bengaluru,,Karnataka,560001,India,,Profile,https://rahul.example," +
            "Anniversary,2015-11-20,Spouse,Priya\n"
        val result = read(csv)
        assertEquals(CsvImport.Flavor.GOOGLE, result.flavor)
        val c = result.contacts.single().contact
        assertEquals("Rahul" to "Sharma", c.givenName to c.familyName)
        assertEquals("Acme" to "Engineer", c.company to c.jobTitle)
        assertEquals("Met at, the conf", c.notes)
        assertEquals(listOf("Family"), c.labels)
        assertTrue(c.starred)
        assertEquals(Email("rahul@example.com", Labels.HOME, primary = true), c.emails.single())
        assertEquals(
            listOf(Phone("+91 98765 43210", Labels.MOBILE), Phone("+91 91234 56789", Labels.MOBILE), Phone("080 4000 1234", Labels.WORK)),
            c.phones,
        )
        assertEquals(Address(street = "12 MG Road", city = "Bengaluru", region = "Karnataka", postcode = "560001", country = "India"), c.addresses.single())
        assertEquals(Website("https://rahul.example", Labels.PROFILE), c.websites.single())
        assertEquals(listOf(Event(PartialDate(null, 5, 17), Labels.BIRTHDAY), Event(PartialDate(2015, 11, 20), Labels.ANNIVERSARY)), c.events)
        assertEquals(Relation("Priya", Labels.SPOUSE), c.relations.single())
    }

    @Test
    fun `reads Google's older CSV format`() {
        val csv = "Name,Given Name,Additional Name,Family Name,Yomi Name,Name Prefix,Short Name,Birthday,Notes,Group Membership," +
            "E-mail 1 - Type,E-mail 1 - Value,Phone 1 - Type,Phone 1 - Value,Organization 1 - Type,Organization 1 - Name,Organization 1 - Title\n" +
            "Priya Nair,Priya,,Nair,,,,1990-02-01,,* My Contacts ::: Work,* Work,priya@corp.example,Mobile,+91 90000 11111,,Globex,Manager\n"
        val c = read(csv).contacts.single().contact
        assertEquals("Priya" to "Nair", c.givenName to c.familyName)
        assertEquals(PartialDate(1990, 2, 1), c.birthday?.date)
        assertEquals(listOf("Work"), c.labels)
        assertEquals(Email("priya@corp.example", Labels.WORK, primary = true), c.emails.single())
        assertEquals(Phone("+91 90000 11111", Labels.MOBILE), c.phones.single())
        assertEquals("Globex" to "Manager", c.company to c.jobTitle)
    }

    @Test
    fun `reads Outlook's CSV export`() {
        val csv = "First Name,Middle Name,Last Name,Title,Suffix,Nickname,E-mail Address,E-mail 2 Address,Home Phone,Business Phone," +
            "Mobile Phone,Business Fax,Job Title,Department,Company,Business Street,Business City,Business State,Business Postal Code," +
            "Business Country/Region,Home Street,Home City,Birthday,Notes,Categories,Spouse,Web Page\n" +
            "John,Q,Public,Mr.,Jr.,Johnny,john@example.com,jq@work.example,555-0100,555-0101,555-0102,555-0103,Analyst,Finance,Contoso," +
            "1 Microsoft Way,Redmond,WA,98052,United States,\"221B Baker St\nFlat 2\",London,4/13/1985,Likes tea,VIP;Clients,Jane Public," +
            "https://contoso.example\n"
        val result = read(csv)
        assertEquals(CsvImport.Flavor.OUTLOOK, result.flavor)
        val c = result.contacts.single().contact
        assertEquals(listOf("Mr.", "John", "Q", "Public", "Jr."), listOf(c.prefix, c.givenName, c.middleName, c.familyName, c.suffix))
        assertEquals("Johnny", c.nickname)
        assertEquals(listOf(Email("john@example.com", Labels.HOME), Email("jq@work.example", Labels.OTHER)), c.emails)
        assertEquals(
            listOf(Phone("555-0100", Labels.HOME), Phone("555-0101", Labels.WORK), Phone("555-0102", Labels.MOBILE), Phone("555-0103", Labels.WORK_FAX)),
            c.phones,
        )
        assertEquals(listOf("Analyst", "Finance", "Contoso"), listOf(c.jobTitle, c.department, c.company))
        assertEquals(
            listOf(
                Address(street = "1 Microsoft Way", city = "Redmond", region = "WA", postcode = "98052", country = "United States", label = Labels.WORK),
                Address(street = "221B Baker St\nFlat 2", city = "London", label = Labels.HOME),
            ),
            c.addresses,
        )
        assertEquals(PartialDate(1985, 4, 13), c.birthday?.date)
        assertEquals("Likes tea", c.notes)
        assertEquals(listOf("VIP", "Clients"), c.labels)
        assertEquals(Relation("Jane Public", Labels.SPOUSE), c.relations.single())
        assertEquals(Website("https://contoso.example", Labels.HOMEPAGE), c.websites.single())
    }

    @Test
    fun `reads Thunderbird's CSV birthday columns`() {
        val csv = "First Name,Last Name,Display Name,Primary Email,Mobile Number,Birth Year,Birth Month,Birth Day,Custom 1\n" +
            "Ola,Nordmann,Ola Nordmann,ola@example.no,+47 912 34 567,1988,7,4,Skier\n"
        val c = read(csv).contacts.single().contact
        assertEquals(PartialDate(1988, 7, 4), c.birthday?.date)
        assertEquals(Phone("+47 912 34 567", Labels.MOBILE), c.phones.single())
        assertEquals("Custom 1: Skier", c.notes)
    }

    @Test
    fun `reads a hand-made sheet by the words in its headers`() {
        val csv = "Name,Mobile No.,Email ID,City,DOB,Remarks\nAmit Kumar,9876543210,amit@x.in,Patna,15/08/1992,Cousin\n"
        val c = read(csv).contacts.single().contact
        assertEquals("Amit" to "Kumar", c.givenName to c.familyName)
        assertEquals(Phone("9876543210", Labels.MOBILE), c.phones.single())
        assertEquals("amit@x.in", c.emails.single().address)
        assertEquals("Patna", c.addresses.single().city)
        assertEquals(PartialDate(1992, 8, 15), c.birthday?.date)
        assertEquals("Cousin", c.notes)
    }

    @Test
    fun `reads a list without a header by recognising numbers and emails`() {
        val contacts = read("Neha,+91 99887 76655,neha@x.in\nRavi,08012345678\n").contacts.map { it.contact }
        assertEquals(listOf("Neha", "Ravi"), contacts.map { it.givenName })
        assertEquals("+91 99887 76655", contacts[0].phones.single().number)
        assertEquals("neha@x.in", contacts[0].emails.single().address)
        assertEquals("08012345678", contacts[1].phones.single().number)
    }

    @Test
    fun `Google CSV export reads back with every field`() {
        val back = read(GoogleCsv.write(listOf(RICH))).contacts.single().contact
        // Google CSV has no uid; everything else must survive.
        assertEquals(RICH.portable().copy(uid = ""), back.portable())
    }

    @Test
    fun `Outlook CSV export reads back, with what has no column kept in the notes`() {
        val back = read(OutlookCsv.write(listOf(RICH))).contacts.single().contact
        assertEquals(listOf(RICH.prefix, RICH.givenName, RICH.middleName, RICH.familyName, RICH.suffix), listOf(back.prefix, back.givenName, back.middleName, back.familyName, back.suffix))
        assertEquals(RICH.emails.take(3).map { it.address }, back.emails.map { it.address })
        assertEquals("+91 98765 43210", back.phones.first { it.label == Labels.MOBILE }.number)
        assertEquals(listOf("Acme; Labs", "R&D", "Engineer, Senior"), listOf(back.company, back.department, back.jobTitle))
        assertEquals(RICH.labels, back.labels)
        assertEquals(Relation("Priya Sharma", Labels.SPOUSE), back.relations.single())
        // A custom-labelled number becomes Outlook's "Other Phone"; a custom relation goes in the notes.
        assertTrue(Phone("+91 99999 00000", Labels.OTHER) in back.phones)
        assertTrue(back.notes, back.notes.contains("Mentor: Mr Iyer") && back.notes.contains("Birthday: --05-17"))
    }
}
