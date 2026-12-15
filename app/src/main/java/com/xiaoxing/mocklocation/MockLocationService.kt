package com.xiaoxing.mocklocation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Criteria
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import java.util.Locale
import kotlin.random.Random

class MockLocationService : Service() {

    companion object {
        const val ACTION_START = "com.xiaoxing.mocklocation.ACTION_START"
        const val ACTION_STOP = "com.xiaoxing.mocklocation.ACTION_STOP"
        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LON = "extra_lon"
        const val EXTRA_IS_GCJ02 = "extra_is_gcj02"
        const val EXTRA_JITTER = "extra_jitter"

        private const val CHANNEL_ID = "mock_location_channel"
        private const val NOTIFICATION_ID = 1001
        private const val UPDATE_INTERVAL_MS = 1000L

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var activeDisplayLat: Double = 0.0
            private set

        @Volatile
        var activeDisplayLon: Double = 0.0
            private set

        @Volatile
        var activeIsGcj02: Boolean = true
            private set

        @Volatile
        var lastError: String? = null
            private set

        var onStatusChanged: (() -> Unit)? = null
    }

    private lateinit var locationManager: LocationManager
    private val handler = Handler(Looper.getMainLooper())
    private val activeProviders = mutableListOf<String>()

    private var targetWgsLat = 0.0
    private var targetWgsLon = 0.0
    private var enableJitter = true

    private val pushRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return
            try {
                pushMockLocations()
                handler.postDelayed(this, UPDATE_INTERVAL_MS)
            } catch (e: SecurityException) {
                lastError = "未获得模拟定位权限：请在「开发者选项 → 选择模拟位置信息应用」中选中本应用。"
                stopMockingInternal()
            } catch (e: Exception) {
                lastError = "模拟定位出错：${e.localizedMessage ?: e.javaClass.simpleName}"
                stopMockingInternal()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopMockingInternal()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val inputLat = intent.getDoubleExtra(EXTRA_LAT, Double.NaN)
                val inputLon = intent.getDoubleExtra(EXTRA_LON, Double.NaN)
                val isGcj02 = intent.getBooleanExtra(EXTRA_IS_GCJ02, true)
                enableJitter = intent.getBooleanExtra(EXTRA_JITTER, true)

                if (inputLat.isNaN() || inputLon.isNaN()) {
                    lastError = "经纬度参数无效"
                    stopMockingInternal()
                    return START_NOT_STICKY
                }

                activeDisplayLat = inputLat
                activeDisplayLon = inputLon
                activeIsGcj02 = isGcj02

                val (wgsLat, wgsLon) = if (isGcj02) {
                    CoordConverter.gcj02ToWgs84(inputLat, inputLon)
                } else {
                    Pair(inputLat, inputLon)
                }
                targetWgsLat = wgsLat
                targetWgsLon = wgsLon
                lastError = null

                val notification = buildNotification(inputLat, inputLon, isGcj02)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }

                try {
                    setupTestProviders()
                    isRunning = true
                    handler.removeCallbacks(pushRunnable)
                    handler.post(pushRunnable)
                    notifyStateChanged()
                } catch (_: SecurityException) {
                    lastError = "未获得模拟定位权限：请在「开发者选项 → 选择模拟位置信息应用」中选中本应用。"
                    stopMockingInternal()
                } catch (e: Exception) {
                    lastError = "初始化定位提供者失败：${e.localizedMessage ?: e.javaClass.simpleName}"
                    stopMockingInternal()
                }
            }
        }
        return START_STICKY
    }

    private fun setupTestProviders() {
        cleanupTestProviders()
        val candidates = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (provider in candidates) {
            try {
                try {
                    locationManager.removeTestProvider(provider)
                } catch (_: Exception) {
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    locationManager.addTestProvider(
                        provider,
                        false,
                        false,
                        false,
                        false,
                        true,
                        true,
                        true,
                        ProviderProperties.POWER_USAGE_LOW,
                        ProviderProperties.ACCURACY_FINE
                    )
                } else {
                    @Suppress("DEPRECATION")
                    locationManager.addTestProvider(
                        provider,
                        false,
                        false,
                        false,
                        false,
                        true,
                        true,
                        true,
                        Criteria.POWER_LOW,
                        Criteria.ACCURACY_FINE
                    )
                }
                locationManager.setTestProviderEnabled(provider, true)
                activeProviders.add(provider)
            } catch (se: SecurityException) {
                throw se
            } catch (_: IllegalArgumentException) {
                // Some devices may not allow mocking a specific secondary provider; continue if GPS succeeded
            }
        }
        if (activeProviders.isEmpty()) {
            throw IllegalStateException("未能注册任何虚拟定位提供者")
        }
    }

    private fun pushMockLocations() {
        val jitterLat = if (enableJitter) Random.nextDouble(-0.000012, 0.000012) else 0.0
        val jitterLon = if (enableJitter) Random.nextDouble(-0.000012, 0.000012) else 0.0
        val now = System.currentTimeMillis()
        val elapsedNanos = SystemClock.elapsedRealtimeNanos()

        for (provider in activeProviders) {
            val mockLocation = Location(provider).apply {
                latitude = targetWgsLat + jitterLat
                longitude = targetWgsLon + jitterLon
                altitude = 15.0 + Random.nextDouble(-1.0, 1.0)
                accuracy = 3.0f
                speed = 0.0f
                bearing = 0.0f
                time = now
                elapsedRealtimeNanos = elapsedNanos
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    verticalAccuracyMeters = 2.0f
                    speedAccuracyMetersPerSecond = 0.1f
                    bearingAccuracyDegrees = 1.0f
                }
            }
            locationManager.setTestProviderLocation(provider, mockLocation)
        }
    }

    private fun cleanupTestProviders() {
        for (provider in activeProviders) {
            try {
                locationManager.setTestProviderEnabled(provider, false)
            } catch (_: Exception) {
            }
            try {
                locationManager.removeTestProvider(provider)
            } catch (_: Exception) {
            }
        }
        activeProviders.clear()
    }

    private fun stopMockingInternal() {
        isRunning = false
        handler.removeCallbacks(pushRunnable)
        cleanupTestProviders()
        stopForeground(STOP_FOREGROUND_REMOVE)
        notifyStateChanged()
        stopSelf()
    }

    private fun notifyStateChanged() {
        handler.post { onStatusChanged?.invoke() }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "虚拟定位运行状态",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持后台虚拟定位持续生效"
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(lat: Double, lon: Double, isGcj02: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, MockLocationService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val coordLabel = if (isGcj02) "GCJ-02" else "WGS-84"
        val coordText = String.format(Locale.US, "%.6f, %.6f (%s)", lat, lon, coordLabel)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_location_pin)
            .setContentTitle("虚拟定位运行中")
            .setContentText("当前目标：$coordText")
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(0, "停止模拟", stopPending)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(pushRunnable)
        cleanupTestProviders()
        notifyStateChanged()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
