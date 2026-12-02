package com.smscore.app

import android.app.Application
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import com.smscore.app.data.AppDatabase
import com.smscore.app.data.BackupRepository
import com.smscore.app.data.ContactsRepository
import com.smscore.app.data.GuardRepository
import com.smscore.app.data.Health
import com.smscore.app.data.Prefs
import com.smscore.app.data.SmsRepository
import com.smscore.app.notify.Notifications
import com.smscore.app.sms.DirectBoot
import com.smscore.app.sms.Recovery
import com.smscore.app.sms.RecoveryJournal
import com.smscore.app.sms.SmsSender
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * App-wide singletons (a small hand-written service locator).
 *
 * Direct Boot (V0.3): the process can start before the first unlock after a reboot,
 * when only device-protected storage exists. Then only [health] and [lockedJournal]
 * are available; everything else is created by [ensureReady] once the user unlocks.
 * Code that may run while locked (SMS/MMS receivers, boot receiver) must call
 * [ensureReady] and take the Direct Boot path when it returns false.
 */
class SmsCoreApp : Application() {
    lateinit var db: AppDatabase private set
    lateinit var prefs: Prefs private set
    lateinit var health: Health private set
    lateinit var contacts: ContactsRepository private set
    lateinit var sms: SmsRepository private set
    lateinit var guard: GuardRepository private set
    lateinit var scheduler: com.smscore.app.sms.ScheduledSender private set
    lateinit var trash: com.smscore.app.data.TrashRepository private set
    lateinit var sender: SmsSender private set
    lateinit var notifications: Notifications private set
    lateinit var journal: RecoveryJournal private set
    lateinit var lockedJournal: RecoveryJournal private set
    lateinit var recovery: Recovery private set
    lateinit var backup: BackupRepository private set
    lateinit var mms: com.smscore.app.mms.MmsManager private set

    @Volatile private var ready = false

    /** Background work started from receivers and the UI. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (ensureReady()) runCatching { unregisterReceiver(this) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        health = Health(this)
        // V0.9: remember crashes (type and SMS Core frame only) for Diagnostics, then let Android handle them.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { health.crash(e) }
            previous?.uncaughtException(t, e)
        }
        lockedJournal = DirectBoot.journal(this)
        runCatching { Notifications.createChannels(this) }
        if (!ensureReady()) {
            // Started before the first unlock: finish setting up when the user unlocks.
            val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
            if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(unlockReceiver, filter, RECEIVER_NOT_EXPORTED)
            else registerReceiver(unlockReceiver, filter)
        }
    }

    /** True when the user is unlocked and all components exist. Safe to call from any thread. */
    fun ensureReady(): Boolean {
        if (ready) return true
        if (!DirectBoot.isUnlocked(this)) return false
        synchronized(this) {
            if (ready) return true
            health.mergeLegacy(this)
            db = AppDatabase(this)
            prefs = Prefs(this)
            contacts = ContactsRepository(this)
            contacts.loadNicknames = { db.nicknames().mapValues { it.value.second } }
            db.onNicknamesChanged = { contacts.invalidateNicknames() }
            sms = SmsRepository(this, contacts, db)
            trash = com.smscore.app.data.TrashRepository(contentResolver, db, sms, health)
            guard = GuardRepository(db, prefs, contacts, sms, health, trash, filesDir)
            getSharedPreferences("migrations", MODE_PRIVATE).let { m ->
                if (!m.getBoolean("silent_templates_081", false)) {
                    runCatching { guard.makeTemplateRulesSilent() }
                    m.edit().putBoolean("silent_templates_081", true).apply()
                }
                // V1.8: template rules follow the owner's levels (High silent, Medium notify, Low inbox silent).
                // V1.8 test builds could count the same message many times; start the model fresh once.
                if (!m.getBoolean("model_reset_18d", false)) {
                    runCatching { guard.resetModelOnly() }
                    m.edit().putBoolean("model_reset_18d", true).apply()
                }
                if (!m.getBoolean("keyword_tiers_18c", false)) {
                    runCatching { guard.applyKeywordTiers(); guard.retireMuteRules() }
                    m.edit().putBoolean("keyword_tiers_18c", true).apply()
                }
            }
            notifications = Notifications(this, contacts, prefs, health)
            trash.onConversationsChanged = { ids -> notifications.refreshAfterDelete(ids) }
            sender = SmsSender(this, sms, db, prefs, health)
            journal = RecoveryJournal(java.io.File(filesDir, "recovery"))
            backup = BackupRepository(this, db, prefs, sms, health)
            scheduler = com.smscore.app.sms.ScheduledSender(this, db, health)
            mms = com.smscore.app.mms.MmsManager(this, health, notifications) { prefs.current.autoDownloadMms }
            recovery = Recovery(this, journal, lockedJournal, sms, guard, health, notifications, prefs, db)
            ready = true
        }
        // Replay anything a crash or the locked period left behind.
        appScope.launch { recovery.afterStartOrUnlock() }
        return true
    }

    fun isDefaultSmsApp(): Boolean = runCatching {
        getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
    }.getOrDefault(false)

    companion object {
        lateinit var instance: SmsCoreApp
            private set
    }
}
