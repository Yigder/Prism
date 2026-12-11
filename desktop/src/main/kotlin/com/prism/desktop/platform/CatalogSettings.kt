package com.prism.desktop.platform

/** JVM settings boundary for the canonical InnerTube client. No desktop sign-in is exposed until a secure flow exists. */
data class CatalogSettings(
    val visitorData: String = "",
    val contentCountry: String = "",
    val cookie: String = "",
    val authUser: Int = 0,
    val dataSyncId: String = "",
) {
    val isLoggedIn: Boolean get() = cookie.isNotBlank()
}

/** Sanitized diagnostics: never write raw requests, signed URLs, cookie values or account identifiers. */
internal object DesktopLog {
    fun i(tag: String, message: String) { java.util.logging.Logger.getLogger("prism.$tag").fine("Catalogue event") }
    fun w(tag: String, message: String, cause: Throwable? = null) { java.util.logging.Logger.getLogger("prism.$tag").fine("Catalogue warning") }
}
