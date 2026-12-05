package com.autosplit.app

import android.app.Application
import androidx.room.Room
import com.autosplit.app.data.local.db.AutoSplitDatabase
import com.autosplit.app.data.local.prefs.SessionPreferences
import com.autosplit.app.data.reminders.RentReminderManager
import com.autosplit.app.data.remote.CashfreePaymentGateway
import com.autosplit.app.data.remote.SupabaseRealtimeClient
import com.autosplit.app.data.remote.SupabaseRemoteClient
import com.autosplit.app.data.remote.UnconfiguredCashfreePaymentGateway
import com.autosplit.app.data.repository.AutoSplitRepository
import com.autosplit.app.data.sync.SyncWorker
import com.autosplit.app.data.update.AppUpdateManager

class AutoSplitApplication : Application() {

    lateinit var database: AutoSplitDatabase
        private set

    lateinit var sessionPreferences: SessionPreferences
        private set

    lateinit var supabaseClient: SupabaseRemoteClient
        private set

    lateinit var realtimeClient: SupabaseRealtimeClient
        private set

    lateinit var cashfreePaymentGateway: CashfreePaymentGateway
        private set

    lateinit var appUpdateManager: AppUpdateManager
        private set

    lateinit var repository: AutoSplitRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(
            applicationContext,
            AutoSplitDatabase::class.java,
            "autosplit.db"
        )
            .addMigrations(
                AutoSplitDatabase.MIGRATION_1_2,
                AutoSplitDatabase.MIGRATION_2_3,
                AutoSplitDatabase.MIGRATION_3_4,
                AutoSplitDatabase.MIGRATION_4_5,
                AutoSplitDatabase.MIGRATION_5_6,
                AutoSplitDatabase.MIGRATION_6_7
            )
            .build()

        sessionPreferences = SessionPreferences(applicationContext)
        supabaseClient = SupabaseRemoteClient()
        realtimeClient = SupabaseRealtimeClient()
        cashfreePaymentGateway = UnconfiguredCashfreePaymentGateway()
        appUpdateManager = AppUpdateManager()

        repository = AutoSplitRepository(
            dao = database.autoSplitDao(),
            sessionPreferences = sessionPreferences,
            authRemoteGateway = supabaseClient,
            ledgerRemoteGateway = supabaseClient,
            cashfreePaymentGateway = cashfreePaymentGateway,
            scheduleBackgroundSync = { SyncWorker.enqueue(applicationContext) },
            onRentPaidHook = { _, memberId, yearMonth ->
                RentReminderManager.cancelMonthReminders(applicationContext, memberId, yearMonth)
            },
            onRentUnpaidHook = { _, memberId, timezone ->
                RentReminderManager.scheduleUpcomingReminders(applicationContext, memberId, timezone)
            }
        )
    }
}
