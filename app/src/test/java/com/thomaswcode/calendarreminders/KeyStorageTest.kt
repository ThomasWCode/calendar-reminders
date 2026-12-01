package com.thomaswcode.calendarreminders

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.thomaswcode.calendarreminders.data.KeyStorage
import com.thomaswcode.calendarreminders.data.SecretCipher
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KeyStorageTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class Turned : SecretCipher {
        var broken = false

        override fun encrypt(plain: ByteArray) = plain.reversedArray()

        override fun decrypt(sealed: ByteArray) = if (broken) error("key gone") else sealed.reversedArray()
    }

    private val cipher = Turned()

    private fun TestScope.storage(file: File) = KeyStorage(PreferenceDataStoreFactory.create(scope = backgroundScope) { file }, cipher)

    @Test
    fun keptTrimmedAndRemoved() = runTest {
        val file = File(folder.root, "s.preferences_pb")
        val storage = storage(file)
        assertFalse(storage.saved.first())
        assertNull(storage.key())
        storage.save("  made-up-key\n")
        assertTrue(storage.saved.first())
        assertEquals("made-up-key", storage.key())
        // Never as typed.
        assertFalse(file.readText(Charsets.ISO_8859_1).contains("made-up-key"))
        storage.remove()
        assertNull(storage.key())
        assertFalse(storage.saved.first())
    }

    @Test
    fun aKeyThatCannotBeReadIsNone() = runTest {
        val storage = storage(File(folder.root, "s.preferences_pb"))
        storage.save("made-up-key")
        cipher.broken = true
        assertNull(storage.key())
    }
}
