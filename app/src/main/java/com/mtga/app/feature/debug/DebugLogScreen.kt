package com.mtga.app.feature.debug

import com.mtga.app.ui.component.ZoneSurface
import com.mtga.app.ui.component.rememberHaptics
import com.mtga.app.ui.component.BoldButton
import com.mtga.app.navigation.LocalReadableInset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ShapeDefaults
import com.mtga.app.ui.component.EmptyZone
import com.mtga.app.ui.component.FloatingFrame
import com.mtga.app.ui.component.FloatingTop
import com.mtga.app.ui.component.PageGutter
import com.mtga.app.ui.component.navigationBarBottom
import com.mtga.app.ui.glass.LocalGlass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mtga.app.core.debug.LogExporter
import com.mtga.app.core.debug.RequestLog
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
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/search/SearchScreen.kt#SearchScreen
 * as MTGA's Search page took it in requests.md point 72 (point 74 here), on Frontr's own log page
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/debug/DebugLogScreen.kt#DebugLogScreen
 * and its frame https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/FloatingPane.kt#FloatingFrame
 * The bare title pinned in FloatingFrame's top, no bar and no back arrow (the system back leaves the page), the entries
 * fading under the title. The bar's Clear joins Copy all and Save to Downloads as the page's first row, in the error
 * colour. [onBack] stays for the NavHost.
 * not ported: SearchScreen's field, hint, results and media viewer (a search's own, the log has none)
 * not ported: Frontr's keyed entries (MTGA's list keeps its own order, as before)
 * not ported: FloatingFrame, headerNow, edgeStrength, onPostScroll (the kit's frame in MTGA, called as it is, never copied)
 */
@OptIn(ExperimentalLayoutApi::class)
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

    // "Activity log" bare and pinned in FloatingFrame's top, as Search's title; the entries scroll under it and fade.
    val listState = rememberLazyListState()
    FloatingFrame(
        bottom = navigationBarBottom(),
        scroll = listState,
        softEdge = true,
        top = { FloatingTop("Activity log") },
        // The Scaffold's snackbar slot went with the bar: the host floats at the bottom, above the navigation bar.
        overlay = { SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) }
    ) { padding ->
        // Nothing recorded: the state alone under the title, one title and one instruction.
        if (entries.isEmpty()) {
            EmptyZone(
                title = "Nothing recorded yet",
                message = "Open a profile",
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = LocalReadableInset.current)
            )
            return@FloatingFrame
        }
        // The whole page is one list, the actions its first row. One side gutter, PageGutter, set once here: the
        // title's row, the actions and the entries start on the same line.
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            // Horizontal padding rather than a narrower list, so a drag in
            // the margins of a wide window scrolls too.
            contentPadding = PaddingValues(
                start = PageGutter + LocalReadableInset.current,
                end = PageGutter + LocalReadableInset.current,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding() + 12.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "actions") {
                // A flow, so the three buttons wrap at 200 % text or on a narrow phone instead of being cut.
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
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

                    // Clear empties the log: the danger reads in the error colour, last of the row.
                    BoldButton(onClick = log::clear) {
                        Text("Clear", color = LocalGlass.current?.errorTint ?: MaterialTheme.colorScheme.error)
                    }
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
