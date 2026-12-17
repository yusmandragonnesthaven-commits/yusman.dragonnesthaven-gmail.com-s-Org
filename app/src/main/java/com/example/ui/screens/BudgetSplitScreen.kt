package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.model.ParsedReceipt
import com.example.data.model.SettlementTransfer
import com.example.data.model.Trip
import com.example.data.model.TripExpense
import com.example.ui.AiTaskState
import com.example.ui.UiState
import com.example.ui.i18n.AppStrings
import java.io.File

@Composable
fun BudgetSplitScreen(
    strings: AppStrings,
    selectedTrip: Trip?,
    expensesState: UiState<List<TripExpense>>,
    settlements: List<SettlementTransfer>,
    scannedReceipt: ParsedReceipt?,
    aiState: AiTaskState,
    currentUserId: String,
    onScanReceiptBitmap: (Bitmap) -> Unit,
    onClearScannedReceipt: () -> Unit,
    onAddExpense: (String, String, String, Double, String, List<String>, Long, String?) -> Unit,
    onMarkSettled: (SettlementTransfer) -> Unit
) {
    val context = LocalContext.current
    val expenses = (expensesState as? UiState.Success)?.data.orEmpty()
    val totalSpent = expenses.sumOf { it.amount }
    val budget = selectedTrip?.budgetAmount ?: 0.0
    val currency = selectedTrip?.currency ?: "IDR"
    val remaining = (budget - totalSpent).coerceAtLeast(0.0)
    val progress = if (budget > 0.0) (totalSpent / budget).toFloat().coerceIn(0f, 1f) else 0f

    var showAddExpenseDialog by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(scannedReceipt) {
        if (scannedReceipt != null) {
            showAddExpenseDialog = true
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            decodeScaledBitmap(context, uri)?.let { onScanReceiptBitmap(it) }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createTempReceiptUri(context)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        }
    }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            decodeScaledBitmap(context, uri)?.let { onScanReceiptBitmap(it) }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Real-Time Budget Progress Card
        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(strings.budgetTitle, style = MaterialTheme.typography.titleLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(strings.totalSpent, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = formatCurrency(totalSpent, currency),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(strings.remainingBudget, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = formatCurrency(remaining, currency),
                                style = MaterialTheme.typography.titleMedium,
                                color = if (totalSpent > budget && budget > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(50))
                    )

                    if (selectedTrip != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scan_receipt_camera_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(strings.scanReceiptCamera, maxLines = 1)
                            }
                            FilledTonalButton(
                                onClick = {
                                    galleryPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                modifier = Modifier.testTag("scan_receipt_gallery_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        }

                        OutlinedButton(
                            onClick = { showAddExpenseDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("add_expense_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(strings.addExpense)
                        }
                    }
                }
            }
        }

        item {
            AnimatedVisibility(visible = aiState is AiTaskState.Loading) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("AI is reading receipt details...", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // 2. Fair Automatic Split Bill Settlement Card
        if (selectedTrip != null) {
            item {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Rounded.SwapHoriz,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(strings.splitBillTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }

                        if (settlements.isEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(strings.allSettled, style = MaterialTheme.typography.bodyMedium)
                            }
                        } else {
                            settlements.forEach { transfer ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${transfer.fromName} → ${transfer.toName}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = formatCurrency(transfer.amount, transfer.currency),
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.secondary
                                            )
                                        }
                                        FilledTonalButton(onClick = { onMarkSettled(transfer) }) {
                                            Text(strings.markSettled)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Transparent Shared Expenses Feed
        item {
            Text(
                text = "Shared Expenses (${expenses.size})",
                style = MaterialTheme.typography.titleLarge
            )
        }

        items(expenses, key = { it.id }) { expense ->
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(expense.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${expense.merchant.ifBlank { expense.category }} • ${strings.paidBy} ${expense.paidByName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${strings.splitAmong} ${expense.splitAmongUids.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (!expense.receiptSummary.isNullOrBlank()) {
                            Text(
                                text = expense.receiptSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = formatCurrency(expense.amount, expense.currency),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        item { Spacer(Modifier.height(72.dp)) }
    }

    if (showAddExpenseDialog && selectedTrip != null) {
        AddExpenseDialog(
            strings = strings,
            trip = selectedTrip,
            prefilled = scannedReceipt,
            currentUserId = currentUserId,
            onDismiss = {
                showAddExpenseDialog = false
                onClearScannedReceipt()
            },
            onConfirm = { title, merchant, category, amount, paidByUid, splitUids, summary ->
                val today = System.currentTimeMillis() / 86_400_000L
                onAddExpense(title, merchant, category, amount, paidByUid, splitUids, today, summary)
                showAddExpenseDialog = false
                onClearScannedReceipt()
            }
        )
    }
}

@Composable
private fun AddExpenseDialog(
    strings: AppStrings,
    trip: Trip,
    prefilled: ParsedReceipt?,
    currentUserId: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, Double, String, List<String>, String?) -> Unit
) {
    var title by remember(prefilled) { mutableStateOf(prefilled?.title ?: "") }
    var merchant by remember(prefilled) { mutableStateOf(prefilled?.merchant ?: "") }
    var category by remember(prefilled) { mutableStateOf(prefilled?.category ?: "Food") }
    var amountStr by remember(prefilled) {
        mutableStateOf(prefilled?.totalAmount?.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() } ?: "")
    }
    var summary by remember(prefilled) { mutableStateOf(prefilled?.summary ?: "") }
    var selectedSplitUids by remember(trip) { mutableStateOf(trip.memberUids.toSet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.addExpense) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(value = merchant, onValueChange = { merchant = it }, label = { Text("Merchant") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountStr,
                        onValueChange = { amountStr = it },
                        label = { Text("Amount (${trip.currency})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Category") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }
                if (summary.isNotBlank()) {
                    OutlinedTextField(value = summary, onValueChange = { summary = it }, label = { Text("Receipt Items") }, maxLines = 2)
                }
                Text(strings.splitAmong, style = MaterialTheme.typography.labelMedium)
                trip.memberUids.forEach { uid ->
                    val name = trip.memberNames[uid] ?: "Traveler"
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = uid in selectedSplitUids,
                            onCheckedChange = { checked ->
                                selectedSplitUids = if (checked) selectedSplitUids + uid else (selectedSplitUids - uid)
                            }
                        )
                        Text(name, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = amountStr.toDoubleOrNull() ?: 0.0
                if (title.isNotBlank() && amt > 0.0) {
                    onConfirm(
                        title,
                        merchant,
                        category,
                        amt,
                        currentUserId,
                        selectedSplitUids.toList().ifEmpty { listOf(currentUserId) },
                        summary.takeIf { it.isNotBlank() }
                    )
                }
            }) { Text(strings.save) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.cancel) } }
    )
}

private fun createTempReceiptUri(context: Context): Uri {
    val dir = File(context.cacheDir, "receipts").apply { mkdirs() }
    val file = File(dir, "receipt_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

private fun decodeScaledBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val original = BitmapFactory.decodeStream(stream) ?: return null
            val maxDim = 1024f
            val scale = minOf(maxDim / original.width, maxDim / original.height, 1f)
            Bitmap.createScaledBitmap(
                original,
                (original.width * scale).toInt().coerceAtLeast(1),
                (original.height * scale).toInt().coerceAtLeast(1),
                true
            )
        }
    } catch (_: Exception) {
        null
    }
}
