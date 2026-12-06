package com.github.gezimos.inkos.pocket.setup

import com.github.gezimos.inkos.pocket.PrefsReset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SetupLogicTest {
    private val hex = "a".repeat(64)

    @Test fun picksThe32BitArmApkNeverArm64() {
        val names = listOf(
            "koreader-android-arm64-v8a-v2025.10.apk", "koreader-android-arm-v2025.10.apk", "koreader-android-x86-v2025.10.apk",
            "koreader-android-x86_64-v2025.10.apk", "koreader-android-arm-v2025.10.apk.sha256", "koreader-kindle-v2025.10.zip"
        )
        assertEquals("koreader-android-arm-v2025.10.apk", KoAssets.pickArmV7(names))
    }

    @Test fun refusesWhenOnlyArm64Exists() {
        assertNull(KoAssets.pickArmV7(listOf("koreader-android-arm64-v8a-v1.apk", "koreader-android-x86-v1.apk")))
    }

    @Test fun acceptsEabiNaming() {
        assertEquals("koreader-android-armeabi-v7a-v1.apk", KoAssets.pickArmV7(listOf("koreader-android-armeabi-v7a-v1.apk", "koreader-android-arm64-v8a-v1.apk")))
    }

    @Test fun parsesGithubDigest() {
        assertEquals(hex, KoAssets.parseDigest("sha256:$hex"))
        assertNull(KoAssets.parseDigest("sha1:abc"))
        assertNull(KoAssets.parseDigest("sha256:short"))
        assertNull(KoAssets.parseDigest(null))
    }

    @Test fun parsesChecksumFiles() {
        assertEquals(hex, KoAssets.parseChecksumFile("$hex  koreader-android-arm-v1.apk\n", "koreader-android-arm-v1.apk"))
        assertEquals(hex, KoAssets.parseChecksumFile(hex, "anything.apk"))
        assertNull(KoAssets.parseChecksumFile("$hex  other.apk", "koreader-android-arm-v1.apk"))
        assertNull(KoAssets.parseChecksumFile("not a checksum", "x.apk"))
    }

    @Test fun resetKeepsProgressAndSetupState() {
        val all = setOf("text_scale", "carousel", "growth_theme", "reader_pkg", "world_seed", "recap_seen", "focus_state",
            "hub_sessions", "setup_done", "setup_step", "tour_done", "defaults_version")
        val gone = PrefsReset.keysToReset(all).toSet()
        assertEquals(setOf("text_scale", "carousel", "growth_theme", "reader_pkg"), gone)
    }
}
