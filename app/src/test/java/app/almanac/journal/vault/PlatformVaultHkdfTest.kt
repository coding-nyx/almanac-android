package app.almanac.journal.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.util.Base64

class PlatformVaultHkdfTest {
    private val rootVmk = Base64.getDecoder().decode("AQIDBAUGBwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyA=")
    private val fixedIv = Base64.getDecoder().decode("oKGio6Slpqeoqaqr")

    @Test
    fun matchesWebCryptoGoldenVectorBitForBit() {
        val derived = PlatformVaultHkdf.deriveModuleKey(rootVmk, "journal")
        val derivedHex = derived.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(
            "da91be46ca170889773393da827d43a2221c9a9029adc0f56186f671be4aae62",
            derivedHex,
        )

        val webEnvelope = PlatformVaultEnvelope(
            v = 2,
            module = "journal",
            iv = "oKGio6Slpqeoqaqr",
            ct = "n3mMQQWl9UyA7YOuxkh8WBitwIJo9fphr9KTTMHkKdIKKP3xIByyWeb+W4caoY146wSX",
        )
        assertEquals(
            "Almanac cross-platform vault vector",
            PlatformVaultHkdf.decrypt(rootVmk, "journal", "entry-42", webEnvelope),
        )

        val reEncrypted = PlatformVaultHkdf.encrypt(
            rootVmk = rootVmk,
            moduleId = "journal",
            aad = "entry-42",
            plaintext = "Almanac cross-platform vault vector",
            ivOverride = fixedIv,
        )
        assertEquals(webEnvelope.ct, reEncrypted.ct)
    }

    @Test
    fun rejectsCrossModuleDecryptionEvenWhenTagSpoofed() {
        val journalEnv = PlatformVaultHkdf.encrypt(
            rootVmk = rootVmk,
            moduleId = "journal",
            aad = "entry-42",
            plaintext = "Private journal entry",
        )

        assertThrows(Exception::class.java) {
            PlatformVaultHkdf.decrypt(rootVmk, "sapphire", "entry-42", journalEnv)
        }
        assertThrows(Exception::class.java) {
            PlatformVaultHkdf.decrypt(
                rootVmk,
                "sapphire",
                "entry-42",
                journalEnv.copy(module = "sapphire"),
            )
        }
    }
}
