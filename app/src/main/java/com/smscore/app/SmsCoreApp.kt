package com.smscore.app

import android.app.Application
import android.app.role.RoleManager
import com.smscore.app.data.AppDatabase
import com.smscore.app.data.ContactsRepository
import com.smscore.app.data.GuardRepository
import com.smscore.app.data.Health
import com.smscore.app.data.Prefs
import com.smscore.app.data.SmsRepository
import com.smscore.app.notify.Notifications
import com.smscore.app.sms.Recovery
import com.smscore.app.sms.RecoveryJournal
import com.smscore.app.sms.SmsSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** App-wide singletons (a small hand-written service locator). */
class SmsCoreApp : Application() {
    lateinit var db: AppDatabase private set
    lateinit var prefs: Prefs private set
    lateinit var health: Health private set
    lateinit var contacts: ContactsRepository private set
    lateinit var sms: SmsRepository private set
    lateinit var guard: GuardRepository private set
    lateinit var sender: SmsSender private set
    lateinit var notifications: Notifications private set
    lateinit var journal: RecoveryJournal private set
    lateinit var recovery: Recovery private set

    /** Background work started from receivers and the UI. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        db = AppDatabase(this)
        prefs = Prefs(this)
        health = Health(this)
        contacts = ContactsRepository(this)
        sms = SmsRepository(this, contacts, db)
        guard = GuardRepository(db, prefs, contacts, sms, health)
        notifications = Notifications(this, contacts, prefs, health)
        sender = SmsSender(this, sms, db, prefs, health)
        journal = RecoveryJournal(this)
        recovery = Recovery(this, journal, sms, guard, health, notifications)
        notifications.createChannels()
        // Replay anything a crash left in the journal.
        appScope.launch { recovery.reconcile() }
    }

    fun isDefaultSmsApp(): Boolean = runCatching {
        getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
    }.getOrDefault(false)

    companion object {
        lateinit var instance: SmsCoreApp
            private set
    }
}
