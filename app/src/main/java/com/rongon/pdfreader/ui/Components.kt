@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.rongon.pdfreader.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.rongon.pdfreader.data.PdfFile
import com.rongon.pdfreader.data.PdfFolder
import com.rongon.pdfreader.data.Sources
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------------
// Helpers
// ------------------------------------------------------------------

fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024 * 1024))
    bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

private val dateFormat = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
private val dateCache = HashMap<Long, String>()

/** Cached so scrolling a long list does not re-create date text for every row. */
fun formatDate(time: Long): String {
    val day = time / 86_400_000L
    return dateCache.getOrPut(day) { dateFormat.format(Date(time)) }
}

fun formatDateTime(time: Long): String =
    SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(Date(time))

fun toast(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

fun shareUri(context: Context, uri: Uri) {
    try {
        val shareable = if (uri.scheme == "file") {
            FileProvider.getUriForFile(context, context.packageName + ".fileprovider", File(uri.path ?: ""))
        } else uri
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, shareable)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Share PDF"))
    } catch (e: Exception) {
        toast(context, "Could not share this file")
    }
}

fun sharePdf(context: Context, pdf: PdfFile) = shareUri(context, Uri.fromFile(File(pdf.path)))

// ------------------------------------------------------------------
// Shared state for long-press actions and multi-select
// ------------------------------------------------------------------

class PdfActions {
    var sheet by mutableStateOf<PdfFile?>(null)
    var moveTargets by mutableStateOf<List<String>?>(null)
    var details by mutableStateOf<PdfFile?>(null)
    var newFolderForMove by mutableStateOf(false)
    val selection = mutableStateListOf<String>()

    fun toggle(path: String) {
        if (path in selection) selection.remove(path) else selection.add(path)
    }
}

@Composable
fun rememberPdfActions(): PdfActions = remember { PdfActions() }

// ------------------------------------------------------------------
// List rows
// ------------------------------------------------------------------

@Composable
fun PdfIcon(selected: Boolean = false) {
    Box(
        Modifier
            .size(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary else PdfRedSoft),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
        } else {
            Icon(Icons.Filled.PictureAsPdf, contentDescription = null, tint = PdfRed, modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
fun FolderTag(folder: PdfFolder) {
    val c = Color(folder.color)
    Row(
        Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(50))
            .background(c.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Folder, contentDescription = null, tint = c, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(4.dp))
        Text(folder.name, style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1)
    }
}

@Composable
fun PdfRow(pdf: PdfFile, vm: LibraryViewModel, actions: PdfActions, onOpen: (PdfFile) -> Unit) {
    val selected = pdf.path in actions.selection
    val selecting = actions.selection.isNotEmpty()
    val folder = vm.folderOf(pdf.path)
    val fav = pdf.path in vm.favorites
    ListItem(
        modifier = Modifier.combinedClickable(
            onClick = { if (selecting) actions.toggle(pdf.path) else onOpen(pdf) },
            onLongClick = { if (selecting) actions.toggle(pdf.path) else actions.sheet = pdf },
        ),
        colors = ListItemDefaults.colors(
            containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        ),
        leadingContent = { PdfIcon(selected) },
        headlineContent = {
            Text(pdf.name, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
        },
        supportingContent = {
            val info = remember(pdf.size, pdf.modified) { formatSize(pdf.size) + "  •  " + formatDate(pdf.modified) }
            Column {
                Text(
                    info,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (folder != null) FolderTag(folder)
            }
        },
        trailingContent = if (fav) {
            { Icon(Icons.Filled.Star, contentDescription = "Favourite", tint = StarGold) }
        } else null,
    )
}

@Composable
fun GroupHeader(title: String, count: Int) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text(count.toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun FolderCard(
    name: String,
    count: Int,
    color: Color,
    icon: ImageVector,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    ElevatedCard(
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column(Modifier.padding(16.dp)) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = color)
            }
            Spacer(Modifier.height(12.dp))
            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (count == 1) "1 PDF" else "$count PDFs",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(92.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (text.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            action()
        }
    }
}

@Composable
fun SelectionBar(actions: PdfActions, vm: LibraryViewModel, allPaths: List<String>) {
    val context = LocalContext.current
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = { actions.selection.clear() }) { Icon(Icons.Filled.Close, contentDescription = "Cancel") }
        },
        title = { Text("${actions.selection.size} selected") },
        actions = {
            IconButton(onClick = {
                actions.selection.clear()
                actions.selection.addAll(allPaths)
            }) { Icon(Icons.Outlined.SelectAll, contentDescription = "Select all") }
            IconButton(onClick = { actions.moveTargets = actions.selection.toList() }) {
                Icon(Icons.Outlined.Folder, contentDescription = "Move to folder")
            }
            IconButton(onClick = {
                vm.removeFromFolder(actions.selection.toList())
                toast(context, "Removed from folder")
                actions.selection.clear()
            }) { Icon(Icons.Outlined.RemoveCircleOutline, contentDescription = "Remove from folder") }
            IconButton(onClick = {
                vm.addFavorites(actions.selection.toList())
                toast(context, "Added to favourites")
                actions.selection.clear()
            }) { Icon(Icons.Outlined.StarBorder, contentDescription = "Add to favourites") }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    )
}

// ------------------------------------------------------------------
// Long-press sheet and dialogs
// ------------------------------------------------------------------

@Composable
private fun SheetItem(icon: ImageVector, label: String, tint: Color? = null, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { Icon(icon, contentDescription = null, tint = tint ?: MaterialTheme.colorScheme.onSurfaceVariant) },
        headlineContent = { Text(label) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
fun PdfActionLayer(
    vm: LibraryViewModel,
    actions: PdfActions,
    onOpen: (PdfFile) -> Unit,
    onPrint: (PdfFile) -> Unit,
) {
    val context = LocalContext.current

    actions.sheet?.let { pdf ->
        val folder = vm.folderOf(pdf.path)
        val fav = pdf.path in vm.favorites
        ModalBottomSheet(
            onDismissRequest = { actions.sheet = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PdfIcon()
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(pdf.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        formatSize(pdf.size) + "  •  " + (folder?.name ?: pdf.source),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SheetItem(Icons.Outlined.Visibility, "Open") {
                actions.sheet = null; onOpen(pdf)
            }
            SheetItem(Icons.Outlined.Print, "Print") {
                actions.sheet = null; onPrint(pdf)
            }
            SheetItem(Icons.Outlined.Folder, if (folder == null) "Move to folder" else "Move to another folder") {
                actions.sheet = null; actions.moveTargets = listOf(pdf.path)
            }
            if (folder != null) {
                SheetItem(Icons.Outlined.RemoveCircleOutline, "Remove from \"${folder.name}\"") {
                    vm.removeFromFolder(listOf(pdf.path))
                    actions.sheet = null
                    toast(context, "Removed from ${folder.name}")
                }
            }
            SheetItem(
                if (fav) Icons.Filled.Star else Icons.Outlined.StarBorder,
                if (fav) "Remove from favourites" else "Add to favourites",
                tint = if (fav) StarGold else null,
            ) {
                vm.toggleFavorite(pdf.path); actions.sheet = null
            }
            SheetItem(Icons.Outlined.Share, "Share") {
                actions.sheet = null; sharePdf(context, pdf)
            }
            SheetItem(Icons.Outlined.CheckCircle, "Select multiple") {
                actions.sheet = null
                actions.selection.clear()
                actions.selection.add(pdf.path)
            }
            SheetItem(Icons.Outlined.Info, "Details") {
                actions.sheet = null; actions.details = pdf
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    val targets = actions.moveTargets
    if (targets != null && !actions.newFolderForMove) {
        MoveDialog(
            folders = vm.folders,
            current = if (targets.size == 1) vm.assignments[targets[0]] else null,
            count = targets.size,
            onDismiss = { actions.moveTargets = null },
            onPick = { f ->
                vm.moveToFolder(targets, f.id)
                actions.moveTargets = null
                actions.selection.clear()
                toast(context, "Moved to ${f.name}")
            },
            onNewFolder = { actions.newFolderForMove = true },
        )
    }

    if (actions.newFolderForMove) {
        FolderEditDialog(
            title = "New folder",
            initialName = "",
            initialColor = FolderColors[0],
            confirmLabel = "Create & move",
            onDismiss = { actions.newFolderForMove = false },
        ) { name, color ->
            val id = vm.createFolder(name, color)
            actions.moveTargets?.let { vm.moveToFolder(it, id) }
            actions.moveTargets = null
            actions.newFolderForMove = false
            actions.selection.clear()
            toast(context, "Moved to ${name.trim()}")
        }
    }

    actions.details?.let { pdf ->
        DetailsDialog(pdf, vm.folderOf(pdf.path)?.name) { actions.details = null }
    }
}

@Composable
fun MoveDialog(
    folders: List<PdfFolder>,
    current: String?,
    count: Int,
    onDismiss: () -> Unit,
    onPick: (PdfFolder) -> Unit,
    onNewFolder: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count == 1) "Move to folder" else "Move $count PDFs to folder") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                if (folders.isEmpty()) {
                    Text("You have no folders yet. Tap \"New folder\" to create one.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                folders.forEach { f ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPick(f) }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null, tint = Color(f.color))
                        Spacer(Modifier.width(14.dp))
                        Text(f.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (f.id == current) Icon(Icons.Filled.Check, contentDescription = "Current", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onNewFolder) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New folder")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun FolderEditDialog(
    title: String,
    initialName: String,
    initialColor: Long,
    confirmLabel: String = "Create",
    onDismiss: () -> Unit,
    onConfirm: (String, Long) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var color by remember { mutableLongStateOf(initialColor) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Text("Colour", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(10.dp))
                FolderColors.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { c ->
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(c))
                                    .clickable { color = c },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (c == color) {
                                    Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = { onConfirm(name, color) }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun DetailsDialog(pdf: PdfFile, folderName: String?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Details") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                DetailLine("Name", pdf.name)
                DetailLine("Location", pdf.path)
                DetailLine("Size", formatSize(pdf.size))
                DetailLine("Modified", formatDateTime(pdf.modified))
                DetailLine("Source", pdf.source)
                DetailLine("Folder", folderName ?: "None")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
