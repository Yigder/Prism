package com.prism.music.ui.tv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.prism.music.R
import com.prism.music.container
import com.prism.music.data.prefs.FontChoice
import com.prism.music.tr
import com.prism.music.ui.theme.AppFonts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Fonts on the TV: a .ttf / .otf opened with Prism (sent with LocalSend, then Open → Prism), or picked in Settings → Text
 * size (where the TV has Android's file picker). It becomes the main font ("Your font", as the phone's) or a font for another language (Bengali, Japanese,
 * Hindi…): those draw the characters the main font doesn't have, whatever the main font is.
 */
object TvFontImport {
    /** What a font file can come as (Android names .ttf and .otf differently from one app to the next). */
    val FONT_TYPES = arrayOf(
        "font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt",
        "application/vnd.ms-opentype", "application/x-font-truetype", "application/x-font-opentype", "application/octet-stream",
    )

    /** The font file [intent] opens or shares with Prism, or null when it isn't one. */
    fun fontIn(context: Context, intent: Intent?): Uri? {
        intent ?: return null
        val uri: Uri = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND ->
                if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        } ?: return null
        if (uri.scheme != "content" && uri.scheme != "file") return null
        val type = intent.type ?: runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: ""
        val name = displayName(context, uri) ?: uri.lastPathSegment ?: ""
        val namedFont = name.endsWith(".ttf", true) || name.endsWith(".otf", true)
        val typedFont = type.startsWith("font/") || (type in FONT_TYPES && type != "application/octet-stream")
        return uri.takeIf { namedFont || typedFont }
    }

    /** Asks what [uri]'s font is for (the main font, or another language's text), then puts it to use. */
    fun offer(activity: Activity, uri: Uri) {
        val name = displayName(activity, uri)?.substringBeforeLast('.') ?: tr(R.string.font)
        android.app.AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(tr(R.string.tv_font_use_for, name))
            .setItems(arrayOf(tr(R.string.tv_font_main), tr(R.string.tv_font_language))) { _, which -> import(activity, uri, language = which == 1) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Copies [uri]'s font into Prism (the main font, or a [language] font) and uses it at once; says so, or why not. */
    fun import(context: Context, uri: Uri, language: Boolean) {
        val app = context.applicationContext
        val c = app.container
        c.scope.launch(Dispatchers.IO) {
            val r = runCatching { if (language) AppFonts.addLanguageFont(app, uri) else AppFonts.import(app, uri, AppFonts.FontSlot.APP) }
            withContext(Dispatchers.Main) {
                r.onSuccess { name ->
                    if (language) {
                        c.settings.touchFonts()
                        Toast.makeText(app, tr(R.string.tv_font_added_language, name), Toast.LENGTH_SHORT).show()
                    } else {
                        c.settings.setAppFont(name)
                        c.settings.setFontChoice(FontChoice.CUSTOM)
                        Toast.makeText(app, tr(R.string.font) + ": " + name, Toast.LENGTH_SHORT).show()
                    }
                }.onFailure { Toast.makeText(app, it.message ?: tr(R.string.that_font_couldn_t_be_used), Toast.LENGTH_LONG).show() }
            }
        }
    }

    /** Takes a font for another language away. */
    fun remove(context: Context, id: String) {
        AppFonts.removeLanguageFont(id)
        context.applicationContext.container.settings.touchFonts()
    }

    /** Tries a font for another language before the one above it. */
    fun moveUp(context: Context, id: String) {
        AppFonts.moveLanguageFontUp(id)
        context.applicationContext.container.settings.touchFonts()
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}
