package com.soundscape.app.media

import java.net.URI

private val mediaHost = Regex(
    """val[0-9]+\.open-audio-validator\.com|""" +
    """audius-creator-[0-9]+\.theblueprint\.xyz|""" +
    """audius-content-[0-9]+\.figment\.io|""" +
    """audius-figment-[0-9]+-validator-[0-9]+\.figment\.io|""" +
    """creatornode\.audius\.co|""" +
    """cn[0-9]+\.mainnet\.audiusindex\.org|""" +
    """audius-discovery-[0-9]+\.altego\.net|""" +
    """audius-[0-9]+\.staked\.cloud|""" +
    """v\.monophonic\.digital|""" +
    """validator\.soundmaxx\.xyz|""" +
    """audius-nodes\.com|""" +
    """audius\.zeogrid\.com""",
)
private val imagePath = Regex("/content/[A-Za-z0-9]+/[0-9]+x[0-9]+\\.(jpg|png|webp)")

internal fun verifiedArtworkUrl(value: String?): String? = value?.let {
    val uri = runCatching { URI(it) }.getOrNull()
    it.takeIf {
        uri != null && uri.scheme == "https" && uri.rawAuthority?.matches(mediaHost) == true &&
            uri.rawPath?.matches(imagePath) == true && uri.rawQuery == null && uri.rawFragment == null
    }
}
