package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.HiddenGemSpot
import com.example.data.model.ItineraryStop
import com.example.data.model.Trip
import com.example.ui.AiTaskState
import com.example.ui.UiState
import com.example.ui.i18n.AppStrings
import java.text.NumberFormat
import java.util.Locale

@Composable
fun ItineraryScreen(
    strings: AppStrings,
    tripsState: UiState<List<Trip>>,
    selectedTrip: Trip?,
    stopsState: UiState<List<ItineraryStop>>,
    hiddenGems: List<HiddenGemSpot>,
    aiState: AiTaskState,
    onSelectTrip: (String) -> Unit,
    onCreateTrip: (String, String, Long, Long, Double, String) -> Unit,
    onJoinTrip: (String) -> Unit,
    onAddStop: (Long, Long, String, String, String, String, Double, Double, Double) -> Unit,
    onToggleVisited: (ItineraryStop) -> Unit,
    onGenerateAiItinerary: (String, Int, Double, String, String) -> Unit,
    onFetchHiddenGems: (String) -> Unit,
    onAddHiddenGem: (HiddenGemSpot) -> Unit,
    onStartVoiceGuide: (ItineraryStop) -> Unit,
    onClearAiState: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var showCreateTripDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }
    var showAddStopDialog by remember { mutableStateOf(false) }
    var showAiPlannerDialog by remember { mutableStateOf(false) }
    var showHiddenGemsDialog by remember { mutableStateOf(false) }

    val trips = (tripsState as? UiState.Success)?.data.orEmpty()
    val stops = (stopsState as? UiState.Success)?.data.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Trip Selector & Quick Actions
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = { showCreateTripDialog = true },
                    modifier = Modifier.testTag("new_trip_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.newTrip)
                }
                OutlinedButton(
                    onClick = { showJoinDialog = true },
                    modifier = Modifier.testTag("join_trip_button")
                ) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.joinTrip)
                }
            }
        }

        if (trips.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(trips, key = { it.id }) { trip ->
                        FilterChip(
                            selected = trip.id == selectedTrip?.id,
                            onClick = { onSelectTrip(trip.id) },
                            label = { Text(trip.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("trip_chip_${trip.id}")
                        )
                    }
                }
            }
        }

        // Active Trip Hero Card
        if (selectedTrip != null) {
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(145.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_hero_travel),
                                contentDescription = selectedTrip.destination,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(16.dp)
                            ) {
                                Text(
                                    text = selectedTrip.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = Color.White
                                )
                                Text(
                                    text = "${selectedTrip.destination} • ${selectedTrip.memberUids.size} travelers",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.88f)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = strings.inviteCodeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = selectedTrip.inviteCode,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(selectedTrip.inviteCode))
                                    onShowMessage("Invite code ${selectedTrip.inviteCode} copied")
                                },
                                modifier = Modifier.testTag("copy_invite_button")
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.copyInvite)
                            }
                        }
                    }
                }
            }

            // AI Itinerary & Hidden Gems Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { showAiPlannerDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("ai_itinerary_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.aiItineraryBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    FilledTonalButton(
                        onClick = { showHiddenGemsDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("hidden_gems_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.Diamond, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.hiddenGemsBtn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        } else {
            // Welcome Empty State for First Trip
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_hidden_gem),
                            contentDescription = "Start exploring",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(16.dp))
                        )
                        Text(
                            text = "Start your first journey",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Create a trip manually, generate a budget-aware itinerary with AI, or join a friend's trip using their invite code.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { showAiPlannerDialog = true }) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.aiItineraryBtn)
                            }
                            OutlinedButton(onClick = { showCreateTripDialog = true }) {
                                Text(strings.newTrip)
                            }
                        }
                    }
                }
            }
        }

        // AI Progress/Error Banner
        item {
            AnimatedVisibility(visible = aiState !is AiTaskState.Idle) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = when (aiState) {
                        is AiTaskState.Error -> MaterialTheme.colorScheme.errorContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (aiState is AiTaskState.Loading || aiState is AiTaskState.Streaming) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(10.dp))
                            }
                            val msg = when (aiState) {
                                is AiTaskState.Loading -> "AI is crafting your travel plan..."
                                is AiTaskState.Streaming -> aiState.text
                                is AiTaskState.Success -> aiState.message
                                is AiTaskState.Error -> aiState.message
                                AiTaskState.Idle -> ""
                            }
                            Text(msg, style = MaterialTheme.typography.bodySmall)
                        }
                        if (aiState is AiTaskState.Success || aiState is AiTaskState.Error) {
                            TextButton(onClick = onClearAiState) {
                                Text("OK")
                            }
                        }
                    }
                }
            }
        }

        // Stops Section Header
        if (selectedTrip != null) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${strings.tabTrips} (${stops.size})",
                        style = MaterialTheme.typography.titleLarge
                    )
                    FilledTonalButton(
                        onClick = { showAddStopDialog = true },
                        modifier = Modifier.testTag("add_stop_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.addStop)
                    }
                }
            }

            if (stopsState is UiState.Error) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stopsState.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            val groupedByDay = stops.groupBy { it.dayNumber }.toSortedMap()
            groupedByDay.forEach { (day, dayStops) ->
                item(key = "day_header_$day") {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Text(
                            text = "${strings.dayPrefix} $day",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }

                items(dayStops, key = { it.id }) { stop ->
                    StopCard(
                        stop = stop,
                        currency = selectedTrip.currency,
                        onToggleVisited = { onToggleVisited(stop) },
                        onVoiceGuide = { onStartVoiceGuide(stop) }
                    )
                }
            }
        }

        // Hidden Gems Preview List when fetched
        if (hiddenGems.isNotEmpty() && selectedTrip != null) {
            item {
                Text(
                    text = strings.hiddenGemsBtn,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(hiddenGems) { gem ->
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(gem.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${gem.area} • Best at ${gem.bestTime}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                            FilledTonalButton(onClick = { onAddHiddenGem(gem) }) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add")
                            }
                        }
                        Text(gem.description, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }

    if (showCreateTripDialog) {
        CreateTripDialog(
            strings = strings,
            onDismiss = { showCreateTripDialog = false },
            onConfirm = { title, dest, days, budget, currency ->
                val today = System.currentTimeMillis() / 86_400_000L
                onCreateTrip(title, dest, today, today + (days - 1).coerceAtLeast(0), budget, currency)
                showCreateTripDialog = false
            }
        )
    }

    if (showJoinDialog) {
        JoinTripDialog(
            strings = strings,
            onDismiss = { showJoinDialog = false },
            onConfirm = { code ->
                onJoinTrip(code)
                showJoinDialog = false
            }
        )
    }

    if (showAddStopDialog && selectedTrip != null) {
        AddStopDialog(
            strings = strings,
            trip = selectedTrip,
            onDismiss = { showAddStopDialog = false },
            onConfirm = { day, time, title, category, notes, cost ->
                onAddStop(
                    day,
                    selectedTrip.startDateEpochDay + (day - 1).coerceAtLeast(0),
                    time,
                    title,
                    category,
                    notes,
                    -8.5069 + (day * 0.012),
                    115.2625 + (day * 0.010),
                    cost
                )
                showAddStopDialog = false
            }
        )
    }

    if (showAiPlannerDialog) {
        AiItineraryDialog(
            strings = strings,
            defaultDestination = selectedTrip?.destination ?: "Ubud, Bali",
            defaultCurrency = selectedTrip?.currency ?: "IDR",
            onDismiss = { showAiPlannerDialog = false },
            onConfirm = { dest, days, budget, currency, prefs ->
                onGenerateAiItinerary(dest, days, budget, currency, prefs)
                showAiPlannerDialog = false
            }
        )
    }

    if (showHiddenGemsDialog) {
        HiddenGemsDialog(
            strings = strings,
            onDismiss = { showHiddenGemsDialog = false },
            onConfirm = { prefs ->
                onFetchHiddenGems(prefs)
                showHiddenGemsDialog = false
            }
        )
    }
}

@Composable
private fun StopCard(
    stop: ItineraryStop,
    currency: String,
    onToggleVisited: () -> Unit,
    onVoiceGuide: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleVisited)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onToggleVisited) {
                Icon(
                    imageVector = if (stop.visited) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (stop.visited) "Visited" else "Mark visited",
                    tint = if (stop.visited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stop.timeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = stop.category,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = stop.title,
                    style = MaterialTheme.typography.titleMedium,
                    textDecoration = if (stop.visited) TextDecoration.LineThrough else TextDecoration.None
                )
                if (stop.notes.isNotBlank()) {
                    Text(
                        text = stop.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (stop.estimatedCost > 0.0) {
                    Text(
                        text = formatCurrency(stop.estimatedCost, currency),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            IconButton(onClick = onVoiceGuide) {
                Icon(
                    imageVector = Icons.Rounded.RecordVoiceOver,
                    contentDescription = "AI Voice Guide",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun CreateTripDialog(
    strings: AppStrings,
    onDismiss: () -> Unit,
    onConfirm: (String, String, Int, Double, String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("") }
    var daysStr by remember { mutableStateOf("3") }
    var budgetStr by remember { mutableStateOf("3000000") }
    var currency by remember { mutableStateOf("IDR") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.newTrip) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Trip Name") }, singleLine = true)
                OutlinedTextField(value = destination, onValueChange = { destination = it }, label = { Text("Destination") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = daysStr,
                        onValueChange = { daysStr = it },
                        label = { Text("Days") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = currency,
                        onValueChange = { currency = it.uppercase().take(4) },
                        label = { Text("Currency") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = budgetStr,
                    onValueChange = { budgetStr = it },
                    label = { Text("Budget") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (destination.isNotBlank()) {
                        onConfirm(
                            title.ifBlank { destination },
                            destination,
                            daysStr.toIntOrNull()?.coerceIn(1, 30) ?: 3,
                            budgetStr.toDoubleOrNull() ?: 0.0,
                            currency
                        )
                    }
                }
            ) { Text(strings.create) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
private fun JoinTripDialog(
    strings: AppStrings,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.joinTrip) },
        text = {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.uppercase().take(10) },
                label = { Text(strings.inviteCodeLabel) },
                singleLine = true
            )
        },
        confirmButton = {
            Button(onClick = { if (code.isNotBlank()) onConfirm(code) }) {
                Text(strings.join)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
private fun AddStopDialog(
    strings: AppStrings,
    trip: Trip,
    onDismiss: () -> Unit,
    onConfirm: (Long, String, String, String, String, Double) -> Unit
) {
    var dayStr by remember { mutableStateOf("1") }
    var time by remember { mutableStateOf("09:30") }
    var title by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Attraction") }
    var notes by remember { mutableStateOf("") }
    var costStr by remember { mutableStateOf("0") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.addStop) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dayStr,
                        onValueChange = { dayStr = it },
                        label = { Text(strings.dayPrefix) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = time,
                        onValueChange = { time = it },
                        label = { Text("Time") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Place Name") }, singleLine = true)
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true)
                OutlinedTextField(
                    value = costStr,
                    onValueChange = { costStr = it },
                    label = { Text("Est. Cost (${trip.currency})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 3)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (title.isNotBlank()) {
                    onConfirm(
                        dayStr.toLongOrNull()?.coerceIn(1, 30) ?: 1L,
                        time.ifBlank { "09:00" },
                        title,
                        category.ifBlank { "Attraction" },
                        notes,
                        costStr.toDoubleOrNull() ?: 0.0
                    )
                }
            }) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
private fun AiItineraryDialog(
    strings: AppStrings,
    defaultDestination: String,
    defaultCurrency: String,
    onDismiss: () -> Unit,
    onConfirm: (String, Int, Double, String, String) -> Unit
) {
    var destination by remember { mutableStateOf(defaultDestination) }
    var daysStr by remember { mutableStateOf("3") }
    var budgetStr by remember { mutableStateOf("3000000") }
    var currency by remember { mutableStateOf(defaultCurrency) }
    var prefs by remember { mutableStateOf("Nature, local street food, hidden viewpoints") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.aiItineraryBtn) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = destination, onValueChange = { destination = it }, label = { Text("Destination") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = daysStr,
                        onValueChange = { daysStr = it },
                        label = { Text("Days") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = currency,
                        onValueChange = { currency = it.uppercase().take(4) },
                        label = { Text("Currency") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                OutlinedTextField(
                    value = budgetStr,
                    onValueChange = { budgetStr = it },
                    label = { Text("Total Budget") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
                OutlinedTextField(value = prefs, onValueChange = { prefs = it }, label = { Text("Preferences") }, maxLines = 2)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (destination.isNotBlank()) {
                    onConfirm(
                        destination,
                        daysStr.toIntOrNull()?.coerceIn(1, 7) ?: 3,
                        budgetStr.toDoubleOrNull() ?: 2000000.0,
                        currency.ifBlank { "IDR" },
                        prefs
                    )
                }
            }) { Text(strings.create) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

@Composable
private fun HiddenGemsDialog(
    strings: AppStrings,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val tags = listOf("Waterfalls", "Street Food", "Artisan Village", "Sunrise View", "Quiet Cafe", "Heritage")
    var selected by remember { mutableStateOf(setOf("Waterfalls", "Quiet Cafe")) }
    var customPrefs by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.hiddenGemsBtn) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(tags) { tag ->
                        FilterChip(
                            selected = tag in selected,
                            onClick = {
                                selected = if (tag in selected) selected - tag else selected + tag
                            },
                            label = { Text(tag) }
                        )
                    }
                }
                OutlinedTextField(
                    value = customPrefs,
                    onValueChange = { customPrefs = it },
                    label = { Text("Extra preference (optional)") },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val combined = (selected.toList() + listOf(customPrefs)).filter { it.isNotBlank() }.joinToString(", ")
                onConfirm(combined.ifBlank { "authentic hidden gems" })
            }) { Text("Discover") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

fun formatCurrency(amount: Double, currency: String): String {
    return try {
        val locale = if (currency.equals("IDR", true)) Locale("id", "ID") else Locale.US
        val fmt = NumberFormat.getNumberInstance(locale)
        fmt.maximumFractionDigits = if (currency.equals("IDR", true) || currency.equals("JPY", true)) 0 else 2
        "$currency ${fmt.format(amount)}"
    } catch (_: Exception) {
        "$currency ${amount.toLong()}"
    }
}
