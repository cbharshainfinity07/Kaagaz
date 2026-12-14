package com.kaagaz.app.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import com.kaagaz.app.R
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal object ActionHandoffs {
    val reminderStart: LocalTime = LocalTime.of(9, 0)

    fun openCalendar(context: Context, date: LocalDate): Boolean {
        val start = date.atTime(reminderStart).atZone(ZoneId.systemDefault())
        val draft = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            putExtra(CalendarContract.Events.TITLE, context.getString(R.string.action_calendar_event))
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toInstant().toEpochMilli())
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start.plusMinutes(30).toInstant().toEpochMilli())
            putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)
        }
        return launch(context, draft)
    }

    fun openUpi(context: Context, draft: UpiDraft): Boolean {
        val link = Uri.Builder().scheme("upi").authority("pay")
            .appendQueryParameter("pa", draft.id)
            .appendQueryParameter("pn", draft.payee)
            .appendQueryParameter("am", draft.amount.setScale(2).toPlainString())
            .appendQueryParameter("cu", "INR")
            .build()
        val intent = Intent(Intent.ACTION_VIEW, link)
        return try {
            if (intent.resolveActivity(context.packageManager) == null) return false
            launch(context, Intent.createChooser(intent, context.getString(R.string.action_upi_chooser)))
        } catch (_: SecurityException) {
            false
        }
    }

    fun openMessages(context: Context, phone: String, message: String): Boolean =
        launch(context, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phone, null)).apply {
            putExtra("sms_body", message)
        })

    private fun launch(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
