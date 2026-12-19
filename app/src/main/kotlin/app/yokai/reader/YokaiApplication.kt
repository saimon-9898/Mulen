package app.yokai.reader

import android.app.Application
import app.yokai.reader.data.db.YokaiDatabase
import app.yokai.reader.data.prefs.YokaiPreferences
import app.yokai.reader.data.repository.YokaiRepository
import app.yokai.reader.server.YokaiUpnpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class YokaiApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: YokaiDatabase
        private set
    lateinit var preferences: YokaiPreferences
        private set
    lateinit var repository: YokaiRepository
        private set
    lateinit var upnpServer: YokaiUpnpServer
        private set

    override fun onCreate() {
        super.onCreate()
        database = YokaiDatabase.getInstance(this)
        preferences = YokaiPreferences(this)
        repository = YokaiRepository(this, database.yokaiDao(), preferences)
        upnpServer = YokaiUpnpServer(this, repository)

        applicationScope.launch {
            repository.ensureSeeded()
            if (preferences.autoStartServerFlow.first()) {
                val port = preferences.serverPortFlow.first()
                upnpServer.start(port)
            }
        }
    }
}
