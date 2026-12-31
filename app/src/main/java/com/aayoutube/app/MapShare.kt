package com.aayoutube.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

/** The way from "share my map" to [RunningMap]: a note on the phone, Android's own question, a service that Android wants. */
internal object MapShare {
    private const val CHANNEL = "aay_map_card"
    private const val ASK_ID = 105
    const val SHARING_ID = 106
    private var noted = false

    fun askIntent(context: Context): Intent =
        Intent(context, MapShareActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun builder(context: Context): NotificationCompat.Builder {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Map card in the car", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(context, CHANNEL).setSmallIcon(com.aayoutube.app.R.drawable.ic_stat_app)
            .setOnlyAlertOnce(true).setCategory(NotificationCompat.CATEGORY_STATUS)
    }

    /** The question can only be answered on the phone, and Android lets no app open it from the car. */
    fun ask(context: Context) {
        RunningMap.log("asks on the phone for a map to share")
        val open = PendingIntent.getActivity(context, 1, askIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        runCatching {
            context.getSystemService(NotificationManager::class.java).notify(ASK_ID, builder(context)
                .setContentTitle("Show your map over the video")
                .setContentText("Tap, then pick Google Maps or Waze")
                .setContentIntent(open).setAutoCancel(true).build())
            noted = true
        }.onFailure { RunningMap.log("the phone shows no note: ${it.javaClass.simpleName}") }
    }

    /** The note goes with the video: a tap on it later would open a map for nothing. One that was swiped away is a no. */
    fun askNoMore(context: Context) {
        if (!noted) return
        noted = false
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.activeNotifications.none { it.id == ASK_ID }) RunningMap.answered.value = true
        manager.cancel(ASK_ID)
        RunningMap.log("the phone's note is gone, answered=${RunningMap.answered.value}")
    }

    /** The switch is off: nothing of it is left running or asked. */
    fun off(context: Context) {
        RunningMap.stop("switched off")
        askNoMore(context)
        RunningMap.forgetAnswers()
    }

    fun sharing(context: Context): Notification {
        val stop = PendingIntent.getService(context, 2, Intent(context, MapShareService::class.java).setAction(MapShareService.STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return builder(context).setContentTitle("Your map is ready for the car's screen")
            .setContentText("Keep it open on the phone. Locking the phone ends it.")
            .setOngoing(true).addAction(0, "Stop", stop)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE).build()
    }

    /** One app, not the whole screen. Android 17 can leave the other choice out and say what is wanted. */
    @RequiresApi(34)
    fun question(context: Context): Intent {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        if (Build.VERSION.SDK_INT < 37) return manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
        return runCatching {
            manager.createScreenCaptureIntent(MediaProjectionConfig.Builder()
                .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_APP, true)
                .setSourceEnabled(MediaProjectionConfig.PROJECTION_SOURCE_DISPLAY, false)
                .setInitiallySelectedSource(MediaProjectionConfig.PROJECTION_SOURCE_APP)
                .build())
        }.getOrElse { manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice()) }
    }
}

/** Has no picture of its own: it only carries Android's question. */
class MapShareActivity : ComponentActivity() {
    private val answer = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK || data == null) RunningMap.log("sharing refused or closed")
        else {
            RunningMap.log("sharing granted")
            runCatching {
                ContextCompat.startForegroundService(this, Intent(this, MapShareService::class.java).putExtra(MapShareService.DATA, data))
            }.onFailure { RunningMap.log("sharing can't start: ${it.javaClass.simpleName}") }
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return // the question is still open, or its answer is on the way
        if (Build.VERSION.SDK_INT < 34 ||
            !MapCardPolicy.mayOpenQuestion(Features.current.mapCard, RunningMap.carVideo.owner.value != null, RunningMap.supported)) {
            RunningMap.log("sharing not asked: no video on the car's screen")
            Toast.makeText(this, "Play a video on the car's screen first", Toast.LENGTH_SHORT).show()
            return finish()
        }
        RunningMap.answered.value = true
        RunningMap.log("sharing asked")
        runCatching { answer.launch(MapShare.question(this)) }.onFailure {
            RunningMap.log("Android has no such question: ${it.javaClass.simpleName}")
            finish()
        }
    }
}

/** Android shares an app's window only with an app that has a foreground service of this kind. */
class MapShareService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val data = intent?.let { IntentCompat.getParcelableExtra(it, DATA, Intent::class.java) }
        if (intent?.action == STOP || data == null || Build.VERSION.SDK_INT < 34) {
            RunningMap.stop("asked on the phone", byUser = true)
            stopSelf()
            return START_NOT_STICKY
        }
        runCatching {
            startForeground(MapShare.SHARING_ID, MapShare.sharing(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            val granted = checkNotNull(getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, data))
            RunningMap.start(this, granted) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            MapShare.askNoMore(this)
        }.onFailure {
            RunningMap.log("sharing can't start: ${it.javaClass.simpleName}")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        RunningMap.stop("the service ended")
        super.onDestroy()
    }

    companion object {
        const val STOP = "com.aayoutube.app.action.MAP_STOP"
        const val DATA = "answer"
    }
}
