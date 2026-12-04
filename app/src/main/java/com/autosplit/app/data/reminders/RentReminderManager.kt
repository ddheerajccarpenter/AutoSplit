package com.autosplit.app.data.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.autosplit.app.AutoSplitApplication
import com.autosplit.app.MainActivity
import com.autosplit.app.R
import com.autosplit.app.core.currency.PaiseMath
import com.autosplit.app.core.time.PeriodFilter
import com.autosplit.app.domain.model.HouseholdDefaults
import com.autosplit.app.domain.model.MonthlyRentStatus
import com.autosplit.app.domain.model.RentPaymentStatus
import kotlinx.coroutines.flow.first
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

object RentReminderPolicy {
    val REMINDER_DAYS = listOf(1, 3, 5)

    fun isEligibleInAppPopup(
        rentStatus: MonthlyRentStatus,
        todayInHousehold: LocalDate
    ): Boolean {
        return todayInHousehold.dayOfMonth in 1..5 &&
            rentStatus.status == RentPaymentStatus.UNPAID &&
            !rentStatus.popupDismissed
    }

    /**
     * Computes future trigger times on the 1st, 3rd, and 5th at 09:00 household time.
     * Never returns past dates so a backlog is never replayed after the 5th.
     */
    fun upcomingReminderDelaysMillis(
        nowMillis: Long,
        timezoneId: String = HouseholdDefaults.TIMEZONE
    ): List<Pair<Int, Long>> {
        val zone = PeriodFilter.householdZone(timezoneId)
        val nowZoned = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone)
        val today = nowZoned.toLocalDate()
        val targetYm = if (today.dayOfMonth <= 5) YearMonth.from(today) else YearMonth.from(today).plusMonths(1)

        return REMINDER_DAYS.mapNotNull { day ->
            val targetDateTime = ZonedDateTime.of(targetYm.atDay(day), LocalTime.of(9, 0), zone)
            val delayMillis = Duration.between(nowZoned, targetDateTime).toMillis()
            if (delayMillis > 0L) day to delayMillis else null
        }
    }
}

class RentReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? AutoSplitApplication ?: return Result.failure()
        val session = app.sessionPreferences.sessionFlow.first()
        if (!session.rentRemindersEnabled) return Result.success()

        val userId = session.signedInMemberId ?: return Result.success()
        val householdId = session.householdId ?: return Result.success()

        val dao = app.database.autoSplitDao()
        val today = PeriodFilter.todayInHousehold()
        if (today.dayOfMonth !in 1..5) {
            // Never replay backlog outside 1st..5th
            return Result.success()
        }

        // Reconcile remote status when possible before delivering
        if (app.repository.isRemoteConfigured) {
            app.repository.refreshLedger(householdId, userId)
        }

        val currentYm = YearMonth.from(today).toString()
        val rentStatus = dao.getRentStatus(userId, householdId, userId, currentYm)
        if (rentStatus?.status == RentPaymentStatus.PAID.name) {
            RentReminderManager.cancelMonthReminders(applicationContext, userId, currentYm)
            return Result.success()
        }

        val amount = rentStatus?.amountPaise ?: HouseholdDefaults.MONTHLY_RENT_PER_PERSON_PAISE
        showRentNotification(applicationContext, amount, today)
        return Result.success()
    }

    private fun showRentNotification(context: Context, amountPaise: Long, today: LocalDate) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val channelId = "autosplit_rent_reminders"
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            channelId,
            "Monthly rent reminders",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Reminds you on the 1st, 3rd, and 5th when your monthly rent is unpaid."
        }
        manager.createNotificationChannel(channel)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            2001,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val monthName = today.month.name.lowercase().replaceFirstChar { it.uppercase() }
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_fa_building)
            .setContentTitle("Monthly rent due ($monthName)")
            .setContentText("Your share is ${PaiseMath.formatPaiseToRupees(amountPaise)}. Tap to mark rent paid.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(
            (today.year * 100 + today.monthValue),
            notification
        )
    }
}

object RentReminderManager {

    private fun workName(userId: String, yearMonth: String, day: Int): String =
        "rent_reminder_${userId}_${yearMonth}_day_$day"

    fun scheduleUpcomingReminders(
        context: Context,
        userId: String,
        timezoneId: String = HouseholdDefaults.TIMEZONE,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val wm = WorkManager.getInstance(context)
        val today = PeriodFilter.todayInHousehold(nowMillis, timezoneId)
        val targetYm = if (today.dayOfMonth <= 5) YearMonth.from(today) else YearMonth.from(today).plusMonths(1)

        RentReminderPolicy.upcomingReminderDelaysMillis(nowMillis, timezoneId).forEach { (day, delayMillis) ->
            val request = OneTimeWorkRequestBuilder<RentReminderWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setInputData(Data.Builder().putInt("day", day).build())
                .build()
            wm.enqueueUniqueWork(
                workName(userId, targetYm.toString(), day),
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }

    fun cancelMonthReminders(context: Context, userId: String, yearMonth: String) {
        val wm = WorkManager.getInstance(context)
        RentReminderPolicy.REMINDER_DAYS.forEach { day ->
            wm.cancelUniqueWork(workName(userId, yearMonth, day))
        }
    }
}
