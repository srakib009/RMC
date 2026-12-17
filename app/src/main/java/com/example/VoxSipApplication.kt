package com.example

import android.app.Application
import com.example.data.SettingsStore
import com.example.data.SipRepository
import com.example.data.VoxSipDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class VoxSipApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var repository: SipRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val database = VoxSipDatabase.getInstance(this)
        val settingsStore = SettingsStore(this)
        repository = SipRepository(this, database, settingsStore)

        appScope.launch {
            repository.autoRegisterIfEnabled()
        }
    }
}
