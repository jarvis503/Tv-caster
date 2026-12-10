package com.tvcaster.app.cast

enum class CastProtocol(val displayName: String) {
    GOOGLE_CAST("Google Cast"),
    DLNA("DLNA")
}

data class CastDevice(
    val id: String,
    val name: String,
    val protocol: CastProtocol
)
