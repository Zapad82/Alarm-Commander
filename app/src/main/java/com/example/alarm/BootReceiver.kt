package com.example.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import com.example.data.AlarmRepository
import com.example.data.AlarmState
import com.example.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Восстанавливает все включённые будильники в AlarmManager после перезагрузки устройства
 * и сразу после установки обновления APK (ACTION_MY_PACKAGE_REPLACED).
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        // Room DB находится в Credential-Encrypted хранилище: не обращаемся к ней до разблокировки пользователя
        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        if (userManager != null && !userManager.isUserUnlocked) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching {
                    val db = AppDatabase.getInstance(context.applicationContext)
                    val repo = AlarmRepository(db.alarmDao())
                    val scheduler = AlarmScheduler(context.applicationContext)
                    val enabledAlarms = repo.getEnabledAlarmsOnce()
                    enabledAlarms.forEach { alarm ->
                        scheduler.scheduleAlarm(alarm)
                    }
                    val reason = if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                        "Обновление приложения: восстановлено ${enabledAlarms.size} активных будильников"
                    } else {
                        "Перезагрузка ОС: восстановлено ${enabledAlarms.size} активных будильников"
                    }
                    repo.logEvent(
                        alarmId = 0L,
                        alarmLabel = "Система",
                        eventType = if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                            "APP_UPDATE_RESCHEDULED"
                        } else {
                            "BOOT_RESCHEDULED"
                        },
                        state = AlarmState.SCHEDULED,
                        details = reason
                    )
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
