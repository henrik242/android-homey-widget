package no.synth.homeywidget.ui

import android.content.Context
import no.synth.homeywidget.R
import no.synth.homeywidget.homey.HomeyError

/** A plain-language explanation of [this], for a person rather than a log. */
fun HomeyError.text(context: Context): String = when (kind) {
    HomeyError.Kind.KEY_UNREADABLE -> context.getString(R.string.error_key_unreadable)
    HomeyError.Kind.NO_CONNECTION -> context.getString(R.string.error_no_connection)
    HomeyError.Kind.UNAUTHORIZED -> context.getString(R.string.error_unauthorized)
    HomeyError.Kind.FORBIDDEN -> context.getString(R.string.error_forbidden)
    HomeyError.Kind.NOT_FOUND -> context.getString(R.string.error_not_found)
    HomeyError.Kind.TIMEOUT -> context.getString(R.string.error_timeout)
    HomeyError.Kind.UNREACHABLE -> context.getString(R.string.error_unreachable)
    HomeyError.Kind.OTHER -> context.getString(R.string.error_other, detail.orEmpty())
}

/** A few words for the widget header. */
fun HomeyError.shortText(context: Context): String = when (kind) {
    HomeyError.Kind.KEY_UNREADABLE, HomeyError.Kind.UNAUTHORIZED -> context.getString(R.string.error_short_key)
    HomeyError.Kind.FORBIDDEN -> context.getString(R.string.error_short_forbidden)
    HomeyError.Kind.NOT_FOUND -> context.getString(R.string.error_short_not_found)
    else -> context.getString(R.string.error_short_offline)
}
