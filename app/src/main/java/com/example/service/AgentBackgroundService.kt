package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.model.AgentSettings
import com.example.model.AppLanguage
import com.example.ui.i18n.stringsFor

class AgentBackgroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_AGENT) {
            AgentEngine.getInstance(applicationContext).stopAgent()
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val langCode = intent?.getStringExtra(EXTRA_LANGUAGE)
        val language = AppLanguage.entries.firstOrNull { it.code == langCode } ?: AppLanguage.ENGLISH
        val step = intent?.getIntExtra(EXTRA_STEP, 0) ?: 0
        val maxSteps = intent?.getIntExtra(EXTRA_MAX_STEPS, AgentSettings.DEFAULT_MAX_STEPS)
            ?: AgentSettings.DEFAULT_MAX_STEPS
        val toolName = intent?.getStringExtra(EXTRA_TOOL_NAME)

        ensureNotificationChannel(language)
        val notification = buildNotification(
            step = step,
            maxSteps = maxSteps,
            toolName = toolName,
            language = language
        )

        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "Foreground service timeout reached; stopping active agent gracefully")
        AgentEngine.getInstance(applicationContext).stopAgent()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureNotificationChannel(language: AppLanguage) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channelName = stringsFor(language).backgroundChannelName
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing == null || existing.name?.toString() != channelName) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                channelName,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(
        step: Int,
        maxSteps: Int,
        toolName: String?,
        language: AppLanguage
    ): Notification {
        val strings = stringsFor(language)
        val bodyText = if (step <= 0 && toolName.isNullOrBlank()) {
            strings.backgroundNotifStarting
        } else {
            strings.backgroundNotifRunning(step.coerceAtLeast(1), maxSteps.coerceAtLeast(1), toolName)
        }

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, AgentBackgroundService::class.java).apply {
            action = ACTION_STOP_AGENT
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_agent_notif)
            .setContentTitle(strings.backgroundNotifTitle)
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openPendingIntent)
            .addAction(0, strings.backgroundNotifStopAction, stopPendingIntent)
            .build()
    }

    companion object {
        private const val TAG = "AgentBackgroundService"
        private const val CHANNEL_ID = "godot_mcp_agent_running"
        private const val NOTIFICATION_ID = 1042

        const val ACTION_START_OR_UPDATE = "com.example.service.ACTION_START_OR_UPDATE"
        const val ACTION_STOP_AGENT = "com.example.service.ACTION_STOP_AGENT"

        private const val EXTRA_STEP = "extra_step"
        private const val EXTRA_MAX_STEPS = "extra_max_steps"
        private const val EXTRA_TOOL_NAME = "extra_tool_name"
        private const val EXTRA_LANGUAGE = "extra_language"

        fun startOrUpdate(
            context: Context,
            step: Int,
            maxSteps: Int,
            toolName: String?,
            language: AppLanguage
        ) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, AgentBackgroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_STEP, step)
                putExtra(EXTRA_MAX_STEPS, maxSteps)
                putExtra(EXTRA_TOOL_NAME, toolName)
                putExtra(EXTRA_LANGUAGE, language.code)
            }
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (e: Exception) {
                Log.w(TAG, "Unable to promote/update background agent service: ${e.message}")
            }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            runCatching {
                appCtx.stopService(Intent(appCtx, AgentBackgroundService::class.java))
            }
        }
    }
}
