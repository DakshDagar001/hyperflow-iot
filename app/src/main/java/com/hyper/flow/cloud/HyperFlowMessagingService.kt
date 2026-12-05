package com.hyper.flow.cloud

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import android.util.Log
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HyperFlowMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val repository = CloudRepository(applicationContext)
            runCatching { repository.registerToken(token) }
                .onFailure { Log.w("HyperFlowFCM", "Token will be registered after cloud sign-in", it) }
            repository.close()
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Water safety alerts", NotificationManager.IMPORTANCE_HIGH))
        }
        val title = message.notification?.title ?: "HyperFlow alert"
        val body = message.notification?.body ?: message.data["category"] ?: "A device event was received"
        val id = (message.data["eventId"] ?: System.currentTimeMillis().toString()).hashCode()
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.hyper.flow.R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(id, notification) }
            .onFailure { Log.w("HyperFlowFCM", "Unable to display notification", it) }
    }

    private companion object { const val CHANNEL_ID = "hyperflow_water_alerts" }
}
