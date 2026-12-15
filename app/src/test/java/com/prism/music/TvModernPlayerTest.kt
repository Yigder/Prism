package com.prism.music

import com.prism.music.data.prefs.AppSettings
import com.prism.music.data.prefs.TvPrefs
import org.junit.Assert.assertFalse
import org.junit.Test

/** The TV player's Modern layout is a choice in Settings → Player; the player as it comes stays the default. */
class TvModernPlayerTest {
    @Test fun thePlayerAsItComesUnlessPicked() {
        assertFalse(TvPrefs().modernPlayer)
        assertFalse(AppSettings().tv.modernPlayer)
    }
}
