package com.livesignalmap.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppModeStoreTest {
    @Test
    fun defaultsToMainAndRestoresPersistedModeAfterRecreation() {
        var stored: String? = null
        fun newStore() = AppModeStore({ stored }, { stored = it })

        assertEquals(AppMode.MAIN, newStore().selection.value.mode)
        newStore().select(AppMode.DEMO)
        assertEquals("DEMO", stored)
        val restored = newStore()
        assertEquals(AppMode.DEMO, restored.selection.value.mode)
        restored.select(AppMode.MAIN)
        assertEquals(AppMode.MAIN, newStore().selection.value.mode)
        stored = "unsupported"
        assertEquals(AppMode.MAIN, newStore().selection.value.mode)
    }
}
