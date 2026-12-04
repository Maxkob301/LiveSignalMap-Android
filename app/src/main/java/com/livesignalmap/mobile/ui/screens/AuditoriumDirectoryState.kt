package com.livesignalmap.mobile.ui.screens

import com.livesignalmap.mobile.data.model.AuditoriumMapRegionDto

sealed interface AuditoriumDirectoryState {
    val mappings: List<AuditoriumMapRegionDto>

    data class Loading(
        override val mappings: List<AuditoriumMapRegionDto> = emptyList()
    ) : AuditoriumDirectoryState

    data class Loaded(
        override val mappings: List<AuditoriumMapRegionDto>
    ) : AuditoriumDirectoryState

    data class Failed(
        override val mappings: List<AuditoriumMapRegionDto>
    ) : AuditoriumDirectoryState
}

internal fun AuditoriumDirectoryState.noticeFor(regionId: String?): AuditoriumDirectoryNotice? = when {
    regionId != null && mappings.any { it.regionId == regionId } -> null
    this is AuditoriumDirectoryState.Loading -> AuditoriumDirectoryNotice.LOADING
    this is AuditoriumDirectoryState.Failed -> AuditoriumDirectoryNotice.FAILED
    regionId != null -> AuditoriumDirectoryNotice.MISSING
    else -> null
}

internal enum class AuditoriumDirectoryNotice {
    LOADING,
    FAILED,
    MISSING
}
