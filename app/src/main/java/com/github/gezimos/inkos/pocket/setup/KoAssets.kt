package com.github.gezimos.inkos.pocket.setup

/** Pure asset selection and checksum parsing (no Android types, unit tested). */
object KoAssets {
    /** Picks the 32-bit ARM Android APK (armeabi-v7a). Never arm64, x86 or RISC-V. */
    fun pickArmV7(names: List<String>): String? {
        val bad = listOf("arm64", "aarch64", "x86", "riscv", "mips")
        val apks = names.filter { it.endsWith(".apk", true) && it.contains("android", true) }
            .filter { n -> bad.none { n.contains(it, true) } }
            .filter { Regex("(^|[-_.])arm(eabi)?(-?v7a?)?([-_.]|$)", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        // Prefer the plain "koreader-android-arm-v….apk" over variants (fdroid, debug).
        return apks.sortedWith(compareBy({ it.contains("fdroid", true) || it.contains("debug", true) }, { it.length })).firstOrNull()
    }

    /** GitHub's `digest` field looks like "sha256:<hex>". */
    fun parseDigest(d: String?): String? {
        val m = Regex("^sha256:([0-9a-fA-F]{64})$").matchEntire(d?.trim() ?: return null) ?: return null
        return m.groupValues[1].lowercase()
    }

    /** A `.sha256` sidecar holds "<hex>  <filename>" (or just the hex). */
    fun parseChecksumFile(text: String, fileName: String): String? {
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val m = Regex("^([0-9a-fA-F]{64})(?:\\s+\\*?(.+))?$").matchEntire(line) ?: return@forEach
            val target = m.groupValues[2]
            if (target.isEmpty() || target.substringAfterLast('/') == fileName) return m.groupValues[1].lowercase()
        }
        return null
    }

}
