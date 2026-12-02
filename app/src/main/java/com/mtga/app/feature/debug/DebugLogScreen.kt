package com.mtga.app.feature.debug

import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.mtga.app.ui.component.ZoneSurface
import androidx.compose.ui.graphics.Color
import com.mtga.app.ui.component.rememberHaptics
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.navigation.LocalReadableInset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ShapeDefaults
import com.mtga.app.ui.component.BarTitle
import com.mtga.app.ui.component.EmptyZone
import com.mtga.app.ui.component.FloatingTopBar
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.pageCanScroll
import com.mtga.app.ui.component.plus
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mtga.app.core.debug.LogExporter
import com.mtga.app.core.debug.RequestLog
import com.mtga.app.ui.icon.MtgaIcons
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Every request and its result, exportable as a text file.
 *
 * The point is that a bug report can carry evidence rather than a description.
 * Nothing here leaves the device unless you export it and send it yourself.
 *
 * Ported from https://raw.githubusercontent.com/213YaZ786/MTGA/main/app/src/main/java/com/mtga/app/feature/debug/DebugLogScreen.kt#DebugLogScreen
 * (requests.md points 62 to 64), as Frontr's: the floating capsule instead of the full width bar, the page's one
 * gutter set once on the list's contentPadding.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugLogScreen(onBack: () -> Unit) {
    val log: RequestLog = koinInject()
    val exporter: LogExporter = koinInject()
    val entries by log.entries.collectAsState()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val snackbar = remember { SnackbarHostState() }
    val stamp = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    // The bar folds away going down and returns only at the list's top, the list full screen.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/AppBar.kt#exitUntilCollapsedScrollBehavior
    // not ported: exitUntilCollapsedScrollBehavior (Material 3's TopAppBarDefaults function is called as it is)
    val listState = rememberLazyListState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { pageCanScroll(listState) })
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        // The page's ground is painted under the whole app, see MainActivity.
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            FloatingTopBar(
                scrollBehavior = scrollBehavior,
                title = { BarTitle("Activity log") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(MtgaIcons.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = log::clear) {
                        Icon(MtgaIcons.Delete, contentDescription = "Clear")
                    }
                }
            )
        }
    ) { padding ->
        // Nothing recorded: the state alone under the capsule, one title and one instruction.
        if (entries.isEmpty()) {
            EmptyZone(
                title = "Nothing recorded yet",
                message = "Open a profile, then come back.",
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = LocalReadableInset.current)
            )
            return@Scaffold
        }
        // The whole page is one list, the actions its first row. One side gutter, PageGutter, set once here: the
        // capsule, the row and the entries start on the same line.
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PageGutter + LocalReadableInset.current,
                end = PageGutter + LocalReadableInset.current,
                bottom = 12.dp
            ).plus(padding),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BoldButton(onClick = {
                        clipboard.setText(AnnotatedString(log.render()))
                        haptics.done()
                        scope.launch { snackbar.showSnackbar("Log copied") }
                    }) { Text("Copy all") }

                    BoldButton(onClick = {
                        scope.launch {
                            val name = "mtga-log-${System.currentTimeMillis()}.txt"
                            exporter.exportText(name, log.render())
                                .onSuccess { snackbar.showSnackbar("Saved to $it") }
                                .onFailure { snackbar.showSnackbar("Could not save the file") }
                        }
                    }) { Text("Save to Downloads") }
                }
            }

            items(entries.reversed()) { entry ->
                ZoneSurface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ShapeDefaults.Large,
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            "${stamp.format(Date(entry.atMillis))}  ${entry.kind}  ${entry.outcome}",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            entry.url,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val meta = buildList {
                            entry.httpStatus?.let { add("http $it") }
                            entry.durationMillis?.let { add("${it}ms") }
                            entry.bodyBytes?.let { add("$it bytes") }
                        }
                        if (meta.isNotEmpty()) {
                            // Joined with a comma, as AOSP Dialer's CallLogEntryText.java joinSecondaryTextComponents.
                            // not ported: buildPrimaryText, buildSecondaryTextForBottomSheet, buildSecondaryTextForEntries,
                            // buildSecondaryTextListForEntries, numberTypeLabel (a call log's own labels, the log has no calls)
                            Text(
                                meta.joinToString(", "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        entry.detail?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
