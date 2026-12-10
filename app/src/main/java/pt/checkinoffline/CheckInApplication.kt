package pt.checkinoffline

import android.app.Application
import androidx.room.Room
import pt.checkinoffline.data.CheckInRepository
import pt.checkinoffline.data.local.CheckInDatabase
import pt.checkinoffline.data.local.Preferences
import pt.checkinoffline.data.remote.ApiFactory
import pt.checkinoffline.sync.Connectivity
import pt.checkinoffline.sync.SyncScheduler

class CheckInApplication : Application() {
    private val database by lazy { Room.databaseBuilder(this, CheckInDatabase::class.java, "checkin.db").build() }
    val repository by lazy { CheckInRepository(database) }
    val preferences by lazy { Preferences(this) }
    val apiFactory by lazy { ApiFactory() }
    val connectivity by lazy { Connectivity(this) }
    val scheduler by lazy { SyncScheduler(this) }
}
