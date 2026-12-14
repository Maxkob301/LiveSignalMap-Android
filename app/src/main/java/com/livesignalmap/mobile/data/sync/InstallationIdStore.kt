package com.livesignalmap.mobile.data.sync

import java.io.IOException
import java.util.UUID

internal class InstallationIdStore(
    private val read: () -> String?,
    private val persist: (String) -> Unit
) {
    private var installationId: String? = null

    @Synchronized
    fun get(): String {
        installationId?.let { return it }
        val saved = read()
        val id = saved ?: UUID.randomUUID().toString()
        if (!CANONICAL_UUID_V4.matches(id)) throw IOException("Invalid stored installation ID")
        if (saved == null) persist(id)
        installationId = id
        return id
    }

    private companion object {
        val CANONICAL_UUID_V4 =
            Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
    }
}
