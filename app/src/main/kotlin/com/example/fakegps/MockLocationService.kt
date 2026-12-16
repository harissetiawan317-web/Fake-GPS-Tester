package com.example.fakegps

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import kotlin.math.cos

class MockLocationService : Service() {

    private lateinit var locationManager: LocationManager
    private val handler = Handler(Looper.getMainLooper())

    private var isRunning = false
    private var currentLat = -6.1754 // Default: Monas, Jakarta
    private var currentLon = 106.8272
    private var joyX = 0f // -1.0f s/d 1.0f
    private var joyY = 0f // -1.0f s/d 1.0f

    private val providers = listOf(
        LocationManager.GPS_PROVIDER,
        LocationManager.NETWORK_PROVIDER
    )

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return

            // Geser koordinat jika joystick sedang diarahkan
            if (joyX != 0f || joyY != 0f) {
                val stepMeters = 2.5 // Kecepatan gerak per tick (~0.25 detik)
                val dLat = (joyY * stepMeters) / 111_320.0
                val dLon = (joyX * stepMeters) / (111_320.0 * cos(Math.toRadians(currentLat)))
                currentLat += dLat
                currentLon += dLon

                // Kirim update posisi terbaru ke UI (MainActivity)
                sendBroadcast(Intent(ACTION_LOCATION_UPDATED).apply {
                    putExtra(EXTRA_LAT, currentLat)
                    putExtra(EXTRA_LON, currentLon)
                })
            }

            pushMockLocation(currentLat, currentLon)
            handler.postDelayed(this, 250L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                currentLat = intent.getDoubleExtra(EXTRA_LAT, currentLat)
                currentLon = intent.getDoubleExtra(EXTRA_LON, currentLon)
                joyX = 0f
                joyY = 0f
                startForeground(NOTIF_ID, buildNotification())
                setupTestProviders(enabled = true)
                isRunning = true
                handler.removeCallbacks(tickRunnable)
                handler.post(tickRunnable)
            }
            ACTION_SET_LOCATION -> {
                currentLat = intent.getDoubleExtra(EXTRA_LAT, currentLat)
                currentLon = intent.getDoubleExtra(EXTRA_LON, currentLon)
                if (isRunning) {
                    pushMockLocation(currentLat, currentLon)
                }
            }
            ACTION_JOYSTICK -> {
                joyX = intent.getFloatExtra(EXTRA_JOY_X, 0f).coerceIn(-1f, 1f)
                joyY = intent.getFloatExtra(EXTRA_JOY_Y, 0f).coerceIn(-1f, 1f)
            }
            ACTION_STOP -> {
                stopMocking()
            }
        }
        return START_STICKY
    }

    private fun setupTestProviders(enabled: Boolean) {
        for (provider in providers) {
            try {
                if (enabled) {
                    if (locationManager.hasProvider(provider)) {
                        try {
                            locationManager.removeTestProvider(provider)
                        } catch (_: Exception) {
                        }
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
                            1,
                            1
                        )
                    }
                    locationManager.setTestProviderEnabled(provider, true)
                } else {
                    if (locationManager.hasProvider(provider)) {
                        locationManager.setTestProviderEnabled(provider, false)
                        locationManager.removeTestProvider(provider)
                    }
                }
            } catch (_: SecurityException) {
                // Terjadi jika aplikasi belum dipilih sebagai Mock Location App di Opsi Pengembang
            } catch (_: Exception) {
            }
        }
    }

    private fun pushMockLocation(lat: Double, lon: Double) {
        val nowMs = System.currentTimeMillis()
        val elapsedNanos = SystemClock.elapsedRealtimeNanos()

        for (provider in providers) {
            try {
                if (!locationManager.hasProvider(provider)) continue
                val mockLoc = Location(provider).apply {
                    latitude = lat
                    longitude = lon
                    altitude = 10.0
                    accuracy = 3.0f
                    speed = if (joyX != 0f || joyY != 0f) 10.0f else 0.0f
                    time = nowMs
                    elapsedRealtimeNanos = elapsedNanos
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        verticalAccuracyMeters = 2.0f
                        speedAccuracyMetersPerSecond = 1.0f
                        bearingAccuracyDegrees = 5.0f
                    }
                }
                locationManager.setTestProviderLocation(provider, mockLoc)
            } catch (_: Exception) {
            }
        }
    }

    private fun stopMocking() {
        isRunning = false
        joyX = 0f
        joyY = 0f
        handler.removeCallbacks(tickRunnable)
        setupTestProviders(enabled = false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Fake GPS Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Fake GPS Aktif")
            .setContentText("Mengirim lokasi simulasi secara real-time")
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(tickRunnable)
        setupTestProviders(enabled = false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "fake_gps_channel"
        const val NOTIF_ID = 101

        const val ACTION_START = "com.example.fakegps.ACTION_START"
        const val ACTION_STOP = "com.example.fakegps.ACTION_STOP"
        const val ACTION_SET_LOCATION = "com.example.fakegps.ACTION_SET_LOCATION"
        const val ACTION_JOYSTICK = "com.example.fakegps.ACTION_JOYSTICK"
        const val ACTION_LOCATION_UPDATED = "com.example.fakegps.ACTION_LOCATION_UPDATED"

        const val EXTRA_LAT = "extra_lat"
        const val EXTRA_LON = "extra_lon"
        const val EXTRA_JOY_X = "extra_joy_x"
        const val EXTRA_JOY_Y = "extra_joy_y"
    }
}
