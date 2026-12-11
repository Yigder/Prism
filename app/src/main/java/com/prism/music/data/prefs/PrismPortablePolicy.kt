package com.prism.music.data.prefs

/** Portable appearance subset supported on both Android and desktop. Never device layout or credentials. */
internal object PrismPortablePolicy {
    const val SCHEMA = 1
    val appearance = setOf("theme_mode", "glass_kind", "glass_frost", "glass_blur", "glass_wash", "glass_highlights", "glass_shadow", "reduce_motion", "menu_tint", "menu_blur", "contrast_level")
    fun accepts(key: String, tagged: String, native: Boolean): Boolean = native && key in appearance && PrismBackupPolicy.validTagged(key, tagged) && PrismBackupPolicy.supported(key)
    fun songKey(key: String): Boolean = key.matches(Regex("ytm:[A-Za-z0-9_-]{11}"))
}
