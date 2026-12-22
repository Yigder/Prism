package com.prism.music.ui.support

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.prism.music.R
import com.prism.music.tr
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * A support goal (1.9.2, plan §11 item 3), shipped inside the app as `assets/support_goal.json`, beside the Supporters
 * list and read the same way: nothing is ever fetched, and Prism never asks Ko-fi. The numbers are the owner's, as of
 * [asOf] (a date like 2026-12-26). With no goal in the file, or a file that can't be read, nothing is shown.
 *
 * `{"goal": {"what": "test_phone", "raised": 0, "target": 1, "currency": "$", "asOf": "2026-01-01"}}`
 */
@Serializable
data class SupportGoal(val what: String, val raised: Double, val target: Double, val currency: String = "$", val asOf: String) {
    val reached: Boolean get() = raised >= target

    /** How full the bar is, 0 to 1. */
    val fraction: Float get() = (raised / target).coerceIn(0.0, 1.0).toFloat()

    /** The goal's name in the listener's language; null for a goal this version has no words for. */
    private val name: Int? get() = if (what == TEST_PHONE) R.string.support_goal_test_phone else null

    private val day: LocalDate? get() = runCatching { LocalDate.parse(asOf) }.getOrNull()

    private val usable: Boolean get() = name != null && day != null && target > 0 && raised >= 0 && raised.isFinite() && target.isFinite()

    /** An amount as the file gives it: "$90", or "$92.50" when it has cents. */
    private fun amount(x: Double): String =
        currency + if (x == Math.floor(x)) x.toLong().toString() else String.format(Locale.ROOT, "%.2f", x)

    /** The one line said about the goal, with the date as [locale] writes it. */
    fun line(locale: Locale): String {
        val what = tr(name!!)
        if (reached) return tr(R.string.support_goal_reached, what, amount(target))
        val date = day!!.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
        return tr(R.string.support_goal_line, what, amount(raised), amount(target), date)
    }

    @Serializable
    private data class Shipped(val goal: SupportGoal? = null)

    companion object {
        const val ASSET = "support_goal.json"
        const val TEST_PHONE = "test_phone"
        const val TAG = "support_goal"
        private val json = Json { ignoreUnknownKeys = true }

        /** The goal in [text], or null when there is none or it can't be shown. */
        fun parse(text: String): SupportGoal? = runCatching { json.decodeFromString(Shipped.serializer(), text).goal?.takeIf { it.usable } }.getOrNull()

        /** The goal shipped with this build, if there is one. */
        fun read(context: Context): SupportGoal? =
            runCatching { context.assets.open(ASSET).use { it.readBytes().decodeToString() } }.getOrNull()?.let(::parse)
    }
}

/** The goal's small quiet line and bar, under the Support Prism row. */
@Composable
fun SupportGoalLine(goal: SupportGoal, locale: Locale = Locale.getDefault()) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).testTag(SupportGoal.TAG)) {
        Text(goal.line(locale), style = MaterialTheme.typography.bodySmall, color = scheme.onSurface.copy(alpha = 0.7f))
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(scheme.onSurface.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(goal.fraction).fillMaxHeight().background(scheme.primary))
        }
    }
}
