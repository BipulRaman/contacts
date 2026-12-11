package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Contact
import java.time.LocalDate

/** What an import found in a file. */
enum class ImportFormat { VCARD, GOOGLE_CSV, OUTLOOK_CSV, CSV, EXCEL, LDIF, BACKUP }

class ImportFile(val format: ImportFormat, val contacts: List<ParsedContact>, val labels: List<String> = emptyList()) {
    /** Every name kept whole in the first name (Settings → "Full name in First name"); a backup's stay as they were saved. */
    fun withWholeNames(): ImportFile =
        if (format == ImportFormat.BACKUP) this else ImportFile(format, contacts.map { it.withWholeName() }, labels)
}

/** The file isn't a contacts file the app can read. */
class UnreadableFileException : Exception("Not a contacts file")

/** A backup saved by a newer version of the app, in a format this one may not read in full. */
class NewerBackupException : Exception("Saved by a newer version of Private Contacts")

enum class ExportFormat(val extension: String, val mimeType: String, private val namePart: String) {
    VCARD("vcf", "text/x-vcard", ""),
    VCARD_4("vcf", "text/x-vcard", "-vcard4"),
    VCARD_21("vcf", "text/x-vcard", "-vcard21"),
    GOOGLE_CSV("csv", "text/csv", "-google"),
    OUTLOOK_CSV("csv", "text/csv", "-outlook"),
    EXCEL("xlsx", Xlsx.MIME_TYPE, ""),
    LDIF("ldif", "application/octet-stream", ""),
    JSON("json", "application/json", "-backup"),
    ;

    /** contacts-2026-12-06.vcf, contacts-google-2026-12-06.csv… */
    fun fileName(date: LocalDate = LocalDate.now()) = "contacts$namePart-$date.$extension"
}

/** Reads any supported contacts file (the format is recognised from its content) and writes them all. */
object Formats {

    fun read(bytes: ByteArray): ImportFile {
        if (Xlsx.isXlsx(bytes)) return ImportFile(ImportFormat.EXCEL, CsvImport.read(Xlsx.readRows(bytes)).contacts)
        val text = TextDecoding.decode(bytes)
        if ('\u0000' in text) throw UnreadableFileException() // Binary: an image, a PDF, an archive…
        val start = text.trimStart()
        return when {
            text.contains("BEGIN:VCARD", ignoreCase = true) -> ImportFile(ImportFormat.VCARD, VCardReader.read(text))
            start.startsWith("{") || start.startsWith("[") -> JsonBackup.read(start)
            isLdif(start) -> ImportFile(ImportFormat.LDIF, Ldif.read(text))
            else -> {
                val result = CsvImport.read(Csv.parse(text))
                val format = when (result.flavor) {
                    CsvImport.Flavor.GOOGLE -> ImportFormat.GOOGLE_CSV
                    CsvImport.Flavor.OUTLOOK -> ImportFormat.OUTLOOK_CSV
                    CsvImport.Flavor.OTHER -> ImportFormat.CSV
                }
                ImportFile(format, result.contacts)
            }
        }
    }

    private fun isLdif(text: String): Boolean {
        val first = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return false
        return first.startsWith("dn:", ignoreCase = true) || first.startsWith("version:", ignoreCase = true)
    }

    fun write(format: ExportFormat, contacts: List<Contact>, labels: List<String>, photo: (Contact) -> ByteArray?): ByteArray =
        when (format) {
            ExportFormat.VCARD -> VCardWriter.write(contacts, VCardVersion.V30, photo).toByteArray()
            ExportFormat.VCARD_4 -> VCardWriter.write(contacts, VCardVersion.V40, photo).toByteArray()
            ExportFormat.VCARD_21 -> VCardWriter.write(contacts, VCardVersion.V21, photo).toByteArray()
            ExportFormat.GOOGLE_CSV -> GoogleCsv.write(contacts).toByteArray()
            ExportFormat.OUTLOOK_CSV -> OutlookCsv.write(contacts).toByteArray()
            ExportFormat.EXCEL -> Xlsx.write(GoogleCsv.rows(contacts))
            ExportFormat.LDIF -> Ldif.write(contacts).toByteArray()
            ExportFormat.JSON -> JsonBackup.write(contacts, labels, photo).toByteArray()
        }
}
