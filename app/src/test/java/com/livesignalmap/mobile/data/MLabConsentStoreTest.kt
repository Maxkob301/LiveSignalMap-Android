package com.livesignalmap.mobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MLabConsentStoreTest {
    @Test
    fun persistsOnlyTheNoticeVersionAndRestoresItUntilRevoked() {
        var storedVersion: Int? = null
        fun newStore() = MLabConsentStore({ storedVersion }, { storedVersion = it })

        assertFalse(newStore().isRemembered.value)
        newStore().remember()
        assertEquals(MLabConsentStore.CURRENT_NOTICE_VERSION, storedVersion)
        val restored = newStore()
        assertTrue(restored.isRemembered.value)
        restored.revoke()
        assertNull(storedVersion)
        assertFalse(newStore().isRemembered.value)
    }

    @Test
    fun rememberedConsentAppliesOnlyToTheExactNoticeVersion() {
        assertTrue(MLabConsentStore(readVersion = { 1 }, noticeVersion = 1).isRemembered.value)
        assertFalse(MLabConsentStore(readVersion = { 1 }, noticeVersion = 2).isRemembered.value)
        assertFalse(MLabConsentStore(readVersion = { 2 }, noticeVersion = 1).isRemembered.value)
    }
}
