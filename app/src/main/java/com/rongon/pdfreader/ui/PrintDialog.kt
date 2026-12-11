@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.rongon.pdfreader.ui

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.print.PrintJob
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.content.Context
import android.content.ContextWrapper
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

data class PrintTarget(val uri: Uri, val title: String, val currentPage: Int? = null)

private enum class PageScope { ALL, CURRENT, CUSTOM }

enum class PageSubset(val label: String) { ALL("All"), ODD("Odd pages"), EVEN("Even pages") }

enum class Quality(val label: String, val dpi: Int) {
    DRAFT("Draft", 150), STANDARD("Standard", 200), HIGH("High", 300),
}

enum class PaperSize(val label: String, val media: PrintAttributes.MediaSize) {
    A4("A4", PrintAttributes.MediaSize.ISO_A4),
    LETTER("Letter", PrintAttributes.MediaSize.NA_LETTER),
    LEGAL("Legal", PrintAttributes.MediaSize.NA_LEGAL),
}

data class DuplexPlan(val front: List<Int>, val back: List<Int>)

/**
 * Splits pages into front and back sides for printers that can only print one side.
 * Sheet n gets pages[2n] on the front and pages[2n+1] on the back.
 */
fun makeDuplexPlan(pages: List<Int>, reverseFront: Boolean, reverseBack: Boolean, blankForOdd: Boolean): DuplexPlan {
    val front = pages.filterIndexed { i, _ -> i % 2 == 0 }
    var back = pages.filterIndexed { i, _ -> i % 2 == 1 }
    if (blankForOdd && front.size > back.size) back = back + BLANK_PAGE
    return DuplexPlan(
        front = if (reverseFront) front.reversed() else front,
        back = if (reverseBack) back.reversed() else back,
    )
}

enum class PrintMode { ONE_SIDED, MANUAL_DUPLEX, RONGON_ODD, RONGON_EVEN, RONGON_DUPLEX }

/*
 * Rongon's Style — made for a printer that prints the LAST page it receives FIRST.
 * So the order sent to the printer is the opposite of the order the pages come out.
 */

/** Odd pages; page 1 comes out first (sent as ...5, 3, 1). */
fun rongonOdd(pages: List<Int>): List<Int> = pages.filter { it % 2 == 0 }.reversed()

/** Even pages; page 2 comes out first (sent as ...6, 4, 2). */
fun rongonEven(pages: List<Int>): List<Int> = pages.filter { it % 2 == 1 }.reversed()

data class RongonDuplex(val even: List<Int>, val odd: List<Int>)

/**
 * Step 1 = even pages, last even page comes out first (sent as 2, 4, 6).
 *          If the page count is odd, a blank comes out first (sent as 2, 4, blank).
 * Step 2 = odd pages, last odd page comes out first (sent as 1, 3, 5).
 */
fun rongonDuplex(pages: List<Int>): RongonDuplex {
    val odd = pages.filterIndexed { i, _ -> i % 2 == 0 }
    var even = pages.filterIndexed { i, _ -> i % 2 == 1 }
    if (pages.size % 2 == 1) even = even + BLANK_PAGE
    return RongonDuplex(even = even, odd = odd)
}

private const val PRINT_CHANNEL = "print_steps"

/** Rings a bell and shows a notification (when allowed). */
fun ringBellAndNotify(context: Context, title: String, text: String) {
    val app = context.applicationContext
    val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    try {
        RingtoneManager.getRingtone(app, sound)?.play()
    } catch (_: Exception) {
    }
    try {
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(PRINT_CHANNEL) == null) {
            val ch = NotificationChannel(PRINT_CHANNEL, "Printing steps", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Tells you when it is time to put the paper back"
                setSound(null, null) // the bell is played by the app itself
                enableVibration(true)
            }
            nm.createNotificationChannel(ch)
        }
        val allowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (!allowed || !nm.areNotificationsEnabled()) return
        val open = app.packageManager.getLaunchIntentForPackage(app.packageName)
        val pi = PendingIntent.getActivity(app, 7, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(app, PRINT_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(4711, n)
    } catch (_: Exception) {
    }
}

/** Parses "1-5, 8, 11-" into 0-based page indexes. Returns null if the text is not valid. */
fun parsePageRange(text: String, total: Int): List<Int>? {
    val out = LinkedHashSet<Int>()
    for (part in text.split(',', ';')) {
        val t = part.trim()
        if (t.isEmpty()) continue
        if (t.contains('-')) {
            val bits = t.split('-', limit = 2).map { it.trim() }
            val s = if (bits[0].isEmpty()) 1 else bits[0].toIntOrNull() ?: return null
            val e = if (bits[1].isEmpty()) total else bits[1].toIntOrNull() ?: return null
            if (s < 1 || e > total || s > e) return null
            for (i in s..e) out.add(i - 1)
        } else {
            val n = t.toIntOrNull() ?: return null
            if (n < 1 || n > total) return null
            out.add(n - 1)
        }
    }
    return if (out.isEmpty()) null else out.toList()
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private fun launchPrint(
    context: Context,
    target: PrintTarget,
    pages: List<Int>,
    options: PrintOptions,
    paper: PaperSize,
    suffix: String,
): Boolean = launchPrintJob(context, target, pages, options, paper, suffix) != null

private fun launchPrintJob(
    context: Context,
    target: PrintTarget,
    pages: List<Int>,
    options: PrintOptions,
    paper: PaperSize,
    suffix: String,
): PrintJob? {
    val activity = context.findActivity() ?: return null
    val pm = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return null
    val jobName = target.title.removeSuffix(".pdf").removeSuffix(".PDF") + suffix
    val attrs = PrintAttributes.Builder()
        .setMediaSize(paper.media)
        .setColorMode(if (options.grayscale) PrintAttributes.COLOR_MODE_MONOCHROME else PrintAttributes.COLOR_MODE_COLOR)
        .build()
    return try {
        pm.print(jobName, PdfPrintAdapter(activity, target.uri, jobName, pages, options), attrs)
    } catch (e: Exception) {
        null
    }
}

@Composable
fun PrintDialog(target: PrintTarget, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var pageCount by remember { mutableIntStateOf(-1) }
    var loadError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(target.uri) {
        val result: Result<Int> = withContext(Dispatchers.IO) {
            runCatching {
                val pfd = context.contentResolver.openFileDescriptor(target.uri, "r")
                    ?: throw IllegalStateException("Cannot open file")
                pfd.use { PdfRenderer(it).let { r -> val n = r.pageCount; r.close(); n } }
            }
        }
        result.onSuccess { pageCount = it }
        result.onFailure {
            loadError = if (it is SecurityException) "This PDF is password protected, so it cannot be printed."
            else "This PDF could not be read."
        }
    }

    // ---- options ----
    var scope by remember { mutableStateOf(PageScope.ALL) }
    var rangeText by remember { mutableStateOf("") }
    var subset by remember { mutableStateOf(PageSubset.ALL) }
    var mode by remember { mutableStateOf(PrintMode.ONE_SIDED) }
    val manualDuplex = mode == PrintMode.MANUAL_DUPLEX
    val rongonMode = mode == PrintMode.RONGON_ODD || mode == PrintMode.RONGON_EVEN || mode == PrintMode.RONGON_DUPLEX
    var reverseBack by remember { mutableStateOf(true) }
    var reverseFront by remember { mutableStateOf(false) }
    var blankForOdd by remember { mutableStateOf(true) }
    var quality by remember { mutableStateOf(Quality.STANDARD) }
    var paper by remember { mutableStateOf(PaperSize.A4) }
    var grayscale by remember { mutableStateOf(false) }
    var fitToPage by remember { mutableStateOf(true) }
    var autoRotate by remember { mutableStateOf(true) }

    // ---- flow: 0 = options, 1 = waiting to print back side, 2 = finished ----
    var stage by remember { mutableIntStateOf(0) }
    var plan by remember { mutableStateOf<DuplexPlan?>(null) }

    // ---- Rongon's Style Duplex: stage 10 = even pages sent, waiting for the printer ----
    var rPlan by remember { mutableStateOf<RongonDuplex?>(null) }
    var rJob by remember { mutableStateOf<PrintJob?>(null) }
    var evenDone by remember { mutableStateOf(false) }
    var jobStatus by remember { mutableStateOf("Waiting for you to confirm in the print screen…") }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(rJob) {
        val job = rJob ?: return@LaunchedEffect
        evenDone = false
        while (isActive) {
            delay(1000)
            val state = try {
                when {
                    job.isCompleted -> "done"
                    job.isFailed -> "failed"
                    job.isCancelled -> "cancelled"
                    job.isBlocked -> "blocked"
                    job.isStarted -> "printing"
                    job.isQueued -> "queued"
                    else -> "waiting"
                }
            } catch (_: Exception) { "waiting" }
            when (state) {
                "done" -> {
                    evenDone = true
                    jobStatus = "Even pages are printed."
                    ringBellAndNotify(
                        context,
                        "Even pages are printed",
                        "Put the pages back into the printer, then tap \"Print odd pages\".",
                    )
                    break
                }
                "failed" -> { jobStatus = "The printer reported a problem. Check the printer, then tap \"Print even pages again\"."; break }
                "cancelled" -> { jobStatus = "The even pages print job was cancelled. Tap \"Print even pages again\" to retry."; break }
                "blocked" -> jobStatus = "The printer is waiting (check paper or ink)…"
                "printing" -> jobStatus = "Printing even pages…"
                "queued" -> jobStatus = "Sending even pages to the printer…"
            }
        }
    }

    val selected: List<Int>? = if (pageCount <= 0) null else {
        val base = when (scope) {
            PageScope.ALL -> (0 until pageCount).toList()
            PageScope.CURRENT -> listOf((target.currentPage ?: 0).coerceIn(0, pageCount - 1))
            PageScope.CUSTOM -> parsePageRange(rangeText, pageCount)
        }
        if (rongonMode) base else base?.filter {
            when (subset) {
                PageSubset.ALL -> true
                PageSubset.ODD -> it % 2 == 0   // page 1, 3, 5... (0-based index is even)
                PageSubset.EVEN -> it % 2 == 1
            }
        }
    }
    val options = PrintOptions(quality.dpi, grayscale, fitToPage, autoRotate)
    val count = selected?.size ?: 0
    val previewPlan = if (manualDuplex && selected != null) makeDuplexPlan(selected, reverseFront, reverseBack, blankForOdd) else null

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                        },
                        title = {
                            Column {
                                Text("Print", fontWeight = FontWeight.SemiBold)
                                Text(
                                    target.title + if (pageCount > 0) "  •  $pageCount pages" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        },
                    )
                },
                bottomBar = {
                    if (loadError == null && pageCount > 0) {
                        Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(16.dp)
                            ) {
                                when (stage) {
                                    0 -> {
                                        Text(
                                            when {
                                                selected == null -> "Enter valid page numbers"
                                                count == 0 -> "No pages match your choice"
                                                mode == PrintMode.RONGON_ODD -> "${rongonOdd(selected).size} odd pages  •  page 1 comes out first"
                                                mode == PrintMode.RONGON_EVEN -> "${rongonEven(selected).size} even pages  •  page 2 comes out first"
                                                mode == PrintMode.RONGON_DUPLEX -> rongonDuplex(selected).let { r ->
                                                    "${r.odd.size} sheets  •  step 1: ${selected.size / 2} even pages" +
                                                        (if (selected.size % 2 == 1) " + 1 blank" else "") + ", step 2: ${r.odd.size} odd pages"
                                                }
                                                previewPlan != null -> "${previewPlan.front.size} sheets of paper  •  front ${previewPlan.front.size} pages, back ${previewPlan.back.size} pages"
                                                else -> "$count pages  •  $count sheets of paper"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Button(
                                            enabled = count > 0,
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = {
                                                val pages = selected.orEmpty()
                                                if (pages.isEmpty()) {
                                                    toast(context, "Choose at least one page")
                                                } else if (mode == PrintMode.RONGON_ODD || mode == PrintMode.RONGON_EVEN) {
                                                    val list = if (mode == PrintMode.RONGON_ODD) rongonOdd(pages) else rongonEven(pages)
                                                    val label = if (mode == PrintMode.RONGON_ODD) " - odd pages" else " - even pages"
                                                    if (list.isEmpty()) toast(context, "There are no such pages in your selection")
                                                    else if (launchPrint(context, target, list, options, paper, label)) onDismiss()
                                                    else toast(context, "Printing is not available on this phone")
                                                } else if (mode == PrintMode.RONGON_DUPLEX) {
                                                    if (pages.size < 2) {
                                                        toast(context, "Choose at least 2 pages for duplex")
                                                    } else {
                                                        val r = rongonDuplex(pages)
                                                        rPlan = r
                                                        val job = launchPrintJob(context, target, r.even, options, paper, " - step 1 even pages")
                                                        if (job != null) {
                                                            jobStatus = "Waiting for you to confirm in the print screen…"
                                                            rJob = job
                                                            stage = 10
                                                        } else toast(context, "Printing is not available on this phone")
                                                    }
                                                } else if (!manualDuplex) {
                                                    if (launchPrint(context, target, pages, options, paper, "")) onDismiss()
                                                    else toast(context, "Printing is not available on this phone")
                                                } else {
                                                    val p = makeDuplexPlan(pages, reverseFront, reverseBack, blankForOdd)
                                                    plan = p
                                                    if (launchPrint(context, target, p.front, options, paper, " - front side")) stage = 1
                                                    else toast(context, "Printing is not available on this phone")
                                                }
                                            },
                                        ) {
                                            Icon(Icons.Outlined.Print, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                when (mode) {
                                                    PrintMode.MANUAL_DUPLEX -> "Print front side"
                                                    PrintMode.RONGON_ODD -> "Print odd pages"
                                                    PrintMode.RONGON_EVEN -> "Print even pages"
                                                    PrintMode.RONGON_DUPLEX -> "Step 1: print even pages"
                                                    else -> "Continue to printer"
                                                }
                                            )
                                        }
                                    }
                                    1 -> {
                                        val p = plan
                                        Button(
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = {
                                                if (p != null && launchPrint(context, target, p.back, options, paper, " - back side")) stage = 2
                                            },
                                        ) {
                                            Icon(Icons.Outlined.Flip, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Print back side (${p?.back?.size ?: 0} pages)")
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedButton(
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = { if (p != null) launchPrint(context, target, p.front, options, paper, " - front side") },
                                        ) { Text("Print front side again") }
                                    }
                                    10 -> {
                                        val r = rPlan
                                        Button(
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = {
                                                if (r != null && launchPrint(context, target, r.odd, options, paper, " - step 2 odd pages")) stage = 2
                                            },
                                        ) {
                                            Icon(Icons.Outlined.Print, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text("Step 2: print odd pages (${r?.odd?.size ?: 0})")
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedButton(
                                            modifier = Modifier.fillMaxWidth(),
                                            onClick = {
                                                if (r != null) {
                                                    val job = launchPrintJob(context, target, r.even, options, paper, " - step 1 even pages")
                                                    if (job != null) {
                                                        jobStatus = "Waiting for you to confirm in the print screen…"
                                                        rJob = job
                                                    }
                                                }
                                            },
                                        ) { Text("Print even pages again") }
                                    }
                                    else -> {
                                        Button(modifier = Modifier.fillMaxWidth(), onClick = onDismiss) { Text("Done") }
                                    }
                                }
                            }
                        }
                    }
                },
            ) { padding ->
                Column(
                    Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val err = loadError
                    when {
                        err != null -> EmptyState(Icons.Outlined.ErrorOutline, "Can't print", err)
                        pageCount < 0 -> Row(Modifier.fillMaxWidth().padding(40.dp), horizontalArrangement = Arrangement.Center) {
                            CircularProgressIndicator()
                        }
                        stage == 1 -> SideTwoInstructions(plan)
                        stage == 10 -> RongonStepTwoCard(evenDone, jobStatus, rPlan)
                        stage == 2 -> OptionCard("All done", Icons.Outlined.CheckCircle) {
                            Text("Both sides have been sent to the printer. Check that the back pages match the front pages.")
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "If the back side came out in the wrong order or upside down, print again and change the " +
                                    "\"Reverse order\" options, or turn the stack the other way when you put it back.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        else -> {
                            // ---------------- Pages ----------------
                            OptionCard("Pages", Icons.Outlined.Description) {
                                ChoiceRow("All pages", "Pages 1 to $pageCount", scope == PageScope.ALL) { scope = PageScope.ALL }
                                if (target.currentPage != null) {
                                    val cur = target.currentPage.coerceIn(0, pageCount - 1) + 1
                                    ChoiceRow("Current page", "Page $cur only", scope == PageScope.CURRENT) { scope = PageScope.CURRENT }
                                }
                                ChoiceRow("Choose pages", "Example: 1-5, 8, 11-13", scope == PageScope.CUSTOM) { scope = PageScope.CUSTOM }
                                if (scope == PageScope.CUSTOM) {
                                    val bad = rangeText.isNotBlank() && parsePageRange(rangeText, pageCount) == null
                                    OutlinedTextField(
                                        value = rangeText,
                                        onValueChange = { v -> rangeText = v.filter { it.isDigit() || it == ',' || it == '-' || it == ' ' } },
                                        label = { Text("Pages to print") },
                                        placeholder = { Text("1-5, 8, 11-13") },
                                        singleLine = true,
                                        isError = bad,
                                        supportingText = {
                                            Text(if (bad) "Use numbers from 1 to $pageCount, like 1-3, 6" else "Use commas and dashes")
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                    )
                                }
                                if (!rongonMode) {
                                    Spacer(Modifier.height(8.dp))
                                    Text("Include", style = MaterialTheme.typography.labelLarge)
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        PageSubset.entries.forEach { s ->
                                            FilterChip(selected = subset == s, onClick = { subset = s }, label = { Text(s.label) })
                                        }
                                    }
                                }
                            }

                            // ---------------- Sides ----------------
                            OptionCard("Sides", Icons.Outlined.Flip) {
                                ChoiceRow("One-sided", "Each page on its own sheet", mode == PrintMode.ONE_SIDED) { mode = PrintMode.ONE_SIDED }
                                ChoiceRow(
                                    "Two-sided (manual)",
                                    "For printers without duplex. The app prints the front sides first, then you put the paper back and it prints the back sides.",
                                    manualDuplex,
                                ) { mode = PrintMode.MANUAL_DUPLEX }
                                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                Text("Rongon's Style", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                ChoiceRow("Rongon's Style Odd", "Odd pages only. Page 1 comes out first.", mode == PrintMode.RONGON_ODD) { mode = PrintMode.RONGON_ODD }
                                ChoiceRow("Rongon's Style Even", "Even pages only. Page 2 comes out first.", mode == PrintMode.RONGON_EVEN) { mode = PrintMode.RONGON_EVEN }
                                ChoiceRow(
                                    "Rongon's Style Duplex",
                                    "Step 1: even pages, last even page comes out first (blank first if the page count is odd). " +
                                        "A bell rings when done. Step 2: odd pages, last odd page comes out first.",
                                    mode == PrintMode.RONGON_DUPLEX,
                                ) {
                                    mode = PrintMode.RONGON_DUPLEX
                                    if (Build.VERSION.SDK_INT >= 33 &&
                                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                                    ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                                if (manualDuplex) {
                                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                    SwitchRow("Reverse order for back side", "Recommended for most printers", reverseBack) { reverseBack = it }
                                    SwitchRow("Reverse order for front side", "Turn on only if your printer stacks pages face up", reverseFront) { reverseFront = it }
                                    SwitchRow("Blank back for the last sheet", "Keeps pages matched when the page count is odd", blankForOdd) { blankForOdd = it }
                                    Spacer(Modifier.height(6.dp))
                                    InfoNote("Tip: try a small test (2–4 pages) first to learn how your printer takes paper back. Then keep these settings.")
                                }
                            }

                            // ---------------- Paper & quality ----------------
                            OptionCard("Paper & quality", Icons.Outlined.Tune) {
                                Text("Paper size", style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PaperSize.entries.forEach { p ->
                                        FilterChip(selected = paper == p, onClick = { paper = p }, label = { Text(p.label) })
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Text("Print quality", style = MaterialTheme.typography.labelLarge)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Quality.entries.forEach { q ->
                                        FilterChip(selected = quality == q, onClick = { quality = q }, label = { Text("${q.label} (${q.dpi} dpi)") })
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                SwitchRow("Black & white", "Saves colour ink", grayscale) { grayscale = it }
                                SwitchRow("Fit page to paper", "Turn off to fill the whole sheet (edges may be cut)", fitToPage) { fitToPage = it }
                                SwitchRow("Auto-rotate", "Turns landscape pages to fit the paper", autoRotate) { autoRotate = it }
                            }

                            InfoNote("You will choose the printer and number of copies on the next screen.")
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RongonStepTwoCard(evenDone: Boolean, status: String, plan: RongonDuplex?) {
    OptionCard(if (evenDone) "Step 1 finished 🔔" else "Step 1: printing even pages", Icons.Outlined.Flip) {
        if (!evenDone) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(status, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "You will hear a bell and get a notification when the even pages are done. " +
                    "You can leave this screen open or switch to another app.",
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text("Even pages are printed.", fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(10.dp))
            Text(
                "Wait until the paper stops coming out. Then put the printed pages back into the printer your way, " +
                    "and tap \"Step 2: print odd pages\".",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(10.dp))
        val odd = plan?.odd?.size ?: 0
        InfoNote("Step 2 prints $odd odd pages. The last odd page comes out first.")
    }
}

@Composable
private fun SideTwoInstructions(plan: DuplexPlan?) {
    OptionCard("Now print the back side", Icons.Outlined.Flip) {
        Text(
            "The front side (${plan?.front?.size ?: 0} pages) was sent to the printer.",
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(10.dp))
        val steps = listOf(
            "Wait until all front pages have finished printing.",
            "Take the printed pages out. Do not change their order.",
            "Turn the whole stack over so the blank side will be printed, and put it back in the paper tray. Keep the top edge of the pages going into the printer the same way as before.",
            "Tap \"Print back side\" below.",
        )
        steps.forEachIndexed { i, s ->
            Row(Modifier.padding(vertical = 4.dp)) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                ) {
                    Text(
                        "${i + 1}",
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(top = 2.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(s, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        InfoNote("If the back pages come out upside down, turn the stack the other way (rotate it) next time.")
    }
}

@Composable
private fun OptionCard(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun ChoiceRow(label: String, sub: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .toggleable(value = checked, onValueChange = onChange, role = Role.Switch)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun InfoNote(text: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
