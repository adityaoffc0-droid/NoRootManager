package com.aditzmods.norootmanager.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aditzmods.norootmanager.R
import com.aditzmods.norootmanager.adb.AdbHub
import com.aditzmods.norootmanager.adb.ConnState
import com.aditzmods.norootmanager.adb.PairingService
import com.aditzmods.norootmanager.fs.ARC_EXT
import com.aditzmods.norootmanager.fs.FileItem
import com.aditzmods.norootmanager.fs.Sh
import com.aditzmods.norootmanager.fs.fmtSize

const val CHANNEL_URL = "https://whatsapp.com/channel/0029VbEO1q52v1Ilbyazeh2I"

val TEXT_EXT = setOf("txt", "log", "xml", "json", "md", "html", "htm", "js", "css", "kt", "java", "smali", "sh",
    "prop", "properties", "conf", "ini", "yml", "yaml", "csv", "cfg", "py", "gradle", "pro", "rc", "mf", "sql", "toml",
    "lang", "mcmeta", "mcfunction", "material", "fragment", "vertex", "geometry", "bat", "lua", "tsv")
val IMG_EXT = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeState.mode = Prefs.theme(this)
        Perm.refresh()
        setContent { AppTheme { Root() } }
    }

    override fun onResume() {
        super.onResume()
        Perm.refresh()
    }
}

private const val E0 = "/storage/emulated/0"
private const val MC = "$E0/Android/data/com.mojang.minecraftpe/files/games/com.mojang"

val QUICK_DIRS = listOf(
    "Internal" to E0, "DCIM" to "$E0/DCIM", "Pictures" to "$E0/Pictures", "Download" to "$E0/Download",
    "Documents" to "$E0/Documents", "Music" to "$E0/Music", "Movies" to "$E0/Movies",
    "Android" to "$E0/Android", "Android/data" to "$E0/Android/data", "Android/obb" to "$E0/Android/obb",
    "Android/media" to "$E0/Android/media", "Minecraft" to MC,
    "Storage" to "/storage", "tmp" to "/data/local/tmp", "Root /" to "/"
)

/** Daftar lengkap direktori Android (dialog "All directories"). */
val ALL_DIRS: List<Pair<String, List<Pair<String, String>>>> = listOf(
    "Storage" to listOf("Internal storage" to E0, "All volumes (SD card / USB)" to "/storage", "sdcard (link)" to "/sdcard"),
    "Media" to listOf(
        "DCIM" to "$E0/DCIM", "DCIM/Camera" to "$E0/DCIM/Camera", "Pictures" to "$E0/Pictures",
        "Pictures/Screenshots" to "$E0/Pictures/Screenshots", "Movies" to "$E0/Movies", "Music" to "$E0/Music",
        "Podcasts" to "$E0/Podcasts", "Audiobooks" to "$E0/Audiobooks", "Recordings" to "$E0/Recordings",
        "Alarms" to "$E0/Alarms", "Notifications" to "$E0/Notifications", "Ringtones" to "$E0/Ringtones"
    ),
    "Files" to listOf("Download" to "$E0/Download", "Documents" to "$E0/Documents"),
    "Android" to listOf(
        "Android" to "$E0/Android", "Android/data" to "$E0/Android/data", "Android/obb" to "$E0/Android/obb",
        "Android/media" to "$E0/Android/media"
    ),
    "Minecraft" to listOf(
        "com.mojang (Android/data)" to MC, "com.mojang (games)" to "$E0/games/com.mojang",
        "minecraftWorlds" to "$MC/minecraftWorlds", "resource_packs" to "$MC/resource_packs",
        "behavior_packs" to "$MC/behavior_packs", "development_resource_packs" to "$MC/development_resource_packs",
        "development_behavior_packs" to "$MC/development_behavior_packs"
    ),
    "System (needs ADB)" to listOf(
        "/data/local/tmp" to "/data/local/tmp", "/data/local" to "/data/local", "/data/app" to "/data/app",
        "/data" to "/data", "/system" to "/system", "/system/app" to "/system/app", "/system/priv-app" to "/system/priv-app",
        "/vendor" to "/vendor", "/product" to "/product", "/mnt" to "/mnt", "Root /" to "/"
    )
)

enum class Screen { CONNECT, FILES, EDITOR, TERMINAL }

fun requestAllFiles(ctx: Context) {
    val pkg = Uri.parse("package:${ctx.packageName}")
    try {
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg))
    } catch (e: Exception) {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }
}

@Composable
fun Root(vm: FilesVM = viewModel()) {
    val st by AdbHub.state.collectAsState()
    var screen by remember { mutableStateOf(Screen.CONNECT) }
    var showUpdate by rememberSaveable { mutableStateOf(true) }
    var askAll by rememberSaveable { mutableStateOf(true) }

    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) perm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    LaunchedEffect(st, vm.offline) {
        val ok = st == ConnState.CONNECTED || vm.offline
        if (ok && screen == Screen.CONNECT) { screen = Screen.FILES; vm.open(vm.path) }
        else if (!ok && screen != Screen.CONNECT) screen = Screen.CONNECT
    }
    LaunchedEffect(Perm.allFiles) { if (screen == Screen.FILES) vm.reload() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (screen) {
            Screen.CONNECT -> ConnectScreen(onOffline = { vm.offline = true })
            Screen.FILES -> FilesScreen(vm, { screen = Screen.EDITOR }, { screen = Screen.TERMINAL })
            Screen.EDITOR -> EditorScreen(vm) { screen = Screen.FILES }
            Screen.TERMINAL -> TerminalScreen(vm) { screen = Screen.FILES }
        }
    }
    if (showUpdate) UpdateDialog { showUpdate = false }
    else if (!Perm.allFiles && askAll) PermDialog { askAll = false }
}

// ---------------------------------------------------------------- Dialogs
@Composable
fun UpdateDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onClose) {
        Surface(
            shape = RoundedCornerShape(28.dp), color = cs.surfaceContainerHigh,
            border = BorderStroke(1.dp, cs.outlineVariant)
        ) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painterResource(R.drawable.logo_icon), null,
                    Modifier.size(84.dp).clip(RoundedCornerShape(22.dp))
                )
                Spacer(Modifier.height(16.dp))
                Text("Update Official", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Get the latest updates, releases, and official support through our WhatsApp channel.",
                    textAlign = TextAlign.Center, color = cs.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL_URL))) },
                    modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Default.Link, null); Spacer(Modifier.width(8.dp))
                    Text("Channel", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onClose, modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text("Close") }
            }
        }
    }
}

@Composable
fun PermDialog(onLater: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onLater,
        icon = { Icon(Icons.Default.FolderOpen, null) },
        title = { Text("Allow access to all files") },
        text = {
            Text(
                "Needed so the app can browse, search, copy, move and extract files on your storage quickly. " +
                    "You'll be taken to Settings — turn on \"Allow access to manage all files\" for this app."
            )
        },
        confirmButton = { Button({ requestAllFiles(ctx) }) { Text("Open Settings") } },
        dismissButton = { TextButton(onLater) { Text("Later") } }
    )
}

@Composable
fun ThemeDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Theme") },
        text = {
            Column {
                listOf("System default" to 0, "Light" to 1, "Dark" to 2).forEach { (n, m) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .clickable { ThemeState.set(ctx, m) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = ThemeState.mode == m, onClick = { ThemeState.set(ctx, m) })
                        Text(n)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Close") } }
    )
}

@Composable
fun ThemeButton() {
    var open by remember { mutableStateOf(false) }
    IconButton({ open = true }) {
        Icon(
            when (ThemeState.mode) {
                1 -> Icons.Default.LightMode
                2 -> Icons.Default.DarkMode
                else -> Icons.Default.BrightnessAuto
            }, "Theme"
        )
    }
    if (open) ThemeDialog { open = false }
}

// ---------------------------------------------------------------- Connect
@Composable
fun ConnectScreen(onOffline: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val st by AdbHub.state.collectAsState()
    val msg by AdbHub.message.collectAsState()
    fun svc(action: String) = ctx.startForegroundService(
        Intent(ctx, PairingService::class.java).setAction(action)
    )
    val busy = st == ConnState.SEARCHING || st == ConnState.WAIT_CODE ||
        st == ConnState.PAIRING || st == ConnState.CONNECTING

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { ThemeButton() }
        Image(
            painterResource(R.drawable.logo), "Logo",
            Modifier.fillMaxWidth(0.6f).clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.FillWidth
        )
        Spacer(Modifier.height(14.dp))
        Text("NO ROOT MANAGER", fontSize = 22.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
        Text("Manage Android files without root", color = cs.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))

        Surface(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
            color = cs.surfaceContainer, border = BorderStroke(1.dp, cs.outlineVariant)
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(
                        if (st == ConnState.ERROR) Icons.Default.LinkOff else Icons.Default.Link, null,
                        Modifier.size(18.dp), tint = cs.primary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("Status", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(6.dp))
                SelectionContainer {
                    Text(msg, color = if (st == ConnState.ERROR) cs.error else cs.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        Surface(
            Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
            color = cs.surfaceContainer, border = BorderStroke(1.dp, cs.outlineVariant)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("How to connect", fontWeight = FontWeight.Bold)
                listOf(
                    "Enable Developer options and connect to Wi-Fi.",
                    "Tap \"Start Pairing\" below.",
                    "Open Developer options → Wireless debugging → Pair device with pairing code.",
                    "Pull down the notification, tap \"Enter code\", and type the 6-digit code."
                ).forEachIndexed { i, s ->
                    Row {
                        Text("${i + 1}.", fontWeight = FontWeight.Bold, color = cs.primary, modifier = Modifier.width(24.dp))
                        Text(s, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))

        Button(
            onClick = { if (busy) svc(PairingService.A_STOP) else svc(PairingService.A_START) },
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)
        ) { Text(if (busy) "Cancel" else "Start Pairing", fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { svc(PairingService.A_CONNECT) }, enabled = !busy,
            modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp)
        ) { Text("Reconnect (already paired)") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) },
            modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp)
        ) { Text("Open Developer Options") }
        Spacer(Modifier.height(8.dp))
        FilledTonalButton(
            onClick = { if (Perm.allFiles) onOffline() else requestAllFiles(ctx) },
            modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp)
        ) {
            Icon(if (Perm.allFiles) Icons.Default.FolderOpen else Icons.Default.Security, null)
            Spacer(Modifier.width(8.dp))
            Text(if (Perm.allFiles) "Browse files without ADB" else "Allow all files access")
        }
        Spacer(Modifier.height(12.dp))
    }
}

// ---------------------------------------------------------------- Files
sealed interface Dlg {
    data object NewFolder : Dlg
    data object NewFile : Dlg
    data class Rename(val item: FileItem) : Dlg
    data class Chmod(val item: FileItem) : Dlg
    data class Delete(val paths: List<String>) : Dlg
    data class Menu(val item: FileItem) : Dlg
    data class Extract(val paths: List<String>?, val initial: String) : Dlg
    data class Compress(val paths: List<String>, val initial: String) : Dlg
}

private fun zipName(paths: List<String>): String {
    if (paths.size != 1) return "archive.zip"
    val n = paths[0].substringAfterLast('/')
    return n.substringBeforeLast('.', n) + ".zip"
}

private fun fsCrumbs(p: String): List<Pair<String, String>> {
    val out = ArrayList<Pair<String, String>>()
    val base = when {
        p == "/storage/emulated/0" || p.startsWith("/storage/emulated/0/") -> "/storage/emulated/0"
        p == "/sdcard" || p.startsWith("/sdcard/") -> "/sdcard"
        else -> ""
    }
    out.add((if (base.isEmpty()) "/" else "Internal") to (if (base.isEmpty()) "/" else base))
    var cur = base
    for (s in p.removePrefix(base).split('/').filter { it.isNotEmpty() }) {
        cur = "$cur/$s"
        out.add(s to cur)
    }
    return out
}

@Composable
private fun fileKind(f: FileItem, sel: Boolean): Pair<ImageVector, Color> {
    val cs = MaterialTheme.colorScheme
    return when {
        sel -> Icons.Default.CheckCircle to cs.primary
        f.isDir -> Icons.Default.Folder to Color(0xFFF2A900)
        f.ext == "apk" -> Icons.Default.Android to Color(0xFF3DDC84)
        f.ext in IMG_EXT -> Icons.Default.Image to Color(0xFFAB47BC)
        f.ext in ARC_EXT -> Icons.Default.Archive to Color(0xFFFF8F00)
        f.ext in TEXT_EXT -> Icons.Default.Description to Color(0xFF42A5F5)
        else -> Icons.Default.InsertDriveFile to cs.onSurfaceVariant
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    f: FileItem, isSel: Boolean, selecting: Boolean, sub: String,
    onClick: () -> Unit, onLong: () -> Unit, onMenu: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val (icon, tint) = fileKind(f, isSel)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (isSel) cs.primaryContainer.copy(alpha = 0.6f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp,
                fontWeight = if (f.isDir) FontWeight.SemiBold else FontWeight.Normal
            )
            Text(
                sub, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = cs.onSurfaceVariant
            )
        }
        if (!selecting) IconButton(onMenu) { Icon(Icons.Default.MoreVert, null, tint = cs.onSurfaceVariant) }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, text: String, danger: Boolean = false, onClick: () -> Unit) {
    val c = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = c, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(text, color = c)
    }
}

@Composable
private fun Crumbs(vm: FilesVM) {
    val cs = MaterialTheme.colorScheme
    val inArc = vm.arc != null
    val list = remember(vm.path, vm.arcDir, vm.arcName, inArc) {
        if (inArc) {
            val l = ArrayList<Pair<String, String>>()
            l.add(vm.arcName to "")
            var cur = ""
            for (s in vm.arcDir.split('/').filter { it.isNotEmpty() }) {
                cur = if (cur.isEmpty()) s else "$cur/$s"
                l.add(s to cur)
            }
            l
        } else fsCrumbs(vm.path)
    }
    val state = rememberLazyListState()
    LaunchedEffect(list) { if (list.isNotEmpty()) state.scrollToItem(list.lastIndex) }
    LazyRow(
        state = state, modifier = Modifier.fillMaxWidth().height(36.dp),
        contentPadding = PaddingValues(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(list) { i, c ->
            val last = i == list.lastIndex
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (i > 0) Icon(Icons.Default.ChevronRight, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                Text(
                    c.first, fontSize = 13.sp, maxLines = 1,
                    color = if (last) cs.primary else cs.onSurfaceVariant,
                    fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable { if (inArc) vm.arcGo(c.second) else vm.open(c.second) }
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilesScreen(vm: FilesVM, toEditor: () -> Unit, toTerminal: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var dlg by remember { mutableStateOf<Dlg?>(null) }
    var menu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var themeDlg by remember { mutableStateOf(false) }
    var dirsDlg by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val adbOn by AdbHub.state.collectAsState()
    val sel = vm.selected
    val selecting = sel.isNotEmpty()
    val list = vm.visible
    val inArc = vm.arc != null
    val deep = vm.results

    val exportL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { it?.let(vm::export) }
    val importL = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.import(it) }

    BackHandler(enabled = true) {
        when {
            selecting -> vm.selected = emptySet()
            vm.searching -> vm.closeSearch()
            vm.arc != null -> vm.arcUp()
            vm.path == "/" || vm.path == "/sdcard" || vm.path == "/storage/emulated/0" -> (ctx as? Activity)?.finish()
            else -> vm.up()
        }
    }
    LaunchedEffect(vm.msg) { vm.msg?.let { snack.showSnackbar(it); vm.msg = null } }

    fun openFile(f: FileItem) {
        when {
            vm.arc != null -> when {
                f.ext in IMG_EXT -> vm.viewEntry(f, true, toEditor)
                f.ext in TEXT_EXT -> vm.viewEntry(f, false, toEditor)
                else -> dlg = Dlg.Menu(f)
            }
            f.ext == "apk" -> dlg = Dlg.Menu(f)
            f.ext in ARC_EXT -> vm.openArchive(f)
            f.ext in IMG_EXT -> vm.viewImage(f)
            f.ext in TEXT_EXT -> vm.edit(f, toEditor)
            else -> dlg = Dlg.Menu(f)
        }
    }

    val barColors = TopAppBarDefaults.topAppBarColors(
        containerColor = cs.background, titleContentColor = cs.onBackground,
        navigationIconContentColor = cs.onBackground, actionIconContentColor = cs.onBackground
    )

    Scaffold(
        containerColor = cs.background,
        snackbarHost = { SnackbarHost(snack) },
        floatingActionButton = {
            if (inArc && !selecting && !vm.searching) ExtendedFloatingActionButton(
                text = { Text("Extract all") },
                icon = { Icon(Icons.Default.Unarchive, null) },
                onClick = { dlg = Dlg.Extract(null, Sh.join(vm.path, vm.arcName.substringBeforeLast('.'))) }
            )
        },
        topBar = {
            when {
                selecting -> TopAppBar(
                    title = { Text("${sel.size} selected") },
                    navigationIcon = { IconButton({ vm.selected = emptySet() }) { Icon(Icons.Default.Close, null) } },
                    actions = {
                        IconButton({ vm.selected = list.map { it.path }.toSet() }) { Icon(Icons.Default.SelectAll, null) }
                        if (inArc) {
                            IconButton({ dlg = Dlg.Extract(sel.toList(), vm.path) }) { Icon(Icons.Default.Unarchive, null) }
                        } else {
                            IconButton({ vm.copyOrCut(false) }) { Icon(Icons.Default.ContentCopy, null) }
                            IconButton({ vm.copyOrCut(true) }) { Icon(Icons.Default.ContentCut, null) }
                            IconButton({ dlg = Dlg.Compress(sel.toList(), zipName(sel.toList())) }) { Icon(Icons.Default.Archive, null) }
                            IconButton({ dlg = Dlg.Delete(sel.toList()) }) { Icon(Icons.Default.Delete, null) }
                            if (sel.size == 1) {
                                val one = list.firstOrNull { f -> f.path == sel.first() }
                                IconButton({ one?.let { x -> dlg = Dlg.Menu(x) } }) { Icon(Icons.Default.MoreVert, null) }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.primaryContainer, titleContentColor = cs.onPrimaryContainer,
                        navigationIconContentColor = cs.onPrimaryContainer, actionIconContentColor = cs.onPrimaryContainer
                    )
                )
                vm.searching -> {
                    val fr = remember { FocusRequester() }
                    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
                    TopAppBar(
                        title = {
                            TextField(
                                value = vm.query, onValueChange = { vm.onQuery(it) }, singleLine = true,
                                placeholder = { Text(if (inArc) "Filter archive…" else "Type to filter · Enter = search subfolders") },
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { vm.deepSearch() }),
                                modifier = Modifier.fillMaxWidth().focusRequester(fr)
                            )
                        },
                        navigationIcon = { IconButton({ vm.closeSearch() }) { Icon(Icons.Default.ArrowBack, null) } },
                        actions = {
                            if (vm.query.isNotEmpty()) IconButton({ vm.onQuery("") }) { Icon(Icons.Default.Clear, null) }
                        },
                        colors = barColors
                    )
                }
                else -> TopAppBar(
                    title = {
                        Column {
                            Text(
                                when {
                                    deep != null -> "Search results"
                                    inArc -> vm.arcName
                                    else -> vm.path.substringAfterLast('/').ifEmpty { "/" }.let { if (it == "0" || it == "sdcard") "Internal" else it }
                                },
                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (inArc) "${vm.arc?.fileCount ?: 0} files · ${vm.arc?.srcPath ?: ""}" else vm.path,
                                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurfaceVariant
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton({ if (inArc || vm.path != "/") vm.up() }) { Icon(Icons.Default.ArrowBack, null) }
                    },
                    actions = {
                        IconButton({ vm.openSearch() }) { Icon(Icons.Default.Search, null) }
                        if (!inArc && adbOn == ConnState.CONNECTED) IconButton({ toTerminal() }) { Icon(Icons.Default.Terminal, null) }
                        Box {
                            IconButton({ sortMenu = true }) { Icon(Icons.Default.Sort, null) }
                            DropdownMenu(sortMenu, { sortMenu = false }) {
                                listOf("Name", "Size", "Date").forEachIndexed { i, n ->
                                    DropdownMenuItem(
                                        { Text(n) }, { vm.changeSort(i); sortMenu = false },
                                        leadingIcon = { if (vm.sort == i) Icon(Icons.Default.Check, null) }
                                    )
                                }
                            }
                        }
                        Box {
                            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, null) }
                            DropdownMenu(menu, { menu = false }) {
                                if (inArc) {
                                    DropdownMenuItem({ Text("Extract all…") }, {
                                        menu = false
                                        dlg = Dlg.Extract(null, Sh.join(vm.path, vm.arcName.substringBeforeLast('.')))
                                    })
                                    DropdownMenuItem({ Text("Close archive") }, { menu = false; vm.closeArchive() })
                                } else {
                                    DropdownMenuItem({ Text("All directories") }, { menu = false; dirsDlg = true })
                                    DropdownMenuItem({ Text("New folder") }, { menu = false; dlg = Dlg.NewFolder })
                                    DropdownMenuItem({ Text("New file") }, { menu = false; dlg = Dlg.NewFile })
                                    DropdownMenuItem({ Text("Import files here") }, { menu = false; importL.launch(arrayOf("*/*")) })
                                    DropdownMenuItem({ Text("Storage info") }, { menu = false; vm.storage() })
                                    DropdownMenuItem({ Text("Refresh") }, { menu = false; vm.reload() })
                                }
                                DropdownMenuItem(
                                    { Text(if (vm.showHidden) "Hide hidden files" else "Show hidden files") },
                                    { menu = false; vm.toggleHidden() }
                                )
                                DropdownMenuItem({ Text("Theme") }, { menu = false; themeDlg = true })
                                if (!Perm.allFiles) DropdownMenuItem(
                                    { Text("Allow all files access") }, { menu = false; requestAllFiles(ctx) }
                                )
                                if (!inArc) DropdownMenuItem(
                                    { Text(if (adbOn == ConnState.CONNECTED) "Disconnect ADB" else "Connect ADB") },
                                    {
                                        menu = false
                                        if (adbOn == ConnState.CONNECTED) AdbHub.disconnect() else vm.offline = false
                                    }
                                )
                            }
                        }
                    },
                    colors = barColors
                )
            }
        },
        bottomBar = {
            if (vm.clip.isNotEmpty() && !selecting && !inArc) Surface(
                color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, tonalElevation = 3.dp
            ) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.ContentPaste, null); Spacer(Modifier.width(10.dp))
                    Text(
                        "${vm.clip.size} item (${if (vm.clipCut) "move" else "copy"})",
                        Modifier.weight(1f), fontWeight = FontWeight.Bold
                    )
                    TextButton({ vm.clip = emptyList() }) { Text("Cancel") }
                    Button({ vm.paste() }) { Text("Paste") }
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            if (!vm.searching) {
                Crumbs(vm)
                if (!inArc) {
                    val quick = QUICK_DIRS
                    LazyRow(
                        Modifier.padding(bottom = 6.dp), contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(quick) { (n, p) ->
                            FilterChip(selected = vm.path == p, onClick = { vm.open(p) }, label = { Text(n) })
                        }
                    }
                }
            } else if (!inArc && vm.query.isNotBlank()) {
                Row(
                    Modifier.fillMaxWidth().clickable { vm.deepSearch() }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (vm.deepBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Default.Search, null, Modifier.size(18.dp), tint = cs.primary)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        when {
                            vm.deepBusy -> "Searching subfolders… ${deep?.size ?: 0} found"
                            deep != null -> "${deep.size} result(s) in all subfolders"
                            else -> "Search \"${vm.query.trim()}\" in all subfolders"
                        },
                        color = cs.primary, fontWeight = FontWeight.Medium
                    )
                }
            }
            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            vm.progress?.let {
                Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), fontSize = 12.sp, color = cs.onSurfaceVariant)
            }
            if (list.isEmpty() && !vm.loading) Box(Modifier.fillMaxSize(), Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.FolderOpen, null, Modifier.size(56.dp), tint = cs.outline)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (vm.query.isNotBlank() || deep != null) "No matching files" else "Empty folder or not accessible",
                        color = cs.onSurfaceVariant
                    )
                }
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                items(list, key = { it.path }) { f ->
                    val isSel = f.path in sel
                    val sub = if (deep != null) f.path.substringBeforeLast('/').ifEmpty { "/" }
                    else listOfNotNull(
                        if (f.isLink) "link" else null,
                        if (f.isDir) null else fmtSize(f.size),
                        f.date.ifEmpty { null },
                        f.perm.ifEmpty { null }
                    ).joinToString(" · ")
                    FileRow(
                        f, isSel, selecting, sub,
                        onClick = { if (selecting) vm.toggle(f.path) else vm.tap(f) { openFile(it) } },
                        onLong = { vm.toggle(f.path) },
                        onMenu = { dlg = Dlg.Menu(f) }
                    )
                }
            }
        }
    }

    // ---- dialogs
    if (themeDlg) ThemeDialog { themeDlg = false }
    if (dirsDlg) AlertDialog(
        onDismissRequest = { dirsDlg = false },
        title = { Text("All directories") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ALL_DIRS.forEach { (group, entries) ->
                    Text(group, color = cs.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                    entries.forEach { (n, path) -> MenuRow(Icons.Default.Folder, n) { dirsDlg = false; vm.open(path) } }
                }
            }
        },
        confirmButton = { TextButton({ dirsDlg = false }) { Text("Close") } }
    )
    when (val d = dlg) {
        Dlg.NewFolder -> InputDialog("New folder", "", { dlg = null }) { vm.mkdir(it); dlg = null }
        Dlg.NewFile -> InputDialog("New file", "", { dlg = null }) { vm.newFile(it); dlg = null }
        is Dlg.Rename -> InputDialog("Rename", d.item.name, { dlg = null }) { vm.rename(d.item, it); dlg = null }
        is Dlg.Chmod -> InputDialog("Permissions (chmod), e.g. 755", "755", { dlg = null }) { vm.chmod(d.item, it); dlg = null }
        is Dlg.Extract -> InputDialog("Extract to (folder path)", d.initial, { dlg = null }) { vm.extract(d.paths, it); dlg = null }
        is Dlg.Compress -> InputDialog("Compress to (.zip / .mcpack / …)", d.initial, { dlg = null }) { vm.compress(d.paths, it); dlg = null }
        is Dlg.Delete -> AlertDialog(
            onDismissRequest = { dlg = null },
            title = { Text("Delete ${d.paths.size} item(s)?") }, text = { Text("This can't be undone.") },
            confirmButton = { TextButton({ vm.delete(d.paths); dlg = null }) { Text("Delete", color = cs.error) } },
            dismissButton = { TextButton({ dlg = null }) { Text("Cancel") } }
        )
        is Dlg.Menu -> {
            val f = d.item
            AlertDialog(
                onDismissRequest = { dlg = null },
                title = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                confirmButton = {},
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (f.inArchive) {
                            MenuRow(Icons.Default.Unarchive, "Extract…") { dlg = Dlg.Extract(listOf(f.path), vm.path) }
                            if (!f.isDir) {
                                MenuRow(Icons.Default.Description, "View as text") { dlg = null; vm.viewEntry(f, false, toEditor) }
                                if (f.ext in IMG_EXT) MenuRow(Icons.Default.Image, "View image") { dlg = null; vm.viewEntry(f, true, toEditor) }
                            }
                        } else {
                            if (deep != null) MenuRow(Icons.Default.FolderOpen, "Open containing folder") {
                                dlg = null; vm.open(f.path.substringBeforeLast('/').ifEmpty { "/" })
                            }
                            if (!f.isDir) {
                                if (f.ext == "apk") MenuRow(Icons.Default.Android, "Install APK") { dlg = null; vm.install(f) }
                                MenuRow(Icons.Default.Archive, "Open as archive") { dlg = null; vm.openArchive(f) }
                                MenuRow(Icons.Default.Edit, "Edit as text") { dlg = null; vm.edit(f, toEditor) }
                                if (f.ext in IMG_EXT) MenuRow(Icons.Default.Image, "View image") { dlg = null; vm.viewImage(f) }
                                MenuRow(Icons.Default.Upload, "Export to local storage") { dlg = null; vm.exportSrc = f.path; exportL.launch(f.name) }
                            }
                            MenuRow(Icons.Default.ContentCopy, "Copy") { dlg = null; vm.selected = setOf(f.path); vm.copyOrCut(false) }
                            MenuRow(Icons.Default.ContentCut, "Move") { dlg = null; vm.selected = setOf(f.path); vm.copyOrCut(true) }
                            MenuRow(Icons.Default.DriveFileRenameOutline, "Rename") { dlg = Dlg.Rename(f) }
                            MenuRow(Icons.Default.Archive, "Compress to ZIP") { dlg = Dlg.Compress(listOf(f.path), zipName(listOf(f.path))) }
                            MenuRow(Icons.Default.Lock, "Permissions (chmod)") { dlg = Dlg.Chmod(f) }
                            MenuRow(Icons.Default.Info, "Properties") { dlg = null; vm.props(f.path) }
                            MenuRow(Icons.Default.Delete, "Delete", danger = true) { dlg = Dlg.Delete(listOf(f.path)) }
                        }
                    }
                }
            )
        }
        null -> {}
    }
    vm.info?.let {
        AlertDialog(
            onDismissRequest = { vm.info = null },
            title = { Text("Info") },
            text = {
                SelectionContainer {
                    Text(it, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.verticalScroll(rememberScrollState()))
                }
            },
            confirmButton = { TextButton({ vm.info = null }) { Text("OK") } }
        )
    }
    vm.image?.let { ImageViewer(it) { vm.image = null } }
}

@Composable
fun ImageViewer(bmp: android.graphics.Bitmap, onClose: () -> Unit) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 8f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }
            }
        ) {
            Image(
                bmp.asImageBitmap(), null,
                Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                contentScale = ContentScale.Fit
            )
            IconButton(onClose, Modifier.align(Alignment.TopEnd).statusBarsPadding()) {
                Icon(Icons.Default.Close, null, tint = Color.White)
            }
        }
    }
}

@Composable
fun InputDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, { text = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onOk(text.trim()) })
            )
        },
        confirmButton = { TextButton({ if (text.isNotBlank()) onOk(text.trim()) }) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
    )
}

// ---------------------------------------------------------------- Editor
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: FilesVM, back: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    BackHandler { back() }
    Scaffold(containerColor = cs.background, topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(vm.editPath.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    if (vm.editReadOnly) Text("read-only (inside archive)", fontSize = 11.sp, color = cs.onSurfaceVariant)
                }
            },
            navigationIcon = { IconButton(back) { Icon(Icons.Default.ArrowBack, null) } },
            actions = { if (!vm.editReadOnly) IconButton({ vm.save() }) { Icon(Icons.Default.Save, null) } },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = cs.background, titleContentColor = cs.onBackground,
                navigationIconContentColor = cs.onBackground, actionIconContentColor = cs.onBackground
            )
        )
    }) { pad ->
        TextField(
            vm.editText, { if (!vm.editReadOnly) vm.editText = it },
            Modifier.padding(pad).fillMaxSize(),
            readOnly = vm.editReadOnly,
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = cs.surface, unfocusedContainerColor = cs.surface,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
            )
        )
    }
}

// ---------------------------------------------------------------- Terminal
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(vm: FilesVM, back: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    BackHandler { back() }
    var cmd by remember { mutableStateOf("") }
    Scaffold(containerColor = cs.background, topBar = {
        TopAppBar(
            title = { Text("Terminal", fontWeight = FontWeight.Bold) },
            navigationIcon = { IconButton(back) { Icon(Icons.Default.ArrowBack, null) } },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = cs.background, titleContentColor = cs.onBackground,
                navigationIconContentColor = cs.onBackground
            )
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
            Text(
                vm.termLog,
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainer)
                    .verticalScroll(rememberScrollState(), reverseScrolling = true).padding(12.dp),
                fontFamily = FontFamily.Monospace, fontSize = 12.sp
            )
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    cmd, { cmd = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("command…") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { if (cmd.isNotBlank()) { vm.term(cmd); cmd = "" } })
                )
                IconButton({ if (cmd.isNotBlank()) { vm.term(cmd); cmd = "" } }) { Icon(Icons.Default.Send, null) }
            }
        }
    }
}
