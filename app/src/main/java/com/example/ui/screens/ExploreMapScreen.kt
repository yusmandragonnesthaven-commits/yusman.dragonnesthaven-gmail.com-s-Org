package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Traffic
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.CulinarySpot
import com.example.data.model.ItineraryStop
import com.example.data.model.MemberLocation
import com.example.data.model.TrafficAlert
import com.example.data.model.Trip
import com.example.data.model.WeatherSnapshot
import com.example.ui.AiTaskState
import com.example.ui.UiState
import com.example.ui.i18n.AppStrings
import com.example.util.LocationHelper
import kotlinx.coroutines.launch

@Composable
fun ExploreMapScreen(
    strings: AppStrings,
    selectedTrip: Trip?,
    stopsState: UiState<List<ItineraryStop>>,
    collaborators: List<MemberLocation>,
    weather: WeatherSnapshot?,
    trafficAlert: TrafficAlert?,
    culinarySpots: List<CulinarySpot>,
    myCoordinates: Pair<Double, Double>,
    shareLiveLocation: Boolean,
    isOfflineMapCached: Boolean,
    voiceGuidanceText: String,
    isVoiceSpeaking: Boolean,
    aiState: AiTaskState,
    onUpdateCoordinates: (Double, Double) -> Unit,
    onToggleShareLiveLocation: (Boolean, Double, Double) -> Unit,
    onSaveOfflineMap: () -> Unit,
    onStartVoiceNav: (ItineraryStop?) -> Unit,
    onStopVoiceNav: () -> Unit,
    onAddCulinaryToTrip: (CulinarySpot) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stops = (stopsState as? UiState.Success)?.data.orEmpty()
    var selectedStop by remember(stops) { mutableStateOf(stops.firstOrNull()) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            scope.launch {
                val coords = LocationHelper.getCurrentCoordinates(context)
                if (coords != null) {
                    onUpdateCoordinates(coords.first, coords.second)
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Severe Weather / Weather Status Card
        if (weather != null) {
            item {
                val isAlert = weather.isSevereAlert
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isAlert) MaterialTheme.colorScheme.errorContainer
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isAlert) Icons.Rounded.WarningAmber else Icons.Rounded.WbSunny,
                            contentDescription = strings.weatherTitle,
                            tint = if (isAlert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${weather.alertTitle} • ${weather.temperatureC.toInt()}°C",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isAlert) MaterialTheme.colorScheme.onErrorContainer
                                else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = weather.alertDetail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isAlert) MaterialTheme.colorScheme.onErrorContainer
                                else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }

        // 2. Interactive Offline-Capable Vector Map Canvas
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedTrip?.destination ?: "Offline Vector Map",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isOfflineMapCached) strings.offlineMapReady else "Tap to cache offline",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        FilledTonalButton(
                            onClick = onSaveOfflineMap,
                            modifier = Modifier.testTag("save_offline_map_button")
                        ) {
                            Icon(
                                imageVector = if (isOfflineMapCached) Icons.Rounded.CloudDone else Icons.Rounded.DownloadForOffline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (isOfflineMapCached) "Cached" else "Offline",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    // Interactive Map Surface
                    val mapBg = MaterialTheme.colorScheme.surfaceVariant
                    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    val routeColor = MaterialTheme.colorScheme.primary
                    val stopPinColor = MaterialTheme.colorScheme.secondary
                    val visitedPinColor = MaterialTheme.colorScheme.primary
                    val friendPinColor = MaterialTheme.colorScheme.tertiary

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(250.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(mapBg)
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoomChange, _ ->
                                    zoom = (zoom * zoomChange).coerceIn(0.75f, 3.0f)
                                    panOffset = Offset(
                                        (panOffset.x + pan.x).coerceIn(-250f, 250f),
                                        (panOffset.y + pan.y).coerceIn(-250f, 250f)
                                    )
                                }
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val w = size.width
                            val h = size.height
                            val step = 36.dp.toPx() * zoom

                            // Topographic offline grid lines
                            var x = (panOffset.x % step)
                            while (x < w) {
                                drawLine(gridColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                                x += step
                            }
                            var y = (panOffset.y % step)
                            while (y < h) {
                                drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                                y += step
                            }

                            // Compute coordinate bounding box
                            val allLats = stops.map { it.latitude } + collaborators.map { it.latitude } + listOf(myCoordinates.first)
                            val allLons = stops.map { it.longitude } + collaborators.map { it.longitude } + listOf(myCoordinates.second)
                            val minLat = (allLats.minOrNull() ?: -8.55) - 0.015
                            val maxLat = (allLats.maxOrNull() ?: -8.45) + 0.015
                            val minLon = (allLons.minOrNull() ?: 115.20) - 0.015
                            val maxLon = (allLons.maxOrNull() ?: 115.32) + 0.015
                            val latSpan = (maxLat - minLat).coerceAtLeast(0.02)
                            val lonSpan = (maxLon - minLon).coerceAtLeast(0.02)

                            fun toCanvas(lat: Double, lon: Double): Offset {
                                val nx = ((lon - minLon) / lonSpan).toFloat()
                                val ny = (1.0 - (lat - minLat) / latSpan).toFloat()
                                val cx = w * 0.12f + nx * w * 0.76f
                                val cy = h * 0.15f + ny * h * 0.70f
                                return Offset(
                                    w / 2f + (cx - w / 2f) * zoom + panOffset.x,
                                    h / 2f + (cy - h / 2f) * zoom + panOffset.y
                                )
                            }

                            // Draw itinerary route path
                            if (stops.size >= 2) {
                                val path = Path()
                                stops.forEachIndexed { index, s ->
                                    val pt = toCanvas(s.latitude, s.longitude)
                                    if (index == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                                }
                                drawPath(
                                    path = path,
                                    color = routeColor.copy(alpha = 0.75f),
                                    style = Stroke(
                                        width = 4.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                                    )
                                )
                            }

                            // Draw culinary pins
                            culinarySpots.forEach { spot ->
                                val pt = toCanvas(spot.latitude, spot.longitude)
                                drawCircle(
                                    color = Color(0xFFD97706),
                                    radius = 5.dp.toPx(),
                                    center = pt
                                )
                            }

                            // Draw itinerary stop pins
                            stops.forEach { stop ->
                                val pt = toCanvas(stop.latitude, stop.longitude)
                                val isSel = stop.id == selectedStop?.id
                                drawCircle(
                                    color = Color.White,
                                    radius = if (isSel) 13.dp.toPx() else 10.dp.toPx(),
                                    center = pt
                                )
                                drawCircle(
                                    color = if (stop.visited) visitedPinColor else stopPinColor,
                                    radius = if (isSel) 9.dp.toPx() else 7.dp.toPx(),
                                    center = pt
                                )
                            }

                            // Draw collaborator live locations
                            collaborators.filter { it.sharing }.forEach { friend ->
                                val pt = toCanvas(friend.latitude, friend.longitude)
                                drawCircle(
                                    color = friendPinColor.copy(alpha = 0.3f),
                                    radius = 16.dp.toPx(),
                                    center = pt
                                )
                                drawCircle(
                                    color = friendPinColor,
                                    radius = 7.dp.toPx(),
                                    center = pt
                                )
                            }

                            // Draw my GPS location
                            val myPt = toCanvas(myCoordinates.first, myCoordinates.second)
                            drawCircle(
                                color = Color(0xFF2563EB).copy(alpha = 0.25f),
                                radius = 16.dp.toPx(),
                                center = myPt
                            )
                            drawCircle(
                                color = Color(0xFF2563EB),
                                radius = 6.5.dp.toPx(),
                                center = myPt
                            )
                        }

                        // Map Legend & GPS button
                        Surface(
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "Pinch/Drag • ${stops.size} stops • ${collaborators.count { it.sharing }} live",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .testTag("gps_locate_button")
                        ) {
                            Icon(Icons.Rounded.MyLocation, contentDescription = "My GPS", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("GPS", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    // Destination selector chips for navigation
                    if (stops.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(stops, key = { it.id }) { stop ->
                                FilterChip(
                                    selected = selectedStop?.id == stop.id,
                                    onClick = { selectedStop = stop },
                                    label = { Text(stop.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    }

                    // AI Voice Navigation Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onStartVoiceNav(selectedStop) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("voice_nav_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.voiceNavBtn)
                        }
                        if (isVoiceSpeaking) {
                            FilledTonalButton(
                                onClick = onStopVoiceNav,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer
                                )
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(strings.stopVoiceBtn)
                            }
                        }
                    }

                    AnimatedVisibility(visible = voiceGuidanceText.isNotBlank() || aiState is AiTaskState.Loading) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (aiState is AiTaskState.Loading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                }
                                Text(
                                    text = voiceGuidanceText.ifBlank { "Preparing AI spoken navigation..." },
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Collaborative Live Location Sharing & Friends on Map
        if (selectedTrip != null) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Group, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(strings.collaboratorsTitle, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = strings.shareLiveLocation,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = shareLiveLocation,
                                onCheckedChange = { enabled ->
                                    if (enabled) {
                                        locationPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                    onToggleShareLiveLocation(enabled, myCoordinates.first, myCoordinates.second)
                                },
                                modifier = Modifier.testTag("live_location_switch")
                            )
                        }

                        collaborators.filter { it.sharing }.forEach { friend ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.tertiary)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(friend.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                }
                                Text(
                                    text = friend.statusMessage,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Real-Time Traffic Alert Card
        if (trafficAlert != null) {
            item {
                val isHeavy = trafficAlert.severity == "HEAVY"
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isHeavy) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Traffic,
                            contentDescription = strings.trafficTitle,
                            tint = if (isHeavy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${strings.trafficTitle}: ${trafficAlert.routeName} (+${trafficAlert.delayMinutes}m)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = trafficAlert.advice,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }

        // 5. Nearby Local Culinary Recommendations
        if (culinarySpots.isNotEmpty()) {
            item {
                Text(strings.culinaryTitle, style = MaterialTheme.typography.titleLarge)
            }
            items(culinarySpots) { spot ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(44.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Restaurant,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(spot.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${spot.specialty} • ${spot.distanceLabel} • ★ ${spot.rating} (${spot.priceRange})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = { onAddCulinaryToTrip(spot) }) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Stop")
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }
}
