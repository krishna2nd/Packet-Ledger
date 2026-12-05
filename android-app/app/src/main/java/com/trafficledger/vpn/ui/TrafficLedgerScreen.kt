package com.trafficledger.vpn.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trafficledger.vpn.cache.DomainHitCache
import com.trafficledger.vpn.data.ReportGranularity
import com.trafficledger.vpn.data.RetentionPolicy
import com.trafficledger.vpn.data.db.AppTargetDetail
import com.trafficledger.vpn.data.db.AppTrafficSummary
import com.trafficledger.vpn.data.db.DomainTrafficSummary
import com.trafficledger.vpn.data.db.IpTrafficSummary
import com.trafficledger.vpn.data.db.TimeBucketPoint
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrafficLedgerScreen(
    viewModel: TrafficViewModel,
    onRequestVpnPermission: () -> Unit,
    onStartVpn: () -> Unit,
    onStopVpn: () -> Unit,
    onSaveCsvClick: (suggestedFileName: String) -> Unit,
    onShareCsvClick: () -> Unit
) {
    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val vpnPermissionGranted by viewModel.vpnPermissionGranted.collectAsStateWithLifecycle()
    val granularity by viewModel.granularity.collectAsStateWithLifecycle()
    val activeTab by viewModel.activeTab.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val appSummaries by viewModel.appSummaries.collectAsStateWithLifecycle()
    val domainSummaries by viewModel.domainSummaries.collectAsStateWithLifecycle()
    val ipSummaries by viewModel.ipSummaries.collectAsStateWithLifecycle()
    val timeBuckets by viewModel.timeBuckets.collectAsStateWithLifecycle()
    val cacheMetrics by viewModel.cacheMetrics.collectAsStateWithLifecycle()
    val hotCacheEntries by viewModel.hotCacheEntries.collectAsStateWithLifecycle()
    val dbRowCount by viewModel.dbRowCount.collectAsStateWithLifecycle()
    val maintenance by viewModel.maintenanceStats.collectAsStateWithLifecycle()
    val selectedApp by viewModel.selectedApp.collectAsStateWithLifecycle()
    val selectedAppDetails by viewModel.selectedAppDetails.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showPurgeConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(maintenance.statusMessage) {
        maintenance.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "TrafficLedger VPN",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (vpnState.isRunning) {
                                "Local VPN Active · ${vpnState.packetsInspected} packets"
                            } else {
                                "Local VPN Stopped · Ready"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (vpnState.isRunning) {
                        Button(
                            onClick = onStopVpn,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            ),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Stop, contentDescription = "Stop VPN")
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }
                    } else {
                        Button(
                            onClick = onStartVpn,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Start VPN")
                            Spacer(Modifier.width(6.dp))
                            Text("Start VPN")
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (!vpnPermissionGranted && !vpnState.isRunning) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "VPN Permission Required",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = "Allow local VPN routing to intercept domain, URL, and IP requests.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onRequestVpnPermission,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Grant")
                        }
                    }
                }
            }

            // Compact summary metrics strip
            SummaryMetricsStrip(
                cacheMetrics = cacheMetrics,
                dbRowCount = dbRowCount,
                dbSizeBytes = maintenance.dbSizeBytes
            )

            // Granularity selector: Hourly / Daily / Weekly / Monthly
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                ReportGranularity.entries.forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = granularity == item,
                        onClick = { viewModel.selectGranularity(item) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = index,
                            count = ReportGranularity.entries.size
                        )
                    ) {
                        Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Navigation tabs
            ScrollableTabRow(
                selectedTabIndex = ReportTab.entries.indexOf(activeTab),
                edgePadding = 16.dp
            ) {
                ReportTab.entries.forEach { tab ->
                    Tab(
                        selected = activeTab == tab,
                        onClick = { viewModel.selectTab(tab) },
                        text = { Text(tab.label, maxLines = 1) }
                    )
                }
            }

            if (activeTab == ReportTab.BY_APP ||
                activeTab == ReportTab.BY_DOMAIN ||
                activeTab == ReportTab.BY_IP
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::updateSearchQuery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Filter by app, base domain, or IP...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear filter")
                            }
                        }
                    },
                    singleLine = true
                )
            }

            when (activeTab) {
                ReportTab.BY_APP -> AppReportList(
                    apps = appSummaries,
                    buckets = timeBuckets,
                    granularity = granularity,
                    onAppClick = viewModel::openAppDetails
                )

                ReportTab.BY_DOMAIN -> DomainReportList(
                    domains = domainSummaries,
                    granularity = granularity
                )

                ReportTab.BY_IP -> IpReportList(
                    ips = ipSummaries,
                    granularity = granularity
                )

                ReportTab.CACHE -> CacheInspectorView(
                    metrics = cacheMetrics,
                    entries = hotCacheEntries,
                    onFlushNow = viewModel::flushCacheNow
                )

                ReportTab.MAINTENANCE -> MaintenanceAndExportView(
                    granularity = granularity,
                    dbRowCount = dbRowCount,
                    maintenance = maintenance,
                    onFlushNow = viewModel::flushCacheNow,
                    onSaveCsvClick = {
                        val fileName = "traffic_ledger_${granularity.name.lowercase()}.csv"
                        onSaveCsvClick(fileName)
                    },
                    onShareCsvClick = onShareCsvClick,
                    onCleanupPolicy = viewModel::cleanupOlderThan,
                    onPurgeAllClick = { showPurgeConfirm = true },
                    onToggleAutoCleanup = viewModel::setAutoCleanup
                )
            }
        }
    }

    selectedApp?.let { appSummary ->
        ModalBottomSheet(onDismissRequest = viewModel::closeAppDetails) {
            AppDetailSheetContent(
                appSummary = appSummary,
                granularity = granularity,
                details = selectedAppDetails
            )
        }
    }

    if (showPurgeConfirm) {
        AlertDialog(
            onDismissRequest = { showPurgeConfirm = false },
            title = { Text("Purge Entire Database?") },
            text = {
                Text(
                    "This clears all $dbRowCount stored SQLite records and resets the 4,056-entry in-memory cache."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPurgeConfirm = false
                        viewModel.purgeAllData()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Purge All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPurgeConfirm = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SummaryMetricsStrip(
    cacheMetrics: DomainHitCache.CacheMetrics,
    dbRowCount: Int,
    dbSizeBytes: Long
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MetricTile(
            modifier = Modifier.weight(1f),
            label = "4,056 Cache",
            value = "${cacheMetrics.currentSize}/${cacheMetrics.capacity}"
        )
        MetricTile(
            modifier = Modifier.weight(1f),
            label = "DB Writes Saved",
            value = cacheMetrics.dbWritesAvoided.toString()
        )
        MetricTile(
            modifier = Modifier.weight(1f),
            label = "SQLite Size",
            value = "${dbSizeBytes / 1024L} KB ($dbRowCount)"
        )
    }
}

@Composable
private fun MetricTile(modifier: Modifier, label: String, value: String) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TimeBucketsStrip(buckets: List<TimeBucketPoint>, granularity: ReportGranularity) {
    if (buckets.isEmpty()) return
    val maxHits = maxOf(1L, buckets.maxOf { it.totalHits })

    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            text = "${granularity.label} Activity Timeline",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(buckets) { point ->
                val ratio = point.totalHits.toFloat() / maxHits.toFloat()
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(
                        modifier = Modifier
                            .width(108.dp)
                            .padding(8.dp)
                    ) {
                        Text(
                            text = point.bucketLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        LinearProgressIndicator(
                            progress = { ratio.coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${point.totalHits} hits · ${point.uniqueDomains} dom",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppReportList(
    apps: List<AppTrafficSummary>,
    buckets: List<TimeBucketPoint>,
    granularity: ReportGranularity,
    onAppClick: (AppTrafficSummary) -> Unit
) {
    if (apps.isEmpty()) {
        EmptyReportState("No ${granularity.label.lowercase()} app activity recorded yet. Start the local VPN to capture requests.")
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item { TimeBucketsStrip(buckets, granularity) }
        items(apps, key = { it.sourcePackage }) { app ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAppClick(app) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.sourceAppName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${app.sourcePackage} · ${app.uniqueDomains} domains · ${app.uniqueIps} IPs",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "${app.totalHits} hits",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = formatTimestamp(app.lastSeenMillis),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun DomainReportList(
    domains: List<DomainTrafficSummary>,
    granularity: ReportGranularity
) {
    if (domains.isEmpty()) {
        EmptyReportState("No ${granularity.label.lowercase()} base domains captured yet.")
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(domains, key = { it.baseDomain }) { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.baseDomain,
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.appCount} source apps · ${item.sampleUrl}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "${item.totalHits} hits",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                )
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun IpReportList(
    ips: List<IpTrafficSummary>,
    granularity: ReportGranularity
) {
    if (ips.isEmpty()) {
        EmptyReportState("No ${granularity.label.lowercase()} destination IP records yet.")
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(ips, key = { it.destinationIp }) { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.destinationIp,
                        style = MaterialTheme.typography.bodyLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${item.baseDomain} · ${item.appCount} source apps",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "${item.totalHits} hits",
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                )
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun CacheInspectorView(
    metrics: DomainHitCache.CacheMetrics,
    entries: List<DomainHitCache.FlushedHitRecord>,
    onFlushNow: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "In-Memory Lookup Table (4,056 Capacity)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = {
                        (metrics.currentSize.toFloat() / metrics.capacity.toFloat()).coerceIn(0f, 1f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Entries: ${metrics.currentSize} / ${metrics.capacity} · Pending hits: ${metrics.pendingFlushHits} · Evictions: ${metrics.evictions}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Cache hits: ${metrics.cacheHits} · Misses: ${metrics.cacheMisses} · SQLite writes avoided: ${metrics.dbWritesAvoided}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onFlushNow) {
                    Icon(Icons.Default.Sync, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Flush Pending Hits to SQLite")
                }
            }
        }

        if (entries.isEmpty()) {
            EmptyReportState("4,056-entry cache is empty. Start VPN to warm the lookup table.")
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(entries) { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${entry.sourceAppName} → ${entry.baseDomain}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${entry.destinationIp} · ${entry.sampleUrl}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${entry.hitCount}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun MaintenanceAndExportView(
    granularity: ReportGranularity,
    dbRowCount: Int,
    maintenance: MaintenanceStats,
    onFlushNow: () -> Unit,
    onSaveCsvClick: () -> Unit,
    onShareCsvClick: () -> Unit,
    onCleanupPolicy: (RetentionPolicy) -> Unit,
    onPurgeAllClick: () -> Unit,
    onToggleAutoCleanup: (Boolean, RetentionPolicy) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "CSV Data Export (${granularity.label} Report)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Flushes the 4,056-domain cache first so every recent hit is included in the exported CSV.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onSaveCsvClick, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Save CSV")
                        }
                        OutlinedButton(onClick = onShareCsvClick, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Share CSV")
                        }
                    }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "SQLite Database Cleanup & Retention",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Current database: ${maintenance.dbSizeBytes / 1024L} KB across $dbRowCount aggregated rows.",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Scheduled Background Cleanup",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Automatically prunes records ${maintenance.selectedAutoPolicy.label.lowercase()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = maintenance.autoCleanupEnabled,
                            onCheckedChange = { enabled ->
                                onToggleAutoCleanup(enabled, maintenance.selectedAutoPolicy)
                            }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    RetentionPolicy.entries.forEach { policy ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = policy.label,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onCleanupPolicy(policy) }) {
                                    Text("Clean Now")
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = onFlushNow, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Sync, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Flush Cache")
                        }
                        Button(
                            onClick = onPurgeAllClick,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Purge All")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppDetailSheetContent(
    appSummary: AppTrafficSummary,
    granularity: ReportGranularity,
    details: List<AppTargetDetail>
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = appSummary.sourceAppName,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "${appSummary.sourcePackage} · ${granularity.label} breakdown (${appSummary.totalHits} total hits)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            items(details) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = row.baseDomain,
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = "${row.destinationIp} · ${row.sampleUrl}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${row.totalHits} hits",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun EmptyReportState(message: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun formatTimestamp(millis: Long): String {
    if (millis <= 0L) return ""
    val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    return fmt.format(Date(millis))
}
