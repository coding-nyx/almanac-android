package app.almanac.journal.vault

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultCryptoContractTest {

    private fun seq(start: Int, len: Int): ByteArray =
        ByteArray(len) { i -> ((start + i) and 0xff).toByte() }

    @Test
    fun matchesWebCryptoCanonicalGoldenVectorVerbatim() {
        val created = VaultCrypto.createVaultKeyring(
            passphrase = "almanac-golden-pass",
            iterations = 210_000,
            vmkBytes = seq(0x10, 32),
            salt = seq(0x00, 16),
            vmkNonce = seq(0x40, 12),
            keyCheckNonce = seq(0x50, 12),
            recoveryKey = "ABCD-EFGH-JKLM-NPQR-STUV-WXYZ-2345-6789",
            recoverySalt = seq(0x60, 16),
            recoveryNonce = seq(0x70, 12),
        )

        assertEquals(
            "FvFV1s1x0joqVTWQCIC1DM4z1WCP+DI2F6/Pb4ufTXC7YCn0OI7Q9VwFb3QVrP1u",
            created.keyring.wrappedVmkB64,
        )
        assertEquals(
            "MCJ4TJn2BMcytL6jJVlEaEjUhaJ+y/6tJ1/c+tFuoFsqjX4=",
            created.keyring.keyCheckB64,
        )
        assertEquals(
            "By1doe/8jkZB9GZjicuSzwr9edI7B7ynQTex6STkK9+qeG1Xl5+PMiLtJOvZtPf2",
            created.keyring.recoveryWrappedVmkB64,
        )

        val itemId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        val envelope = VaultCrypto.encryptVaultItem(
            vmk = created.vmk,
            itemId = itemId,
            plaintext = VaultItemPlaintext(
                title = "Passport",
                issuer = "India",
                identifier = "Z1234567",
                fields = listOf(VaultField(label = "Expiry", value = "2034-05-01", sensitive = false)),
                notesMarkdown = "Primary travel passport",
                tags = listOf("travel", "id"),
                attachments = emptyList(),
            ),
            dek = seq(0x80, 32),
            dekNonce = seq(0x90, 12),
            itemNonce = seq(0xa0, 12),
        )

        assertEquals(
            "kq4d4xQ3ZP64K/UEmCF7ts9LJnuEUjSq4UOBzqwLom7KzB3qRIzIIHEMzrmtd4uQ",
            envelope.wrappedDekB64,
        )
        assertEquals(
            "ey0EWSjM9hJETVbX93L66d9eJJ0N4fFetcX0GTr0mLKqEU/I8of4tfuXoufltlwn0AZlGdGFz9HHYbruY9eh+MLCWHI28FRlnyLPfE0BfI6Ajc8tQcAASljuHiGbEywgBtr/YWcON8EPGZ9VEavnGlia1CHOnQIoglonQvwG5pfJFZyEhgIokETymm+eCVrQMLpmwxJwIzZRm3IbS6nlKi0SBJ5lPzAWVCQVrfFv8HwnRNj1fqSJt5tto/pgCNl6yvPr6QjEgKdt8NQ0RIEjngPaFu8stsZC0TIFSjNuXhlrQ6XT",
            envelope.ciphertextB64,
        )

        val unlocked = VaultCrypto.unlockVaultKeyring("almanac-golden-pass", created.keyring)
        val recovered = VaultCrypto.unlockWithRecoveryKey("abcd-efgh-jklm-npqr-stuv-wxyz-2345-6789", created.keyring)
        assertArrayEquals(unlocked, recovered)

        val decrypted = VaultCrypto.decryptVaultItem(unlocked, itemId, envelope)
        assertEquals("Z1234567", decrypted.identifier)
        assertEquals("Passport", decrypted.title)

        // Wrong passphrase & wrong AAD itemId fail
        assertThrows(Exception::class.java) {
            VaultCrypto.unlockVaultKeyring("wrong-passphrase", created.keyring)
        }
        assertThrows(Exception::class.java) {
            VaultCrypto.decryptVaultItem(unlocked, "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", envelope)
        }

        // O(1) passphrase rotation preserves access to existing items
        val (rotatedKeyring, _) = VaultCrypto.rotatePassphrase(unlocked, created.keyring, "new-strong-pass")
        val unlockedNew = VaultCrypto.unlockVaultKeyring("new-strong-pass", rotatedKeyring)
        assertEquals("Passport", VaultCrypto.decryptVaultItem(unlockedNew, itemId, envelope).title)

        // Encrypted attachment round-trip + tamper check
        val plainBytes = "PDF-BYTES-SECRET".toByteArray(Charsets.UTF_8)
        val encBlob = VaultCrypto.encryptVaultBlob(plainBytes)
        val decBlob = VaultCrypto.decryptVaultBlob(encBlob.ciphertext, encBlob.keyB64, encBlob.nonceB64, encBlob.sha256)
        assertArrayEquals(plainBytes, decBlob)
        assertThrows(IllegalArgumentException::class.java) {
            VaultCrypto.decryptVaultBlob(encBlob.ciphertext, encBlob.keyB64, encBlob.nonceB64, "0".repeat(64))
        }
    }

    @Test
    fun sessionManagerAutoLocksAfterIdleTimeoutAndClearsVmk() {
        var now = 1_000L
        val session = VaultSessionManager(
            context = null,
            idleTimeoutMs = 5_000L,
            clockMs = { now },
        )
        assertFalse(session.state.value.isUnlocked)
        assertNull(session.currentVmk())

        session.setUnlockedVmk(seq(0x20, 32))
        assertTrue(session.state.value.isUnlocked)
        assertNotNull(session.currentVmk())

        now += 6_000L
        assertNull(session.currentVmk())
        assertFalse(session.state.value.isUnlocked)
    }
}
