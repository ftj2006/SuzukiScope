package com.suzukiscope.core.changelog

/** One release in CHANGELOG.md: "## 1.6.36-alpha (101)" and its "- " bullets. */
data class ChangelogEntry(val versionName: String, val versionCode: Int, val bullets: List<String>)

object Changelog {
    private val HEADING = Regex("""^##\s+(\S+)\s+\((\d+)\)\s*$""")

    /** Every release in the file, in file order (newest first). Lines that aren't headings or bullets are ignored. */
    fun parse(markdown: String): List<ChangelogEntry> {
        val entries = ArrayList<ChangelogEntry>()
        var name: String? = null
        var code = 0
        var bullets = ArrayList<String>()
        fun flush() {
            name?.let { entries += ChangelogEntry(it, code, bullets) }
        }
        for (raw in markdown.lines()) {
            val line = raw.trim()
            val heading = HEADING.matchEntire(line)
            when {
                heading != null -> {
                    flush()
                    name = heading.groupValues[1]
                    code = heading.groupValues[2].toInt()
                    bullets = ArrayList()
                }
                line.startsWith("## ") -> {
                    // Some other section: stop collecting bullets until the next release heading.
                    flush()
                    name = null
                }
                name != null && line.startsWith("- ") -> bullets += line.removePrefix("- ").trim()
            }
        }
        flush()
        return entries
    }

    /** Releases after [installedCode] up to and including [availableCode], newest first: what an update brings. */
    fun since(entries: List<ChangelogEntry>, installedCode: Int, availableCode: Int): List<ChangelogEntry> =
        entries.filter { it.versionCode in (installedCode + 1)..availableCode }.sortedByDescending { it.versionCode }

    /** Releases published after [installedCode], newest first, whether or not Google Play offers them yet. */
    fun newerThan(entries: List<ChangelogEntry>, installedCode: Int): List<ChangelogEntry> =
        since(entries, installedCode, Int.MAX_VALUE)
}
