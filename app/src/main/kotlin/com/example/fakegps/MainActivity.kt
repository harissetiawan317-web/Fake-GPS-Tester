package com.example.fakegps

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import kotlin.math.hypot

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Configuration.getInstance().userAgentValue = packageName
        requestNeededPermissions()

        setContent {
            MaterialTheme {
                FakeGpsScreen()
            }
        }
    }

    private fun requestNeededPermissions() {
        val needed = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }
}

@Composable
fun FakeGpsScreen() {
    val context = LocalContext.current

    var isMockActive by remember { mutableStateOf(false) }
    var lat by remember { mutableStateOf(-6.1754) }
    var lon by remember { mutableStateOf(106.8272) }
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var markerRef by remember { mutableStateOf<Marker?>(null) }

    // Dengarkan perubahan koordinat saat joystick menggeser lokasi di service
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == MockLocationService.ACTION_LOCATION_UPDATED) {
                    val newLat = intent.getDoubleExtra(MockLocationService.EXTRA_LAT, lat)
                    val newLon = intent.getDoubleExtra(MockLocationService.EXTRA_LON, lon)
                    lat = newLat
                    lon = newLon
                    val point = GeoPoint(newLat, newLon)
                    markerRef?.position = point
                    mapViewRef?.controller?.animateTo(point)
                    mapViewRef?.invalidate()
                }
            }
        }
        val filter = IntentFilter(MockLocationService.ACTION_LOCATION_UPDATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(receiver, filter)
        }
        onDispose {
            context.unregisterReceiver(receiver)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Tampilan Peta Real-Time (OpenStreetMap via osmdroid)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    controller.setZoom(16.0)
                    val startPoint = GeoPoint(lat, lon)
                    controller.setCenter(startPoint)

                    val marker = Marker(this).apply {
                        position = startPoint
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                        title = "Lokasi Fake GPS"
                    }
                    overlays.add(marker)
                    markerRef = marker

                    val eventsOverlay = MapEventsOverlay(object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean {
                            if (p != null) {
                                lat = p.latitude
                                lon = p.longitude
                                marker.position = p
                                controller.animateTo(p)
                                invalidate()

                                if (isMockActive) {
                                    val setIntent = Intent(context, MockLocationService::class.java).apply {
                                        action = MockLocationService.ACTION_SET_LOCATION
                                        putExtra(MockLocationService.EXTRA_LAT, lat)
                                        putExtra(MockLocationService.EXTRA_LON, lon)
                                    }
                                    context.startService(setIntent)
                                }
                            }
                            return true
                        }

                        override fun longPressHelper(p: GeoPoint?): Boolean = false
                    })
                    overlays.add(eventsOverlay)
                    mapViewRef = this
                }
            }
        )

        // Panel Info Koordinat & Tombol ON/OFF di bagian atas
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(12.dp),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 4.dp,
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isMockActive) "Status: AKTIF" else "Status: NONAKTIF",
                        fontWeight = FontWeight.Bold,
                        color = if (isMockActive) Color(0xFF1B5E20) else Color(0xFFB71C1C)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Lat: ${"%.5f".format(lat)}, Lon: ${"%.5f".format(lon)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "Ketuk peta untuk pilih titik",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                }

                Button(
                    onClick = {
                        if (!isMockActive) {
                            isMockActive = true
                            val startIntent = Intent(context, MockLocationService::class.java).apply {
                                action = MockLocationService.ACTION_START
                                putExtra(MockLocationService.EXTRA_LAT, lat)
                                putExtra(MockLocationService.EXTRA_LON, lon)
                            }
                            ContextCompat.startForegroundService(context, startIntent)
                        } else {
                            isMockActive = false
                            val stopIntent = Intent(context, MockLocationService::class.java).apply {
                                action = MockLocationService.ACTION_STOP
                            }
                            context.startService(stopIntent)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isMockActive) Color(0xFFD32F2F) else Color(0xFF2E7D32)
                    )
                ) {
                    Text(text = if (isMockActive) "MATIKAN" else "NYALAKAN")
                }
            }
        }

        // Joystick di sudut kanan bawah
        VirtualJoystick(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp),
            size = 130.dp,
            onMove = { normX, normY ->
                if (isMockActive) {
                    // normY negatif saat digeser ke atas (Utara = +latitude)
                    val joyIntent = Intent(context, MockLocationService::class.java).apply {
                        action = MockLocationService.ACTION_JOYSTICK
                        putExtra(MockLocationService.EXTRA_JOY_X, normX)
                        putExtra(MockLocationService.EXTRA_JOY_Y, -normY)
                    }
                    context.startService(joyIntent)
                }
            }
        )
    }
}

@Composable
fun VirtualJoystick(
    modifier: Modifier = Modifier,
    size: Dp = 120.dp,
    onMove: (normX: Float, normY: Float) -> Unit
) {
    val density = LocalDensity.current
    val totalPx = with(density) { size.toPx() }
    val center = Offset(totalPx / 2f, totalPx / 2f)
    val maxRadius = totalPx * 0.36f
    val knobRadius = totalPx * 0.18f

    var knobOffset by remember { mutableStateOf(Offset.Zero) }
    var currentNormX by remember { mutableFloatStateOf(0f) }
    var currentNormY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.25f))
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        knobOffset = Offset.Zero
                        currentNormX = 0f
                        currentNormY = 0f
                        onMove(0f, 0f)
                    },
                    onDragCancel = {
                        knobOffset = Offset.Zero
                        currentNormX = 0f
                        currentNormY = 0f
                        onMove(0f, 0f)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val raw = knobOffset + dragAmount
                        val dist = hypot(raw.x, raw.y)
                        val clamped = if (dist > maxRadius && dist > 0f) {
                            Offset(raw.x / dist * maxRadius, raw.y / dist * maxRadius)
                        } else {
                            raw
                        }
                        knobOffset = clamped
                        currentNormX = (clamped.x / maxRadius).coerceIn(-1f, 1f)
                        currentNormY = (clamped.y / maxRadius).coerceIn(-1f, 1f)
                        onMove(currentNormX, currentNormY)
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Lingkaran dasar joystick
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = maxRadius + knobRadius * 0.6f,
                center = center
            )
            // Tombol analog yang digeser
            drawCircle(
                color = Color(0xFF1565C0),
                radius = knobRadius,
                center = center + knobOffset
            )
        }
    }
}
