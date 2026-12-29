package com.example

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.example.data.SettingsStore
import com.example.data.SipRepository
import com.example.data.VoxSipDatabase
import com.example.service.SipKeepAliveService
import com.example.sip.RegistrationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VoxSipApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: SipRepository
        private set

    private var startedActivities = 0

    /** True while any activity of the app is visible. Used to decide between the in-app and the notification call UI. */
    val isInForeground: Boolean
        get() = startedActivities > 0

    override fun onCreate() {
        super.onCreate()
        val database = VoxSipDatabase.getInstance(this)
        val settingsStore = SettingsStore(this)
        repository = SipRepository(this, database, settingsStore)

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { startedActivities++ }
            override fun onActivityStopped(activity: Activity) { if (startedActivities > 0) startedActivities-- }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })

        appScope.launch {
            repository.autoRegisterIfEnabled()
        }

        // Background connection follows the account: it starts when the account connects and stops
        // only when the user disconnects it.
        appScope.launch {
            var wasActive = false
            repository.registrationStatus.collect { status ->
                val active = status.state != RegistrationState.OFFLINE
                if (active && !wasActive) {
                    SipKeepAliveService.setWanted(this@VoxSipApplication, true)
                    SipKeepAliveService.start(this@VoxSipApplication)
                } else if (!active && wasActive) {
                    SipKeepAliveService.setWanted(this@VoxSipApplication, false)
                    SipKeepAliveService.stop(this@VoxSipApplication)
                }
                wasActive = active
            }
        }
    }
}
