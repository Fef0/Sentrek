package app.sentrek.update

/** Version names and the release file for this phone's build. */
object Versions {
    /** A version as numbers, and the beta's number when it is one ("0.33.0-beta.2": 2). */
    class Version(val numbers: List<Int>, val beta: Int?)

    /** "v0.27.0", "0.27.0" or "0.28.0-beta.1"; null for anything else. */
    fun parse(name: String): Version? {
        val text = name.trim().removePrefix("v")
        val main = text.substringBefore('-')
        val beta = if ('-' in text) {
            val suffix = text.substringAfter('-')
            if (!suffix.startsWith(BETA)) return null
            suffix.removePrefix(BETA).toIntOrNull()?.takeIf { it >= 0 } ?: return null
        } else {
            null
        }
        val numbers = main.split('.').map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }
        return Version(numbers, beta)
    }

    /** A test version, published before the release it leads to. */
    fun isBeta(name: String): Boolean = parse(name)?.beta != null

    /**
     * Whether [candidate] comes after [current]: 0.27.0 after 0.26.3, 0.26.10 after 0.26.9; a
     * beta before the version it leads to: 0.28.0-beta.1, 0.28.0-beta.2, then 0.28.0.
     */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parse(candidate) ?: return false
        val b = parse(current) ?: return false
        for (i in 0 until maxOf(a.numbers.size, b.numbers.size)) {
            val x = a.numbers.getOrElse(i) { 0 }
            val y = b.numbers.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return when {
            a.beta == null -> b.beta != null
            b.beta == null -> false
            else -> a.beta > b.beta
        }
    }

    private const val BETA = "beta."

    /**
     * The release file with the same CPU type as the installed APK, from the last digit of its
     * version code (see app/build.gradle.kts): Sentrek-0.27.0-arm64.apk.
     */
    fun assetName(version: String, installedCode: Long): String? {
        val cpu = when ((installedCode % 10).toInt()) {
            0 -> "universal"
            1 -> "armv7"
            2 -> "arm64"
            4 -> "x86_64"
            else -> return null
        }
        return "Sentrek-${version.trim().removePrefix("v")}-$cpu.apk"
    }

    /**
     * What a release changes, from its notes: the list it starts with ("- …"), as written,
     * without the markdown marks. The paragraphs after it (how to install) are left out.
     */
    fun changes(notes: String?): List<String> = notes.orEmpty().lines()
        .map { it.trim() }
        .filter { it.startsWith("- ") || it.startsWith("* ") }
        .map { it.drop(2).replace("**", "").replace("`", "").trim() }
        .filter { it.isNotEmpty() }
}
