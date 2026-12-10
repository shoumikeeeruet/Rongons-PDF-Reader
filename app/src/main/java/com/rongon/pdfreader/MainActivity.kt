package com.rongon.pdfreader

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rongon.pdfreader.data.PdfFile
import com.rongon.pdfreader.ui.EmptyState
import com.rongon.pdfreader.ui.FolderScreen
import com.rongon.pdfreader.ui.LibraryScreen
import com.rongon.pdfreader.ui.LibraryViewModel
import com.rongon.pdfreader.ui.PrintDialog
import com.rongon.pdfreader.ui.PrintTarget
import com.rongon.pdfreader.ui.RongonTheme
import com.rongon.pdfreader.ui.ViewerScreen
import com.rongon.pdfreader.ui.shareUri
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val external = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data
        setContent {
            RongonTheme {
                AppRoot(externalUri = if (savedInstanceState == null) external else null)
            }
        }
    }
}

sealed interface Screen {
    data object Library : Screen
    data class Viewer(val uri: Uri, val title: String) : Screen
    data class Folder(val key: String) : Screen
}

fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

private fun displayName(context: Context, uri: Uri): String {
    if (uri.scheme == "file") return File(uri.path ?: "document.pdf").name
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "PDF document"
    } catch (_: Exception) {
        "PDF document"
    }
}

@Composable
fun AppRoot(externalUri: Uri?) {
    val context = LocalContext.current
    val vm: LibraryViewModel = viewModel()
    var granted by remember { mutableStateOf(hasStorageAccess(context)) }
    val stack = remember { mutableStateListOf<Screen>(Screen.Library) }
    var printTarget by remember { mutableStateOf<PrintTarget?>(null) }

    LaunchedEffect(Unit) {
        if (externalUri != null) stack.add(Screen.Viewer(externalUri, displayName(context, externalUri)))
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        granted = hasStorageAccess(context)
        if (granted) vm.refreshIfStale()
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) vm.refresh(userRequested = true)
    }

    val requestAccess: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + context.packageName))
                )
            } catch (e: Exception) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val goBack: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.size > 1) { goBack() }

    val openPdf: (PdfFile) -> Unit = { pdf ->
        vm.markOpened(pdf.path)
        stack.add(Screen.Viewer(Uri.fromFile(File(pdf.path)), pdf.name))
    }
    val printPdf: (PdfFile) -> Unit = { pdf ->
        printTarget = PrintTarget(Uri.fromFile(File(pdf.path)), pdf.name, null)
    }

    when (val top = stack.last()) {
        is Screen.Viewer -> ViewerScreen(
            uri = top.uri,
            title = top.title,
            onBack = goBack,
            onPrint = { page -> printTarget = PrintTarget(top.uri, top.title, page) },
            onShare = { shareUri(context, top.uri) },
        )
        is Screen.Folder -> if (granted) {
            FolderScreen(vm, top.key, onBack = goBack, onOpen = openPdf, onPrint = printPdf)
        } else {
            PermissionScreen(requestAccess)
        }
        Screen.Library -> if (granted) {
            LibraryScreen(
                vm = vm,
                onOpen = openPdf,
                onPrint = printPdf,
                onOpenFolder = { key -> stack.add(Screen.Folder(key)) },
            )
        } else {
            PermissionScreen(requestAccess)
        }
    }

    printTarget?.let { target ->
        PrintDialog(target = target, onDismiss = { printTarget = null })
    }
}

@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    Scaffold { padding ->
        EmptyState(
            icon = Icons.Outlined.FolderOpen,
            title = "Allow access to your PDFs",
            text = "Rongon's PDF Reader needs permission to read your phone storage, so it can find and list every PDF on your phone. " +
                "Your files stay on your phone.\n\nOn the next screen, turn on \"Allow access to manage all files\".",
            modifier = Modifier.padding(padding),
        ) {
            Button(onClick = onGrant) { Text("Allow storage access") }
        }
    }
}
