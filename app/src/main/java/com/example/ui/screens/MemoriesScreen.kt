package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.MemoryEntry
import com.example.data.model.Trip
import com.example.ui.UiState
import com.example.ui.i18n.AppStrings
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun MemoriesScreen(
    strings: AppStrings,
    selectedTrip: Trip?,
    memoriesState: UiState<List<MemoryEntry>>,
    onAddMemory: (Long, String, String, String, String, String?) -> Unit
) {
    val context = LocalContext.current
    val memories = (memoriesState as? UiState.Success)?.data.orEmpty()

    val todayEpoch = remember { System.currentTimeMillis() / 86_400_000L }
    var selectedEpochDay by remember { mutableLongStateOf(todayEpoch) }
    var displayedYearMonth by remember {
        val cal = Calendar.getInstance()
        mutableStateOf(cal.get(Calendar.YEAR) to cal.get(Calendar.MONTH))
    }
    var showAddMemoryDialog by remember { mutableStateOf(false) }

    val memoriesByDay = remember(memories) { memories.groupBy { it.dateEpochDay } }
    val selectedDayMemories = memoriesByDay[selectedEpochDay].orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Monthly Interactive Calendar Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    val cal = remember(displayedYearMonth) {
                        Calendar.getInstance().apply {
                            set(Calendar.YEAR, displayedYearMonth.first)
                            set(Calendar.MONTH, displayedYearMonth.second)
                            set(Calendar.DAY_OF_MONTH, 1)
                        }
                    }
                    val monthTitle = remember(displayedYearMonth) {
                        SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(cal.time)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${strings.calendarTitle} • $monthTitle",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Row {
                            IconButton(
                                onClick = {
                                    val (y, m) = displayedYearMonth
                                    displayedYearMonth = if (m == 0) (y - 1) to 11 else y to (m - 1)
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous month")
                            }
                            IconButton(
                                onClick = {
                                    val (y, m) = displayedYearMonth
                                    displayedYearMonth = if (m == 11) (y + 1) to 0 else y to (m + 1)
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next month")
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Weekday headers
                    val dayHeaders = listOf("S", "M", "T", "W", "T", "F", "S")
                    Row(modifier = Modifier.fillMaxWidth()) {
                        dayHeaders.forEach { d ->
                            Text(
                                text = d,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1 // 0..6
                    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
                    val totalCells = firstDow + daysInMonth
                    val rows = (totalCells + 6) / 7

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (r in 0 until rows) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                for (c in 0..6) {
                                    val idx = r * 7 + c
                                    val dayNum = idx - firstDow + 1
                                    if (dayNum in 1..daysInMonth) {
                                        val cellCal = (cal.clone() as Calendar).apply {
                                            set(Calendar.DAY_OF_MONTH, dayNum)
                                            set(Calendar.HOUR_OF_DAY, 12)
                                        }
                                        val cellEpochDay = cellCal.timeInMillis / 86_400_000L
                                        val isSelected = cellEpochDay == selectedEpochDay
                                        val hasMemories = memoriesByDay.containsKey(cellEpochDay)
                                        val inTrip = selectedTrip != null &&
                                            cellEpochDay in selectedTrip.startDateEpochDay..selectedTrip.endDateEpochDay

                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    when {
                                                        isSelected -> MaterialTheme.colorScheme.primary
                                                        inTrip -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                                        else -> MaterialTheme.colorScheme.surface
                                                    }
                                                )
                                                .clickable { selectedEpochDay = cellEpochDay },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = dayNum.toString(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                                )
                                                if (hasMemories) {
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(top = 2.dp)
                                                            .size(5.dp)
                                                            .clip(CircleShape)
                                                            .background(
                                                                if (isSelected) MaterialTheme.colorScheme.tertiary
                                                                else MaterialTheme.colorScheme.secondary
                                                            )
                                                    )
                                                }
                                            }
                                        }
                                    } else {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Interactive Timeline Header
        item {
            val formattedDate = remember(selectedEpochDay) {
                SimpleDateFormat("EEE, dd MMM yyyy", Locale.getDefault())
                    .format(Date(selectedEpochDay * 86_400_000L + 43_200_000L))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(strings.timelineTitle, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (selectedTrip != null) {
                    Button(
                        onClick = { showAddMemoryDialog = true },
                        modifier = Modifier.testTag("add_memory_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.addMemory)
                    }
                }
            }
        }

        if (selectedDayMemories.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_empty_journal),
                            contentDescription = "Empty travel journal",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                                .clip(RoundedCornerShape(14.dp))
                        )
                        Text(strings.noMemoriesTitle, style = MaterialTheme.typography.titleMedium)
                        Text(
                            strings.noMemoriesHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        if (selectedTrip != null) {
                            FilledTonalButton(onClick = { showAddMemoryDialog = true }) {
                                Text(strings.addMemory)
                            }
                        }
                    }
                }
            }
        } else {
            items(selectedDayMemories, key = { it.id }) { entry ->
                TimelineMemoryCard(
                    entry = entry,
                    shareLabel = strings.shareStory,
                    onShare = {
                        shareTravelStory(context, selectedTrip?.title ?: "Jelajah", entry)
                    }
                )
            }
        }

        // Also show all recent memories across the trip below for quick browsing
        if (memories.isNotEmpty() && selectedDayMemories.size < memories.size) {
            item {
                Text(
                    text = "All Trip Highlights (${memories.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(memories.filter { it.dateEpochDay != selectedEpochDay }, key = { "all_${it.id}" }) { entry ->
                TimelineMemoryCard(
                    entry = entry,
                    shareLabel = strings.shareStory,
                    onShare = { shareTravelStory(context, selectedTrip?.title ?: "Jelajah", entry) }
                )
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }

    if (showAddMemoryDialog) {
        AddMemoryDialog(
            strings = strings,
            defaultLocation = selectedTrip?.destination ?: "",
            onDismiss = { showAddMemoryDialog = false },
            onConfirm = { title, note, location, mood, photoBase64 ->
                onAddMemory(selectedEpochDay, title, note, location, mood, photoBase64)
                showAddMemoryDialog = false
            }
        )
    }
}

@Composable
private fun TimelineMemoryCard(
    entry: MemoryEntry,
    shareLabel: String,
    onShare: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Timeline rail indicator
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondary)
                    .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
            )
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(140.dp)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            )
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.weight(1f)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val decodedBitmap = remember(entry.photoUrl) {
                    decodeBase64Thumbnail(entry.photoUrl)
                }
                if (decodedBitmap != null) {
                    Image(
                        bitmap = decodedBitmap.asImageBitmap(),
                        contentDescription = entry.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = entry.mood,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = entry.authorName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(entry.title, style = MaterialTheme.typography.titleMedium)

                if (entry.locationName.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = entry.locationName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (entry.note.isNotBlank()) {
                    Text(
                        text = entry.note,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    OutlinedButton(
                        onClick = onShare,
                        modifier = Modifier.testTag("share_memory_${entry.id}")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(shareLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun AddMemoryDialog(
    strings: AppStrings,
    defaultLocation: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, String, String?) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var location by remember { mutableStateOf(defaultLocation) }
    var mood by remember { mutableStateOf("Inspired") }
    var photoBase64 by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            photoBase64 = encodeUriThumbnailBase64(context, uri)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.addMemory) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Moment Title") }, singleLine = true)
                OutlinedTextField(value = location, onValueChange = { location = it }, label = { Text("Location") }, singleLine = true)
                OutlinedTextField(value = mood, onValueChange = { mood = it }, label = { Text("Mood (e.g. Serene, Joyful)") }, singleLine = true)
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Daily Story / Reflection") }, maxLines = 4)
                FilledTonalButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (photoBase64 == null) "Attach Photo" else "Photo Attached ✓")
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (title.isNotBlank()) {
                    onConfirm(title, note, location, mood.ifBlank { "Happy" }, photoBase64)
                }
            }) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

private fun encodeUriThumbnailBase64(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val original = BitmapFactory.decodeStream(stream) ?: return null
            val maxDim = 480f
            val scale = minOf(maxDim / original.width, maxDim / original.height, 1f)
            val scaled = Bitmap.createScaledBitmap(
                original,
                (original.width * scale).toInt().coerceAtLeast(1),
                (original.height * scale).toInt().coerceAtLeast(1),
                true
            )
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    } catch (_: Exception) {
        null
    }
}

private fun decodeBase64Thumbnail(data: String?): Bitmap? {
    if (data.isNullOrBlank()) return null
    return try {
        val bytes = Base64.decode(data, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) {
        null
    }
}

private fun shareTravelStory(context: Context, tripTitle: String, entry: MemoryEntry) {
    val storyText = buildString {
        append("✈️ $tripTitle — ${entry.title}\n")
        if (entry.locationName.isNotBlank()) append("📍 ${entry.locationName}\n")
        append("✨ Mood: ${entry.mood}\n\n")
        append(entry.note)
        append("\n\n#Jelajah #TravelJournal")
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "$tripTitle: ${entry.title}")
        putExtra(Intent.EXTRA_TEXT, storyText)
    }
    context.startActivity(Intent.createChooser(intent, "Share Travel Story"))
}
