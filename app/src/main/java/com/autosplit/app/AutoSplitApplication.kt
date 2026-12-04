package com.autosplit.app

import android.app.Application
import androidx.room.Room
import com.autosplit.app.data.local.db.AutoSplitDatabase
import com.autosplit.app.data.local.prefs.SessionPreferences
import com.autosplit.app.data.remote.AuthRemoteGateway
import com.autosplit.app.data.remote.CashfreePaymentGateway
import com.autosplit.app.data.remote.LedgerRemoteGateway
import com.autosplit.app.data.remote.UnconfiguredAuthRemoteGateway
import com.autosplit.app.data.remote.UnconfiguredCashfreePaymentGateway
import com.autosplit.app.data.remote.UnconfiguredLedgerRemoteGateway
import com.autosplit.app.data.repository.AutoSplitRepository
import com.autosplit.app.data.sync.SyncWorker

class AutoSplitApplication : Application() {

    lateinit var database: AutoSplitDatabase
        private set

    lateinit var sessionPreferences: SessionPreferences
        private set

    lateinit var authRemoteGateway: AuthRemoteGateway
        private set

    lateinit var ledgerRemoteGateway: LedgerRemoteGateway
        private set

    lateinit var cashfreePaymentGateway: CashfreePaymentGateway
        private set

    lateinit var repository: AutoSplitRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(
            applicationContext,
            AutoSplitDatabase::class.java,
            "autosplit.db"
        ).build()

        sessionPreferences = SessionPreferences(applicationContext)
        authRemoteGateway = UnconfiguredAuthRemoteGateway()
        ledgerRemoteGateway = UnconfiguredLedgerRemoteGateway()
        cashfreePaymentGateway = UnconfiguredCashfreePaymentGateway()

        repository = AutoSplitRepository(
            dao = database.autoSplitDao(),
            sessionPreferences = sessionPreferences,
            authRemoteGateway = authRemoteGateway,
            ledgerRemoteGateway = ledgerRemoteGateway,
            cashfreePaymentGateway = cashfreePaymentGateway,
            scheduleBackgroundSync = { SyncWorker.enqueue(applicationContext) }
        )
    }
}
