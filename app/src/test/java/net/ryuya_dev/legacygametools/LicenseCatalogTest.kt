package net.ryuya_dev.legacygametools

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenseCatalogTest {

    private fun open(name: String) =
        File("build/generated/licenseAssets", name).takeIf { it.exists() }
            ?.bufferedReader() ?: File("src/main/assets", name).bufferedReader()

    @Test
    fun generatedEntriesMatchEveryComponentAndItsFullText() {
        val entries = parseLicenses("App", ::open)
        assertEquals(File("../LICENSE").readText(), entries.first().body.read(::open))
        val rows = File("../third_party/components.tsv").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }
        rows.forEach { row ->
            val fields = row.split('\t')
            val entry = entries.single { "${it.id}:${it.version}" == fields[0] }
            assertEquals(fields[1], entry.license)
            assertEquals(File("../third_party", fields[2]).readText(), entry.body.read(::open))
            assertTrue(entry.notice.contains(fields.last()))
        }
        val parts = entries.filter { it.id.startsWith("LIBCXX-NOTICE.txt#") }
        assertEquals(open(NDK_NOTICE).use { it.readText() }, parts.joinToString("") { it.body.read(::open) })
        assertTrue(parts.all { it.body.read(::open).length <= 180_000 })
        assertTrue(entries.single { it.reference }.id.endsWith(":api"))
    }

    @Test
    fun listReadsOnlyTheIndexAndPreambleAndSharesApacheText() {
        val reads = mutableListOf<String>()
        val entries = LicenseCatalog.load("Catalog") { name ->
            reads.add(name)
            open(name)
        }
        assertEquals(listOf("LICENSE_INDEX.tsv", NOTICES), reads)
        assertTrue(entries === LicenseCatalog.load("Catalog") { error("再読み込み") })
        val flatbuffers = entries.single { it.id == "com.google.flatbuffers:flatbuffers-java" }
        val material = entries.single { it.id == "com.google.android.material:material" }
        assertTrue(flatbuffers.body === material.body)
        assertTrue(flatbuffers.notice.contains("google/flatbuffers"))
        assertTrue(flatbuffers.notice != material.notice)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidIndex() {
        parseLicenses("App") { "incomplete".reader() }
    }

    @Test
    fun searchIncludesNameIdentifierAndLicense() {
        val item = LicenseEntry("org.example:service", "Client", "Apache-2.0", LicenseText("text"))
        assertTrue(item.matches(" client "))
        assertTrue(item.matches("EXAMPLE"))
        assertTrue(item.matches("apache"))
        assertTrue(!item.matches("text"))
    }
}
