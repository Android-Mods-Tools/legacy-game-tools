package net.ryuya_dev.legacygametools

import java.io.Reader

internal const val NOTICES = "THIRD_PARTY_NOTICES.txt"
internal const val NDK_NOTICE = "LIBCXX-NOTICE.txt"

internal data class LicenseText(val asset: String, val start: Int = 0, val end: Int? = null) {
    fun read(open: (String) -> Reader): String = open(asset).use { reader ->
        val limit = end ?: return@use reader.readText()
        require(start >= 0 && limit > start)
        var remaining = start.toLong()
        while (remaining > 0) {
            val skipped = reader.skip(remaining)
            require(skipped > 0)
            remaining -= skipped
        }
        val chars = CharArray(limit - start)
        var offset = 0
        while (offset < chars.size) {
            val count = reader.read(chars, offset, chars.size - offset)
            require(count > 0)
            offset += count
        }
        chars.concatToString()
    }
}

internal data class LicenseEntry(
    val id: String,
    val title: String,
    val license: String,
    val body: LicenseText,
    val version: String = "",
    val notice: String = "",
    val reference: Boolean = false,
) {
    val isApp get() = id == "project"

    fun matches(query: String): Boolean =
        listOf(title, id, license, version).any { it.contains(query.trim(), ignoreCase = true) }
}

/** 本文の位置と帰属情報のみを保持し、画面や読み込み用の関数は保持しない。 */
internal object LicenseCatalog {
    private var cached: List<LicenseEntry>? = null

    @Synchronized
    fun load(app: String, open: (String) -> Reader): List<LicenseEntry> =
        cached?.takeIf { it.first().title == app } ?: parseLicenses(app, open).also { cached = it }
}

internal fun parseLicenses(app: String, open: (String) -> Reader): List<LicenseEntry> {
    val ranges = open("LICENSE_INDEX.tsv").useLines { lines ->
        lines.associate { row ->
            val fields = row.split('\t')
            require(fields.size == 3)
            val name = fields[0]
            val asset = if (name.startsWith("$NDK_NOTICE#")) NDK_NOTICE else NOTICES
            name to LicenseText(asset, fields[1].toInt(), fields[2].toInt())
        }
    }
    val blocks = ranges.getValue("catalog").read(open).trimEnd().split("\n\n")
    val intro = blocks.take(2).joinToString("\n\n")
    val result = mutableListOf(LicenseEntry("project", app, "MIT", LicenseText("APP_LICENSE.txt")))
    for (row in blocks.drop(2)) {
        val fields = row.lines()
        val coordinate = fields.first()
        val id = coordinate.substringBeforeLast(':')
        val version = coordinate.substringAfterLast(':')
        require(fields.size == 4 && id.contains(':') && version.isNotBlank())
        val artifact = id.substringAfter(':')
        result += LicenseEntry(
            id, if (artifact == "cxx") "LLVM libc++" else artifact,
            fields[1], ranges.getValue(fields[3]), version,
            notice = "$intro\n\n$coordinate\n${fields[1]}\n${fields[2]}",
            reference = id == "io.github.libxposed:api",
        )
    }
    require(result.size > 1)
    for ((name, text) in ranges) {
        if (text.asset == NDK_NOTICE) {
            result += LicenseEntry(name, "LLVM libc++ · ${name.substringAfter('#')}", "Notice", text)
        }
    }
    return result
}
