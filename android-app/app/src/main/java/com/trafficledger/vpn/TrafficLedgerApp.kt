package com.trafficledger.vpn

import android.app.Application
import com.trafficledger.vpn.cache.DomainHitCache
import com.trafficledger.vpn.data.RetentionCleanupWorker
import com.trafficledger.vpn.data.TrafficRepository
import com.trafficledger.vpn.data.db.TrafficDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TrafficLedgerApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: TrafficDatabase
        private set

    lateinit var domainHitCache: DomainHitCache
        private set

    lateinit var repository: TrafficRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = TrafficDatabase.getInstance(this)
        domainHitCache = DomainHitCache(
            maxCapacity = DomainHitCache.MAX_CACHE_ENTRIES,
            onEvictDirty = { evictedBatch ->
                appScope.launch {
                    repository.persistEvictedBatch(evictedBatch)
                }
            }
        )
        repository = TrafficRepository(
            context = this,
            database = database,
            hitCache = domainHitCache
        )
        runCatching {
            RetentionCleanupWorker.schedule(this)
        }
    }
}
