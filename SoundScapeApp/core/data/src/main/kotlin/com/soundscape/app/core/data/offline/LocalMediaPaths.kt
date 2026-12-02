package com.soundscape.app.core.data.offline

import com.soundscape.app.core.domain.model.MediaReference

internal fun List<MediaReference>.localPaths() = map { localPath(it.value) }

internal fun localPath(value: String): String {
    require(safeLocalPath(value))
    return value
}

internal fun safeLocalPath(value: String) = value.isNotEmpty() && value.split('/').all { part ->
    part.isNotEmpty() && part != "." && part != ".." && part.all { it.isLetterOrDigit() || it in "._-" }
}
