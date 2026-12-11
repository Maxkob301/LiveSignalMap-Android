package com.livesignalmap.mobile.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppMode { MAIN, DEMO }

class AppModeStore(
    read: () -> String? = { null },
    private val persist: (String) -> Unit = {}
) {
    // Each selection has its own identity, including MAIN → DEMO → MAIN.
    class Selection internal constructor(val mode: AppMode)

    private val current = MutableStateFlow(Selection(read()?.let { stored ->
        AppMode.entries.firstOrNull { it.name == stored }
    } ?: AppMode.MAIN))
    val selection = current.asStateFlow()

    fun select(mode: AppMode) {
        if (mode == current.value.mode) return
        persist(mode.name)
        current.value = Selection(mode)
    }
}
