package com.livesignalmap.mobile.data.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.UUID

class InstallationIdStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun persistsCanonicalV4BeforeReturningAndRestoresIt() {
        val file = SyncStateFile(folder.root.resolve("installation-id"))
        val store = InstallationIdStore(file::read, file::write)
        val id = store.get()
        val uuid = UUID.fromString(id)
        assertEquals(4, uuid.version())
        assertEquals(2, uuid.variant())
        assertEquals(uuid.toString(), id)
        assertEquals(id, file.read())
        assertEquals(id, store.get())
        assertEquals(id, InstallationIdStore(file::read, file::write).get())
    }

    @Test
    fun concurrentCallersOnlyPersistOneId() = runBlocking {
        var writes = 0
        val start = CompletableDeferred<Unit>()
        val store = InstallationIdStore({ null }, { writes++ })
        val callers = List(48) { async(Dispatchers.Default) { start.await(); store.get() } }
        start.complete(Unit)
        assertEquals(1, callers.awaitAll().distinct().size)
        assertEquals(1, writes)
    }

    @Test
    fun failedAtomicWriteDoesNotReturnOrCacheAnId() {
        val parent = folder.root.resolve("missing")
        val file = SyncStateFile(parent.resolve("installation-id"))
        val store = InstallationIdStore(file::read, file::write)
        assertThrows(IOException::class.java) { store.get() }
        assertNull(file.read())
        assertTrue(parent.mkdir())
        assertEquals(store.get(), file.read())
    }
}
