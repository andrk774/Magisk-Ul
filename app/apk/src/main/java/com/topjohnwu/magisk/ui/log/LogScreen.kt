package com.topjohnwu.magisk.ui.log

import androidx.compose.animation.core.FastOutLinearInEasing
import com.topjohnwu.magisk.ui.component.AppIcon
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import com.topjohnwu.magisk.ui.LocalDisplayOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.topjohnwu.magisk.core.Info
import com.topjohnwu.magisk.core.ktx.timeDateFormat
import com.topjohnwu.magisk.core.ktx.toTime
import com.topjohnwu.magisk.core.model.su.SuLog
import com.topjohnwu.magisk.ui.component.onlyHorizontal
import com.topjohnwu.magisk.ui.component.rememberExternalStoragePermissionLauncher
import com.topjohnwu.magisk.ui.component.verticalScrollbar
import kotlinx.coroutines.launch
import com.topjohnwu.magisk.core.R as CoreR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(
    viewModel: LogViewModel,
    modifier: Modifier = Modifier
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val hasRoot = Info.env.isActive
    val tabTitles = listOf(
        stringResource(CoreR.string.superuser),
        stringResource(CoreR.string.magisk)
    )
    val pagerState = rememberPagerState(pageCount = { tabTitles.size })
    val reduceMotion = LocalDisplayOptions.current.reducedMotion
    val isMagiskLogPage = !hasRoot || pagerState.currentPage == 1
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val saveMagiskLog = rememberExternalStoragePermissionLauncher {
        viewModel.saveMagiskLog()
    }

    var searching by rememberSaveable { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var warnings by rememberSaveable { mutableStateOf(false) }
    var clearTarget by remember { mutableStateOf<Boolean?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val entries = uiState.magiskLogEntries
    var matches by remember(entries) { mutableStateOf(entries) }
    val active = searching && isMagiskLogPage
    LaunchedEffect(entries, active, query, warnings) {
        if (!active) {
            matches = entries
            return@LaunchedEffect
        }
        delay(180)
        matches = withContext(Dispatchers.Default) {
            filterEntries(entries, query, warnings) { ensureActive() }
        }
    }
    clearTarget?.let { magisk ->
        AlertDialog(
            onDismissRequest = { clearTarget = null },
            title = { Text(stringResource(CoreR.string.menuClearLog)) },
            text = { Text(stringResource(CoreR.string.review_clear, tabTitles[if (magisk) 1 else 0])) },
            confirmButton = {
                TextButton(onClick = {
                    clearTarget = null
                    if (magisk) viewModel.clearMagiskLog() else viewModel.clearLog()
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { clearTarget = null }) { Text(stringResource(android.R.string.cancel)) }
            }
        )
    }
    var pendingSummary by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val saveSummary = rememberExternalStoragePermissionLauncher {
        pendingSummary?.let { (text, json) -> viewModel.saveSummary(text, json) }
        pendingSummary = null
    }
    if (exporting) {
        var json by remember { mutableStateOf(false) }
        var detailed by remember { mutableStateOf(false) }
        var summary by remember(entries, json) { mutableStateOf("") }
        LaunchedEffect(entries, json) {
            summary = withContext(Dispatchers.Default) {
                issueSummary(entries, android.os.Build.VERSION.SDK_INT, json)
            }
        }
        AlertDialog(
            onDismissRequest = { exporting = false },
            title = { Text(stringResource(CoreR.string.menuSaveLog)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(if (detailed) CoreR.string.review_raw else CoreR.string.review_summary))
                    if (!detailed) {
                        TextButton(onClick = { json = !json }) { Text(if (json) "JSON → TXT" else "TXT → JSON") }
                        SelectionContainer { Text(summary, fontFamily = FontFamily.Monospace) }
                    }
                    TextButton(onClick = { detailed = !detailed }) {
                        Text(stringResource(if (detailed) CoreR.string.review_private else CoreR.string.review_full))
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = detailed || summary.isNotEmpty(), onClick = {
                    if (detailed) saveMagiskLog() else {
                        pendingSummary = summary to json
                        saveSummary()
                    }
                    exporting = false
                }) { Text(stringResource(CoreR.string.save_to_file)) }
            },
            dismissButton = {
                TextButton(onClick = { exporting = false }) { Text(stringResource(android.R.string.cancel)) }
            }
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            val colorTransitionFraction = scrollBehavior.state.overlappedFraction
            val fraction = FastOutLinearInEasing.transform(colorTransitionFraction)
            val headerContainerColor = lerp(
                MaterialTheme.colorScheme.surface,
                MaterialTheme.colorScheme.surfaceContainer,
                fraction
            )

            Column(
                modifier = Modifier.background(headerContainerColor)
            ) {
                TopAppBar(
                    title = { Text(stringResource(CoreR.string.logs)) },
                    actions = {
                        if (isMagiskLogPage) {
                            IconButton(onClick = { searching = !searching }) {
                                Icon(Icons.Default.Search, stringResource(CoreR.string.review_search))
                            }
                            IconButton(onClick = { exporting = true }) {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = stringResource(CoreR.string.menuSaveLog),
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                clearTarget = isMagiskLogPage
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(CoreR.string.menuClearLog),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                    scrollBehavior = scrollBehavior
                )
                if (active) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it.take(256) },
                        label = { Text(stringResource(CoreR.string.review_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                        trailingIcon = {
                            TextButton(onClick = { warnings = !warnings }) {
                                Text(stringResource(if (warnings) CoreR.string.review_all else CoreR.string.review_warnings))
                            }
                        }
                    )
                }
                if (hasRoot) {
                    PrimaryTabRow(
                        selectedTabIndex = pagerState.currentPage,
                        containerColor = Color.Transparent,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .widthIn(max = 960.dp)
                            .fillMaxWidth()
                    ) {
                        tabTitles.forEachIndexed { index, title ->
                            Tab(
                                selected = pagerState.currentPage == index,
                                onClick = {
                                    scope.launch {
                                        if (reduceMotion) pagerState.scrollToPage(index)
                                        else pagerState.animateScrollToPage(index)
                                    }
                                },
                                text = { Text(title) }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        if (uiState.loading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (!hasRoot) {
            MagiskLogTab(
                entries = if (active) matches else entries,
                nestedScrollConnection = scrollBehavior.nestedScrollConnection,
                contentPadding = padding,
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(padding),
            )
        } else {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .consumeWindowInsets(padding),
                beyondViewportPageCount = 0,
            ) { page ->
                val isCurrentLogPage = pagerState.currentPage == page
                val childOwner = rememberNavigationEventDispatcherOwner(enabled = isCurrentLogPage)
                CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides childOwner) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .focusProperties {
                                onEnter = {
                                    if (!isCurrentLogPage) {
                                        cancelFocusChange()
                                    }
                                }
                                onExit = {
                                    if (requestedFocusDirection == FocusDirection.Left ||
                                        requestedFocusDirection == FocusDirection.Right
                                    ) {
                                        cancelFocusChange()
                                    }
                                }
                            }
                            .focusGroup()
                    ) {
                        when (page) {
                            0 -> SuLogTab(
                                logs = uiState.suLogs,
                                nestedScrollConnection = scrollBehavior.nestedScrollConnection,
                                contentPadding = padding,
                            )
                            1 -> MagiskLogTab(
                                entries = if (active) matches else entries,
                                nestedScrollConnection = scrollBehavior.nestedScrollConnection,
                                contentPadding = padding,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SuLogTab(
    logs: List<SuLog>,
    nestedScrollConnection: NestedScrollConnection,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (logs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(contentPadding)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(CoreR.string.log_data_none),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val gridState = rememberLazyGridState()
            LazyVerticalGrid(
                columns = GridCells.Adaptive(320.dp),
                state = gridState,
                modifier = Modifier
                    .weight(1f)
                    .nestedScroll(nestedScrollConnection)
                    .padding(contentPadding.onlyHorizontal())
                    .verticalScrollbar(
                        gridState,
                        contentPadding = PaddingValues(
                            top = contentPadding.calculateTopPadding() + 12.dp,
                            bottom = contentPadding.calculateBottomPadding() + 12.dp,
                        ),
                    ),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = contentPadding.calculateTopPadding() + 12.dp,
                    end = 16.dp,
                    bottom = contentPadding.calculateBottomPadding() + 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    items = logs,
                    key = { it.id },
                    contentType = { "SuLogCard" }
                ) { log ->
                    SuLogCard(log = log)
                }
            }
        }
    }
}

@Composable
private fun SuLogCard(
    log: SuLog,
    modifier: Modifier = Modifier
) {
    val res = LocalResources.current
    val allowed = log.action >= 2

    val uidPidText = buildString {
        append("UID: ${log.toUid}  PID: ${log.fromPid}")
        if (log.target != -1) {
            val target = if (log.target == 0) "magiskd" else log.target.toString()
            append("  → $target")
        }
    }

    val details = buildString {
        if (log.context.isNotEmpty()) {
            append(res.getString(CoreR.string.selinux_context, log.context))
        }
        if (log.gids.isNotEmpty()) {
            if (isNotEmpty()) append("\n")
            append(res.getString(CoreR.string.supp_group, log.gids))
        }
        if (log.command.isNotEmpty()) {
            if (isNotEmpty()) append("\n")
            append(log.command)
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcon(
                packageName = log.packageName,
                modifier = Modifier.size(40.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = log.appName,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    SuActionBadge(allowed = allowed)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = uidPidText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = log.time.toTime(timeDateFormat),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (details.isNotEmpty()) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
            Text(
                text = details,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun SuActionBadge(
    allowed: Boolean,
    modifier: Modifier = Modifier
) {
    val bg = if (allowed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
    val fg = if (allowed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
    val text = if (allowed) stringResource(CoreR.string.granted) else stringResource(CoreR.string.denied)
    Badge(
        modifier = modifier,
        containerColor = bg,
        contentColor = fg,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun MagiskLogTab(
    entries: List<MagiskLogEntry>,
    nestedScrollConnection: NestedScrollConnection,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (entries.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(contentPadding)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(CoreR.string.log_data_magisk_none),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            val listState = rememberLazyListState(initialFirstVisibleItemIndex = entries.size - 1)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(nestedScrollConnection)
                    .padding(contentPadding.onlyHorizontal())
                    .verticalScrollbar(
                        listState,
                        contentPadding = PaddingValues(
                            top = contentPadding.calculateTopPadding() + 12.dp,
                            bottom = contentPadding.calculateBottomPadding() + 12.dp,
                        ),
                    ),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = contentPadding.calculateTopPadding() + 12.dp,
                    end = 16.dp,
                    bottom = contentPadding.calculateBottomPadding() + 12.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                // A log reads top to bottom, so keep one column but cap its width
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items(
                    items = entries,
                    contentType = { "MagiskLogCard" }
                ) { entry ->
                    MagiskLogCard(entry = entry, modifier = Modifier.widthIn(max = 960.dp))
                }
            }
        }
    }
}

@Composable
private fun MagiskLogCard(
    entry: MagiskLogEntry,
    modifier: Modifier = Modifier
) {
    var expanded by remember(entry) { mutableStateOf(false) }

    Card(
        onClick = { expanded = !expanded },
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (entry.isParsed) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        LogLevelBadge(level = entry.level)
                        if (entry.pid != 0) {
                            val pidTidText = if (entry.tid != 0 && entry.tid != entry.pid) {
                                "PID: ${entry.pid}  TID: ${entry.tid}"
                            } else {
                                "PID: ${entry.pid}"
                            }
                            Text(
                                text = pidTidText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    Text(
                        text = entry.timestamp,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            SelectionContainer {
                Text(
                    text = entry.message,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun LogLevelBadge(
    level: Char,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val (bg, fg) = when (level) {
        'V' -> colorScheme.surfaceVariant to colorScheme.onSurfaceVariant
        'D' -> colorScheme.secondaryContainer to colorScheme.onSecondaryContainer
        'I' -> colorScheme.primaryContainer to colorScheme.onPrimaryContainer
        'W' -> colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer
        'E', 'F' -> colorScheme.errorContainer to colorScheme.onErrorContainer
        else -> colorScheme.surfaceVariant to colorScheme.onSurfaceVariant
    }
    Badge(
        modifier = modifier,
        containerColor = bg,
        contentColor = fg,
    ) {
        Text(
            text = level.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}
