@file:OptIn(ExperimentalMaterial3Api::class)

package com.rongon.pdfreader.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Pageview
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/** Wraps Android's PdfRenderer with a bitmap cache. Rendering is serialised with a mutex. */
class PdfDoc private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) {
    val pageCount: Int = renderer.pageCount
    val sizes: List<Pair<Int, Int>>
    private val mutex = Mutex()
    @Volatile
    private var closed = false
    private val cache: LruCache<String, Bitmap>

    init {
        sizes = (0 until pageCount).map { i ->
            val p = renderer.openPage(i)
            val s = p.width to p.height
            p.close()
            s
        }
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024 / 5).toInt()
        cache = object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    suspend fun render(index: Int, widthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = "$index-$widthPx"
        cache.get(key)?.let { return@withContext it }
        mutex.withLock {
            if (closed) return@withLock null
            val page = renderer.openPage(index)
            try {
                val h = (widthPx.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(widthPx, h, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(android.graphics.Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                cache.put(key, bmp)
                bmp
            } catch (e: Throwable) {
                null
            } finally {
                page.close()
            }
        }
    }

    fun close() {
        CoroutineScope(Dispatchers.IO).launch {
            mutex.withLock {
                if (!closed) {
                    closed = true
                    cache.evictAll()
                    try { renderer.close() } catch (_: Exception) {}
                    try { pfd.close() } catch (_: Exception) {}
                }
            }
        }
    }

    companion object {
        fun open(context: Context, uri: Uri): PdfDoc {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: throw IOException("Cannot open file")
            return try {
                PdfDoc(pfd, PdfRenderer(pfd))
            } catch (e: Exception) {
                pfd.close()
                throw e
            }
        }
    }
}

sealed interface ViewerState {
    data object Loading : ViewerState
    data class Ready(val doc: PdfDoc) : ViewerState
    data class Error(val message: String) : ViewerState
}

@Composable
fun ViewerScreen(
    uri: Uri,
    title: String,
    onBack: () -> Unit,
    onPrint: (currentPage: Int) -> Unit,
    onShare: () -> Unit,
) {
    val context = LocalContext.current
    var state by remember(uri) { mutableStateOf<ViewerState>(ViewerState.Loading) }

    LaunchedEffect(uri) {
        state = withContext(Dispatchers.IO) {
            try {
                ViewerState.Ready(PdfDoc.open(context, uri))
            } catch (e: SecurityException) {
                ViewerState.Error("This PDF is password protected, so it cannot be opened here.")
            } catch (e: Exception) {
                ViewerState.Error("This file could not be opened. It may be damaged or not a real PDF.")
            }
        }
    }
    DisposableEffect(uri) {
        onDispose { (state as? ViewerState.Ready)?.doc?.close() }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var showGoTo by remember { mutableStateOf(false) }
    val currentPage by remember { derivedStateOf { listState.firstVisibleItemIndex } }
    val ready = state as? ViewerState.Ready
    val viewerBg = if (isSystemInDarkTheme()) Color(0xFF151517) else Color(0xFFE6E6EA)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                title = {
                    Column {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        if (ready != null) {
                            Text(
                                "Page ${currentPage + 1} of ${ready.doc.pageCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                actions = {
                    if (ready != null) {
                        IconButton(onClick = { showGoTo = true }) { Icon(Icons.Outlined.Pageview, contentDescription = "Go to page") }
                        IconButton(onClick = { onPrint(currentPage) }) { Icon(Icons.Outlined.Print, contentDescription = "Print") }
                    }
                    IconButton(onClick = onShare) { Icon(Icons.Outlined.Share, contentDescription = "Share") }
                },
            )
        },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .background(viewerBg)
        ) {
            when (val s = state) {
                ViewerState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                is ViewerState.Error -> EmptyState(Icons.Outlined.ErrorOutline, "Can't open this PDF", s.message)
                is ViewerState.Ready -> {
                    BoxWithConstraints(
                        Modifier
                            .fillMaxSize()
                            .clipToBounds()
                            // Pinch to zoom (two fingers). Single-finger drags still scroll the pages.
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val pressed = event.changes.count { it.pressed }
                                        if (pressed >= 2) {
                                            val zoom = event.calculateZoom()
                                            val pan = event.calculatePan()
                                            scale = (scale * zoom).coerceIn(1f, 5f)
                                            val maxX = size.width * (scale - 1f) / 2f
                                            offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        } else if (scale > 1f) {
                                            val pan = event.calculatePan()
                                            val maxX = size.width * (scale - 1f) / 2f
                                            offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                        }
                                    } while (event.changes.any { it.pressed })
                                    if (scale < 1.03f) {
                                        scale = 1f
                                        offsetX = 0f
                                    }
                                }
                            }
                            .pointerInput(Unit) {
                                detectTapGestures(onDoubleTap = {
                                    if (scale > 1f) {
                                        scale = 1f
                                        offsetX = 0f
                                    } else {
                                        scale = 2.5f
                                    }
                                })
                            }
                    ) {
                        val widthPx = constraints.maxWidth
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offsetX
                                },
                            contentPadding = PaddingValues(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(s.doc.pageCount) { i -> PdfPageView(s.doc, i, widthPx) }
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp),
                        shape = RoundedCornerShape(50),
                        color = Color.Black.copy(alpha = 0.65f),
                    ) {
                        Text(
                            "${currentPage + 1} / ${s.doc.pageCount}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }

    if (showGoTo && ready != null) {
        var text by remember { mutableStateOf("") }
        val total = ready.doc.pageCount
        val number = text.toIntOrNull()
        val valid = number != null && number in 1..total
        AlertDialog(
            onDismissRequest = { showGoTo = false },
            title = { Text("Go to page") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v -> text = v.filter { it.isDigit() }.take(6) },
                    label = { Text("Page number (1 - $total)") },
                    singleLine = true,
                    isError = text.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            },
            confirmButton = {
                TextButton(enabled = valid, onClick = {
                    val n = number ?: 1
                    scope.launch { listState.scrollToItem(n - 1) }
                    showGoTo = false
                }) { Text("Go") }
            },
            dismissButton = { TextButton(onClick = { showGoTo = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PdfPageView(doc: PdfDoc, index: Int, containerWidthPx: Int) {
    val (pw, ph) = doc.sizes[index]
    val sidePadPx = with(LocalDensity.current) { 10.dp.roundToPx() }
    val targetW = (containerWidthPx - sidePadPx * 2).coerceAtLeast(1)
    // Render a bit larger than the screen so text stays sharp when zoomed in.
    val renderW = (targetW * 1.5f).toInt().coerceAtMost(3000)
    var bmp by remember(index, renderW) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(index, renderW) { bmp = doc.render(index, renderW) }

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .aspectRatio(pw.toFloat() / ph.toFloat().coerceAtLeast(1f))
            .shadow(3.dp)
            .background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = "Page ${index + 1}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
            )
        } else {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
        }
    }
}
