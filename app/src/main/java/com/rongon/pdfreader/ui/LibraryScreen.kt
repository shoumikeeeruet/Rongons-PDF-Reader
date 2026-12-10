@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.rongon.pdfreader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rongon.pdfreader.data.PdfFile
import com.rongon.pdfreader.data.PdfFolder

private val TABS = listOf("All PDFs", "Folders", "Favourites", "Recent")

@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    onOpen: (PdfFile) -> Unit,
    onPrint: (PdfFile) -> Unit,
    onOpenFolder: (String) -> Unit,
) {
    val actions = rememberPdfActions()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var newFolder by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<PdfFolder?>(null) }
    var editFolder by remember { mutableStateOf<PdfFolder?>(null) }
    var deleteFolder by remember { mutableStateOf<PdfFolder?>(null) }

    BackHandler(enabled = actions.selection.isNotEmpty()) { actions.selection.clear() }
    BackHandler(enabled = searching && actions.selection.isEmpty()) {
        searching = false
        vm.query = ""
    }

    val groups = vm.groupedList
    val favorites = vm.favoriteList
    val recent = vm.recentList
    val visiblePaths = when (tab) {
        0 -> groups.flatMap { g -> g.second.map { it.path } }
        2 -> favorites.map { it.path }
        3 -> recent.map { it.path }
        else -> emptyList()
    }

    Scaffold(
        topBar = {
            Column {
                when {
                    actions.selection.isNotEmpty() -> SelectionBar(actions, vm, visiblePaths)
                    searching -> SearchTopBar(
                        query = vm.query,
                        onQuery = { vm.query = it },
                        onClose = { searching = false; vm.query = "" },
                    )
                    else -> TopAppBar(
                        title = {
                            Column {
                                Text("Rongon's PDF Reader", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    when {
                                        vm.loading && !vm.scannedOnce -> "Scanning your phone…"
                                        vm.pdfs.size == 1 -> "1 PDF on this phone"
                                        else -> "${vm.pdfs.size} PDFs on this phone"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        actions = {
                            IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, contentDescription = "Search") }
                            Box {
                                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Outlined.Tune, contentDescription = "Sort and arrange") }
                                ArrangeMenu(vm, menuOpen) { menuOpen = false }
                            }
                            IconButton(onClick = { vm.refresh(userRequested = true) }) { Icon(Icons.Filled.Refresh, contentDescription = "Scan again") }
                        },
                    )
                }
                TabRow(selectedTabIndex = tab) {
                    TABS.forEachIndexed { i, title ->
                        Tab(
                            selected = tab == i,
                            onClick = { tab = i; actions.selection.clear() },
                            text = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (tab == 1 && actions.selection.isEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { newFolder = true },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("New folder") },
                )
            }
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            when (tab) {
                0 -> PullToRefreshBox(isRefreshing = vm.loading, onRefresh = { vm.refresh(userRequested = true) }) {
                    when {
                        !vm.scannedOnce -> ScanningState()
                        groups.all { it.second.isEmpty() } -> if (vm.query.isNotBlank()) {
                            EmptyState(Icons.Outlined.Search, "No results", "No PDF matches \"${vm.query}\".")
                        } else {
                            EmptyState(Icons.Outlined.PictureAsPdf, "No PDFs found", "Download or copy some PDFs to your phone, then pull down to scan again.")
                        }
                        else -> GroupedPdfList(vm, actions, groups, onOpen)
                    }
                }
                1 -> FoldersGrid(vm, onOpenFolder) { folderMenu = it }
                2 -> SimplePdfList(
                    vm, actions, favorites, onOpen,
                    emptyIcon = Icons.Outlined.StarBorder,
                    emptyTitle = "No favourites yet",
                    emptyText = "Hold any PDF and choose \"Add to favourites\".",
                )
                3 -> SimplePdfList(
                    vm, actions, recent, onOpen,
                    emptyIcon = Icons.Outlined.History,
                    emptyTitle = "Nothing opened yet",
                    emptyText = "PDFs you open will show here.",
                )
            }
        }
    }

    PdfActionLayer(vm, actions, onOpen, onPrint)

    if (newFolder) {
        FolderEditDialog("New folder", "", FolderColors[0], "Create", onDismiss = { newFolder = false }) { name, color ->
            vm.createFolder(name, color)
            newFolder = false
        }
    }

    folderMenu?.let { f ->
        AlertDialog(
            onDismissRequest = { folderMenu = null },
            title = { Text(f.name) },
            text = { Text("Rename this folder, change its colour, or delete it. Deleting a folder never deletes your PDF files.") },
            confirmButton = {
                TextButton(onClick = { editFolder = f; folderMenu = null }) {
                    Icon(Icons.Outlined.Edit, contentDescription = null)
                    Text("  Edit")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteFolder = f; folderMenu = null }) {
                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Text("  Delete", color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }

    editFolder?.let { f ->
        FolderEditDialog("Edit folder", f.name, f.color, "Save", onDismiss = { editFolder = null }) { name, color ->
            vm.updateFolder(f.id, name, color)
            editFolder = null
        }
    }

    deleteFolder?.let { f ->
        DeleteFolderDialog(f, onDismiss = { deleteFolder = null }) {
            vm.deleteFolder(f.id)
            deleteFolder = null
        }
    }
}

@Composable
fun DeleteFolderDialog(folder: PdfFolder, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete folder?") },
        text = { Text("The folder \"${folder.name}\" will be removed. Your PDF files stay safe on your phone.") },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ScanningState() {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Text(
            "Finding all PDFs on your phone…",
            modifier = Modifier.padding(top = 16.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun GroupedPdfList(
    vm: LibraryViewModel,
    actions: PdfActions,
    groups: List<Pair<String, List<PdfFile>>>,
    onOpen: (PdfFile) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        groups.forEach { (title, items) ->
            if (title.isNotEmpty()) {
                stickyHeader(key = "header|$title", contentType = "header") { GroupHeader(title, items.size) }
            }
            items(items, key = { "$title|${it.path}" }, contentType = { "pdf" }) { pdf -> PdfRow(pdf, vm, actions, onOpen) }
        }
    }
}

@Composable
fun SimplePdfList(
    vm: LibraryViewModel,
    actions: PdfActions,
    list: List<PdfFile>,
    onOpen: (PdfFile) -> Unit,
    emptyIcon: androidx.compose.ui.graphics.vector.ImageVector,
    emptyTitle: String,
    emptyText: String,
) {
    if (list.isEmpty()) {
        EmptyState(emptyIcon, emptyTitle, emptyText)
    } else {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            items(list, key = { it.path }, contentType = { "pdf" }) { pdf -> PdfRow(pdf, vm, actions, onOpen) }
        }
    }
}

@Composable
fun FoldersGrid(vm: LibraryViewModel, onOpenFolder: (String) -> Unit, onLongPress: (PdfFolder) -> Unit) {
    val auto = vm.autoFolderList
    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 104.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionTitle("My folders", "Tap to open • Hold to rename or delete")
        }
        if (vm.folders.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "No folders yet. Tap \"New folder\" to make one, then hold any PDF and choose \"Move to folder\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        }
        items(vm.folders, key = { it.id }) { f ->
            FolderCard(
                name = f.name,
                count = vm.folderCount(f.id),
                color = Color(f.color),
                icon = Icons.Filled.Folder,
                onClick = { onOpenFolder(f.id) },
                onLongClick = { onLongPress(f) },
            )
        }
        if (auto.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                SectionTitle("Auto-arranged", "Sorted automatically by where each PDF came from")
            }
            items(auto, key = { "auto|" + it.first }) { (name, count) ->
                FolderCard(
                    name = name,
                    count = count,
                    color = MaterialTheme.colorScheme.tertiary,
                    icon = Icons.Outlined.Category,
                    onClick = { onOpenFolder(AUTO_PREFIX + name) },
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, subtitle: String) {
    Column(Modifier.padding(top = 12.dp, bottom = 2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ArrangeMenu(vm: LibraryViewModel, expanded: Boolean, onDismiss: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        MenuLabel("Sort by")
        SortMode.entries.forEach { m ->
            DropdownMenuItem(
                text = { Text(m.label) },
                onClick = { vm.setSortMode(m) },
                leadingIcon = { RadioMark(vm.sort == m) },
            )
        }
        DropdownMenuItem(
            text = { Text(if (vm.ascending) "Order: A→Z / oldest / smallest first" else "Order: Z→A / newest / largest first") },
            onClick = { vm.toggleOrder() },
            leadingIcon = { Icon(Icons.Filled.SwapVert, contentDescription = null) },
        )
        HorizontalDivider()
        MenuLabel("Auto-arrange")
        GroupMode.entries.forEach { g ->
            DropdownMenuItem(
                text = { Text(g.label) },
                onClick = { vm.setGroupMode(g); onDismiss() },
                leadingIcon = { RadioMark(vm.group == g) },
            )
        }
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun RadioMark(on: Boolean) {
    Icon(
        if (on) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked,
        contentDescription = null,
        tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun SearchTopBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search") }
        },
        title = {
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text("Search PDFs by name") },
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focus),
            )
        },
        actions = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Close, contentDescription = "Clear") }
            }
        },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
fun FolderScreen(
    vm: LibraryViewModel,
    key: String,
    onBack: () -> Unit,
    onOpen: (PdfFile) -> Unit,
    onPrint: (PdfFile) -> Unit,
) {
    val actions = rememberPdfActions()
    val isAuto = key.startsWith(AUTO_PREFIX)
    val folder = if (isAuto) null else vm.folders.firstOrNull { it.id == key }
    val title = if (isAuto) key.removePrefix(AUTO_PREFIX) else folder?.name ?: "Folder"
    val list = if (isAuto) vm.pdfsInSource(title) else vm.pdfsInFolder(key)
    var edit by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf(false) }

    LaunchedEffect(folder, isAuto) { if (!isAuto && folder == null) onBack() }
    BackHandler(enabled = actions.selection.isNotEmpty()) { actions.selection.clear() }

    Scaffold(
        topBar = {
            if (actions.selection.isNotEmpty()) {
                SelectionBar(actions, vm, list.map { it.path })
            } else {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                    },
                    title = {
                        Column {
                            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(
                                (if (list.size == 1) "1 PDF" else "${list.size} PDFs") + if (isAuto) "  •  auto-arranged" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        if (folder != null) {
                            IconButton(onClick = { edit = true }) { Icon(Icons.Outlined.Edit, contentDescription = "Edit folder") }
                            IconButton(onClick = { delete = true }) { Icon(Icons.Outlined.Delete, contentDescription = "Delete folder") }
                        }
                    },
                )
            }
        },
    ) { padding ->
        if (list.isEmpty()) {
            EmptyState(
                Icons.Outlined.FolderOpen,
                "This folder is empty",
                if (isAuto) "" else "Go back to All PDFs, hold any PDF and choose \"Move to folder\".",
                Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(bottom = 32.dp),
            ) {
                items(list, key = { it.path }, contentType = { "pdf" }) { pdf -> PdfRow(pdf, vm, actions, onOpen) }
            }
        }
    }

    PdfActionLayer(vm, actions, onOpen, onPrint)

    if (edit && folder != null) {
        FolderEditDialog("Edit folder", folder.name, folder.color, "Save", onDismiss = { edit = false }) { name, color ->
            vm.updateFolder(folder.id, name, color)
            edit = false
        }
    }
    if (delete && folder != null) {
        DeleteFolderDialog(folder, onDismiss = { delete = false }) {
            delete = false
            vm.deleteFolder(folder.id)
        }
    }
}
