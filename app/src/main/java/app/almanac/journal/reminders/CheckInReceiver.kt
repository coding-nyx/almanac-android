package app.almanac.journal.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CheckInReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CheckInReminders.ACTION_CHECK_IN -> CheckInReminders.deliver(context, intent)
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> CheckInReminders.reschedule(context)
        }
    }
}
