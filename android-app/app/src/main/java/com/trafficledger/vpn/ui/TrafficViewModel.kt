package com.trafficledger.vpn.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.net.VpnService
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trafficledger.vpn.TrafficLedgerApp
import com.trafficledger.vpn.cache.DomainHitCache
import com.trafficledger.vpn.data.CleanupResult
import com.trafficledger.vpn.data.ReportGranularity
import com.trafficledger.vpn.data.RetentionCleanupWorker
import com.trafficledger.vpn.data.RetentionPolicy
import com.trafficledger.vpn.data.db.AppTargetDetail
import com.trafficledger.vpn.data.db.AppTrafficSummary
import com.trafficledger.vpn.data.db.DomainTrafficSummary
import com.trafficledger.vpn.data.db.IpTrafficSummary
import com.trafficledger.vpn.data.db.TimeBucketPoint
import com.trafficledger.vpn.export.CsvExporter
import com.trafficledger.vpn.vpn.LocalTrafficVpnService
import com.trafficledger.vpn.vpn.VpnRuntimeState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class ReportTab(val label: String) {
    BY_APP("By App"),
    BY_DOMAIN("Base Domains"),
    BY_IP("IP Addresses"),
    CACHE("4,056 Cache"),
    MAINTENANCE("Cleanup & CSV")
}

data class MaintenanceStats(
    val dbSizeBytes: Long = 0L,
    val autoCleanupEnabled: Boolean = true,
    val selectedAutoPolicy: RetentionPolicy = RetentionPolicy.DAYS_30,
    val statusMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class TrafficViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TrafficLedgerApp
    private val repository = app.repository
    private val hitCache = app.domainHitCache
    private val prefs = app.getSharedPreferences(
        RetentionCleanupWorker.PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _granularity = MutableStateFlow(ReportGranularity.HOURLY)
    val granularity: StateFlow<ReportGranularity> = _granularity.asStateFlow()

    private val _activeTab = MutableStateFlow(ReportTab.BY_APP)
    val activeTab: StateFlow<ReportTab> = _activeTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _selectedApp = MutableStateFlow<AppTrafficSummary?>(null)
    val selectedApp: StateFlow<AppTrafficSummary?> = _selectedApp.asStateFlow()

    private val _cacheMetrics = MutableStateFlow(hitCache.getMetrics())
    val cacheMetrics: StateFlow<DomainHitCache.CacheMetrics> = _cacheMetrics.asStateFlow()

    private val _hotCacheEntries = MutableStateFlow<List<DomainHitCache.FlushedHitRecord>>(emptyList())
    val hotCacheEntries: StateFlow<List<DomainHitCache.FlushedHitRecord>> = _hotCacheEntries.asStateFlow()

    private val _maintenanceStats = MutableStateFlow(loadInitialMaintenanceStats())
    val maintenanceStats: StateFlow<MaintenanceStats> = _maintenanceStats.asStateFlow()

    private val _vpnPermissionGranted = MutableStateFlow(VpnService.prepare(app) == null)
    val vpnPermissionGranted: StateFlow<Boolean> = _vpnPermissionGranted.asStateFlow()

    val vpnState: StateFlow<VpnRuntimeState> = LocalTrafficVpnService.runtimeState

    val dbRowCount: StateFlow<Int> = repository.observeDatabaseRowCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val appSummaries: StateFlow<List<AppTrafficSummary>> = combine(
        _granularity.flatMapLatest { repository.observeAppSummaries(it) },
        _searchQuery
    ) { list, query ->
        val q = query.trim().lowercase()
        if (q.isEmpty()) list
        else list.filter {
            it.sourceAppName.lowercase().contains(q) || it.sourcePackage.lowercase().contains(q)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val domainSummaries: StateFlow<List<DomainTrafficSummary>> = combine(
        _granularity.flatMapLatest { repository.observeDomainSummaries(it) },
        _searchQuery
    ) { list, query ->
        val q = query.trim().lowercase()
        if (q.isEmpty()) list
        else list.filter {
            it.baseDomain.lowercase().contains(q) || it.sampleUrl.lowercase().contains(q)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val ipSummaries: StateFlow<List<IpTrafficSummary>> = combine(
        _granularity.flatMapLatest { repository.observeIpSummaries(it) },
        _searchQuery
    ) { list, query ->
        val q = query.trim().lowercase()
        if (q.isEmpty()) list
        else list.filter {
            it.destinationIp.lowercase().contains(q) || it.baseDomain.lowercase().contains(q)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val timeBuckets: StateFlow<List<TimeBucketPoint>> = _granularity
        .flatMapLatest { repository.observeTimeBuckets(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val selectedAppDetails: StateFlow<List<AppTargetDetail>> = combine(
        _selectedApp,
        _granularity
    ) { appSummary, gran -> appSummary to gran }
        .flatMapLatest { (appSummary, gran) ->
            if (appSummary == null) flowOf(emptyList())
            else repository.observeAppDetails(appSummary.sourcePackage, gran)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            while (isActive) {
                refreshLiveStats()
                delay(2_000L)
            }
        }
    }

    fun selectGranularity(granularity: ReportGranularity) {
        _granularity.value = granularity
    }

    fun selectTab(tab: ReportTab) {
        _activeTab.value = tab
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun openAppDetails(appSummary: AppTrafficSummary) {
        _selectedApp.value = appSummary
    }

    fun closeAppDetails() {
        _selectedApp.value = null
    }

    fun refreshPermissionStatus() {
        _vpnPermissionGranted.value = VpnService.prepare(app) == null
    }

    fun notifyMessage(message: String) {
        setStatusMessage(message)
    }

    fun flushCacheNow() {
        viewModelScope.launch {
            val flushed = repository.flushCacheNow()
            refreshLiveStats()
            setStatusMessage("Flushed $flushed cached entries to SQLite")
        }
    }

    fun cleanupOlderThan(policy: RetentionPolicy) {
        viewModelScope.launch {
            val result = repository.cleanupOlderThan(policy)
            refreshLiveStats()
            setStatusMessage(formatCleanupMessage("Retention cleanup (${policy.label})", result))
        }
    }

    fun purgeAllData() {
        viewModelScope.launch {
            val result = repository.purgeAllData()
            refreshLiveStats()
            setStatusMessage(formatCleanupMessage("Database purged", result))
        }
    }

    fun setAutoCleanup(enabled: Boolean, policy: RetentionPolicy) {
        prefs.edit()
            .putBoolean(RetentionCleanupWorker.KEY_AUTO_CLEANUP_ENABLED, enabled)
            .putString(RetentionCleanupWorker.KEY_RETENTION_POLICY, policy.name)
            .apply()
        _maintenanceStats.value = _maintenanceStats.value.copy(
            autoCleanupEnabled = enabled,
            selectedAutoPolicy = policy,
            statusMessage = if (enabled) {
                "Auto-cleanup active (${policy.label})"
            } else {
                "Auto-cleanup paused"
            }
        )
    }

    fun exportCsvToUri(uri: Uri) {
        viewModelScope.launch {
            val gran = _granularity.value
            val records = repository.getRecordsForExport(gran)
            runCatching {
                CsvExporter.writeCsvToUri(getApplication(), uri, records, gran)
            }.onSuccess {
                refreshLiveStats()
                setStatusMessage("Exported ${records.size} ${gran.label.lowercase()} rows to CSV")
            }.onFailure { err ->
                setStatusMessage("CSV export failed: ${err.message}")
            }
        }
    }

    suspend fun prepareShareCsvUri(): Uri {
        val gran = _granularity.value
        val records = repository.getRecordsForExport(gran)
        refreshLiveStats()
        return CsvExporter.createShareableCsvUri(getApplication(), records, gran)
    }

    fun clearStatusMessage() {
        _maintenanceStats.value = _maintenanceStats.value.copy(statusMessage = null)
    }

    private fun refreshLiveStats() {
        _cacheMetrics.value = hitCache.getMetrics()
        _hotCacheEntries.value = hitCache.snapshotEntries(limit = 120)
        _maintenanceStats.value = _maintenanceStats.value.copy(
            dbSizeBytes = repository.getDatabaseFileSizeBytes()
        )
    }

    private fun setStatusMessage(msg: String) {
        _maintenanceStats.value = _maintenanceStats.value.copy(statusMessage = msg)
    }

    private fun formatCleanupMessage(prefix: String, result: CleanupResult): String {
        val reclaimedKb = maxOf(0L, result.sizeBeforeBytes - result.sizeAfterBytes) / 1024L
        return "$prefix: removed ${result.deletedRows} rows, reclaimed ${reclaimedKb} KB"
    }

    private fun loadInitialMaintenanceStats(): MaintenanceStats {
        val enabled = prefs.getBoolean(RetentionCleanupWorker.KEY_AUTO_CLEANUP_ENABLED, true)
        val policyName = prefs.getString(
            RetentionCleanupWorker.KEY_RETENTION_POLICY,
            RetentionPolicy.DAYS_30.name
        ) ?: RetentionPolicy.DAYS_30.name
        val policy = runCatching { RetentionPolicy.valueOf(policyName) }
            .getOrDefault(RetentionPolicy.DAYS_30)
        return MaintenanceStats(
            dbSizeBytes = repository.getDatabaseFileSizeBytes(),
            autoCleanupEnabled = enabled,
            selectedAutoPolicy = policy
        )
    }
}
