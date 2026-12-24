package com.groove.music

import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class GrooveApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        LastCrash.watch(this)
        cancelRemovedSunriseAlarm()
        com.groove.music.social.GroovePush.start(this)
        com.groove.music.data.remote.innertube.Region.readPhone(this)
    }

    /**
     * The sunrise alarm feature was removed. Alarms survive app updates, so clear any
     * one an older build scheduled; otherwise it would fire into a receiver that no longer exists.
     */
    private fun cancelRemovedSunriseAlarm() {
        runCatching {
            val intent = Intent().setComponent(
                ComponentName(this, "com.groove.music.player.SunriseAlarmReceiver"),
            )
            val pending = PendingIntent.getBroadcast(
                this,
                4401,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            ) ?: return
            getSystemService(AlarmManager::class.java)?.cancel(pending)
            pending.cancel()
        }
    }
}
