package com.trafficledger.vpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.trafficledger.vpn.MainActivity
import com.trafficledger.vpn.R
import com.trafficledger.vpn.TrafficLedgerApp
import com.trafficledger.vpn.cache.DomainHitCache
import com.trafficledger.vpn.data.TrafficRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.SocketChannel
import java.util.concurrent.ConcurrentHashMap

data class VpnRuntimeState(
    val isRunning: Boolean = false,
    val startedAtMillis: Long = 0L,
    val packetsInspected: Long = 0L,
    val lastObservedEvent: String = "",
    val errorMessage: String? = null
)

class LocalTrafficVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var tunOutput: FileOutputStream? = null
    private var packetLoopJob: Job? = null
    private var tcpSelectorJob: Job? = null
    private var periodicFlushJob: Job? = null

    private lateinit var repository: TrafficRepository
    private lateinit var hitCache: DomainHitCache
    private lateinit var appResolver: AppAttributionResolver

    // Correlates recently resolved DNS IPs -> FQDN so direct IP flows inherit domain names
    private val dnsIpToDomain = object : LinkedHashMap<String, String>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > 512
    }
    private val dnsMapLock = Any()

    // Active NAT session maps
    private val udpSessions = ConcurrentHashMap<FlowKey, UdpSession>()
    private val tcpSessions = ConcurrentHashMap<FlowKey, TcpSession>()
    private var tcpSelector: Selector? = null
    private val tunWriteLock = Any()

    data class FlowKey(
        val sourceIp: String,
        val sourcePort: Int,
        val destinationIp: String,
        val destinationPort: Int
    )

    private data class UdpSession(
        val key: FlowKey,
        val channel: DatagramChannel,
        val readerJob: Job
    )

    private data class TcpSession(
        val key: FlowKey,
        val channel: SocketChannel,
        val appIdentity: AppIdentity,
        var clientSeqNext: Long,
        var serverSeqNext: Long,
        var inspectedPayload: Boolean = false,
        var synAckSent: Boolean = false,
        var closed: Boolean = false
    )

    override fun onCreate() {
        super.onCreate()
        val app = application as TrafficLedgerApp
        repository = app.repository
        hitCache = app.domainHitCache
        appResolver = AppAttributionResolver(this)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpnSession()
                return START_NOT_STICKY
            }

            ACTION_FLUSH_CACHE -> {
                serviceScope.launch {
                    repository.flushCacheNow()
                }
                return START_STICKY
            }

            else -> {
                startVpnSession()
                return START_STICKY
            }
        }
    }

    override fun onRevoke() {
        stopVpnSession()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopVpnSession()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startVpnSession() {
        if (_runtimeState.value.isRunning) return

        val notification = buildNotification("Intercepting local traffic via 4,056-entry cache")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        runCatching {
            val builder = Builder()
                .setSession("TrafficLedger Local VPN")
                .setMtu(1500)
                .addAddress("10.10.0.2", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")
                .addDisallowedApplication(packageName)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            val pfd = builder.establish() ?: error("VPN interface could not be established")
            tunInterface = pfd
            tunOutput = FileOutputStream(pfd.fileDescriptor)
            tcpSelector = Selector.open()

            _runtimeState.value = VpnRuntimeState(
                isRunning = true,
                startedAtMillis = System.currentTimeMillis(),
                packetsInspected = 0L,
                lastObservedEvent = "Local TUN interface active",
                errorMessage = null
            )

            startPacketLoop(pfd)
            startTcpSelectorLoop()
            startPeriodicFlushLoop()
        }.onFailure { err ->
            _runtimeState.value = VpnRuntimeState(
                isRunning = false,
                errorMessage = err.message ?: "Failed to start local VPN"
            )
            stopVpnSession()
        }
    }

    private fun stopVpnSession() {
        packetLoopJob?.cancel()
        tcpSelectorJob?.cancel()
        periodicFlushJob?.cancel()

        udpSessions.values.forEach { session ->
            session.readerJob.cancel()
            runCatching { session.channel.close() }
        }
        udpSessions.clear()

        tcpSessions.values.forEach { session ->
            runCatching { session.channel.close() }
        }
        tcpSessions.clear()

        runCatching { tcpSelector?.close() }
        tcpSelector = null

        runCatching { tunOutput?.close() }
        tunOutput = null

        runCatching { tunInterface?.close() }
        tunInterface = null

        serviceScope.launch {
            repository.flushCacheNow()
        }

        _runtimeState.value = _runtimeState.value.copy(
            isRunning = false,
            lastObservedEvent = "Stopped & flushed pending cache"
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startPacketLoop(pfd: ParcelFileDescriptor) {
        packetLoopJob = serviceScope.launch {
            val input = FileInputStream(pfd.fileDescriptor)
            val buffer = ByteArray(32767)

            while (isActive) {
                val readBytes = runCatching { input.read(buffer) }.getOrElse { -1 }
                if (readBytes <= 0) {
                    if (readBytes < 0) break
                    delay(5)
                    continue
                }

                val packetCopy = buffer.copyOf(readBytes)
                val parsed = PacketParser.parseIpv4(packetCopy, readBytes) ?: continue

                _runtimeState.value = _runtimeState.value.copy(
                    packetsInspected = _runtimeState.value.packetsInspected + 1L
                )

                when {
                    parsed.isUdp -> handleOutboundUdp(parsed, packetCopy)
                    parsed.isTcp -> handleOutboundTcp(parsed, packetCopy)
                }
            }
        }
    }

    private fun handleOutboundUdp(packet: ParsedIpPacket, raw: ByteArray) {
        val flowKey = FlowKey(
            sourceIp = packet.sourceIp,
            sourcePort = packet.sourcePort,
            destinationIp = packet.destinationIp,
            destinationPort = packet.destinationPort
        )

        val identity = appResolver.resolveApp(
            protocol = ParsedIpPacket.PROTOCOL_UDP,
            sourceIp = packet.sourceIp,
            sourcePort = packet.sourcePort,
            destinationIp = packet.destinationIp,
            destinationPort = packet.destinationPort
        )

        // Inspect DNS query (UDP port 53)
        if (packet.destinationPort == 53 && packet.payloadLength > 0) {
            val queriedDomain = DnsPacketParser.extractQueryDomain(
                raw, packet.payloadOffset, packet.payloadLength
            )
            if (!queriedDomain.isNullOrBlank()) {
                recordAccess(
                    identity = identity,
                    rawDomainOrIp = queriedDomain,
                    sampleUrl = "dns://$queriedDomain",
                    destinationIp = packet.destinationIp
                )
            }
        } else {
            val mappedDomain = lookupMappedDomain(packet.destinationIp) ?: packet.destinationIp
            recordAccess(
                identity = identity,
                rawDomainOrIp = mappedDomain,
                sampleUrl = "udp://$mappedDomain:${packet.destinationPort}",
                destinationIp = packet.destinationIp
            )
        }

        val session = udpSessions.getOrPut(flowKey) {
            createUdpSession(flowKey)
        }

        if (packet.payloadLength > 0) {
            val payloadBuffer = ByteBuffer.wrap(raw, packet.payloadOffset, packet.payloadLength)
            runCatching {
                session.channel.send(
                    payloadBuffer,
                    InetSocketAddress(packet.destinationIp, packet.destinationPort)
                )
            }
        }
    }

    private fun createUdpSession(flowKey: FlowKey): UdpSession {
        val channel = DatagramChannel.open()
        protect(channel.socket())
        channel.configureBlocking(true)
        channel.connect(InetSocketAddress(flowKey.destinationIp, flowKey.destinationPort))

        val readerJob = serviceScope.launch {
            val recvBuf = ByteBuffer.allocate(4096)
            while (isActive) {
                recvBuf.clear()
                val bytesRead = runCatching { channel.read(recvBuf) }.getOrElse { -1 }
                if (bytesRead <= 0) break

                val payload = ByteArray(bytesRead)
                recvBuf.flip()
                recvBuf.get(payload)

                if (flowKey.destinationPort == 53) {
                    DnsPacketParser.extractResponseMapping(payload)?.let { mapping ->
                        synchronized(dnsMapLock) {
                            for (ip in mapping.resolvedIps) {
                                dnsIpToDomain[ip] = mapping.queriedDomain
                            }
                        }
                    }
                }

                val responseIpPacket = PacketParser.buildIpv4UdpPacket(
                    sourceIp = flowKey.destinationIp,
                    sourcePort = flowKey.destinationPort,
                    destinationIp = flowKey.sourceIp,
                    destinationPort = flowKey.sourcePort,
                    payload = payload,
                    payloadLength = bytesRead
                )
                writePacketToTun(responseIpPacket)
            }
            udpSessions.remove(flowKey)
            runCatching { channel.close() }
        }

        return UdpSession(flowKey, channel, readerJob)
    }

    private fun handleOutboundTcp(packet: ParsedIpPacket, raw: ByteArray) {
        val flowKey = FlowKey(
            sourceIp = packet.sourceIp,
            sourcePort = packet.sourcePort,
            destinationIp = packet.destinationIp,
            destinationPort = packet.destinationPort
        )

        if (packet.isTcpRst || packet.isTcpFin) {
            tcpSessions.remove(flowKey)?.let { session ->
                session.closed = true
                runCatching { session.channel.close() }
            }
            return
        }

        if (packet.isTcpSyn && !packet.isTcpAck) {
            val identity = appResolver.resolveApp(
                protocol = ParsedIpPacket.PROTOCOL_TCP,
                sourceIp = packet.sourceIp,
                sourcePort = packet.sourcePort,
                destinationIp = packet.destinationIp,
                destinationPort = packet.destinationPort
            )
            openTcpSession(flowKey, packet.tcpSequence, identity)
            return
        }

        val session = tcpSessions[flowKey] ?: return

        if (packet.payloadLength > 0) {
            session.clientSeqNext = (packet.tcpSequence + packet.payloadLength) and 0xFFFFFFFFL

            if (!session.inspectedPayload) {
                session.inspectedPayload = true
                inspectTcpFirstPayload(session, packet, raw)
            }

            val payloadBuf = ByteBuffer.wrap(raw, packet.payloadOffset, packet.payloadLength)
            runCatching {
                while (payloadBuf.hasRemaining()) {
                    session.channel.write(payloadBuf)
                }
            }.onFailure {
                closeTcpSession(session, sendRst = true)
            }

            // Acknowledge received payload to TUN client
            val ackPacket = PacketParser.buildIpv4TcpPacket(
                sourceIp = flowKey.destinationIp,
                sourcePort = flowKey.destinationPort,
                destinationIp = flowKey.sourceIp,
                destinationPort = flowKey.sourcePort,
                sequence = session.serverSeqNext,
                acknowledgement = session.clientSeqNext,
                flags = ParsedIpPacket.TCP_FLAG_ACK
            )
            writePacketToTun(ackPacket)
        }
    }

    private fun openTcpSession(flowKey: FlowKey, clientInitialSeq: Long, identity: AppIdentity) {
        val selector = tcpSelector ?: return
        runCatching {
            val channel = SocketChannel.open()
            protect(channel.socket())
            channel.configureBlocking(false)
            channel.connect(InetSocketAddress(flowKey.destinationIp, flowKey.destinationPort))

            val session = TcpSession(
                key = flowKey,
                channel = channel,
                appIdentity = identity,
                clientSeqNext = (clientInitialSeq + 1L) and 0xFFFFFFFFL,
                serverSeqNext = (System.nanoTime() and 0x7FFFFFFFL)
            )
            tcpSessions[flowKey] = session
            channel.register(selector, SelectionKey.OP_CONNECT or SelectionKey.OP_READ, session)
            selector.wakeup()
        }
    }

    private fun inspectTcpFirstPayload(session: TcpSession, packet: ParsedIpPacket, raw: ByteArray) {
        val httpMeta = HttpHeaderParser.parseRequest(raw, packet.payloadOffset, packet.payloadLength)
        if (httpMeta != null) {
            recordAccess(
                identity = session.appIdentity,
                rawDomainOrIp = httpMeta.host,
                sampleUrl = httpMeta.fullUrl,
                destinationIp = packet.destinationIp
            )
            return
        }

        val sniHost = TlsSniParser.extractSni(raw, packet.payloadOffset, packet.payloadLength)
        if (!sniHost.isNullOrBlank()) {
            recordAccess(
                identity = session.appIdentity,
                rawDomainOrIp = sniHost,
                sampleUrl = "https://$sniHost",
                destinationIp = packet.destinationIp
            )
            return
        }

        val dnsDomain = lookupMappedDomain(packet.destinationIp) ?: packet.destinationIp
        val scheme = if (packet.destinationPort == 443) "https" else "tcp"
        recordAccess(
            identity = session.appIdentity,
            rawDomainOrIp = dnsDomain,
            sampleUrl = "$scheme://$dnsDomain:${packet.destinationPort}",
            destinationIp = packet.destinationIp
        )
    }

    private fun startTcpSelectorLoop() {
        tcpSelectorJob = serviceScope.launch {
            val selector = tcpSelector ?: return@launch
            val readBuffer = ByteBuffer.allocate(8192)

            while (isActive) {
                val readyCount = runCatching { selector.select(250L) }.getOrElse { -1 }
                if (readyCount < 0) break
                if (readyCount == 0) continue

                val keys = selector.selectedKeys().iterator()
                while (keys.hasNext()) {
                    val key = keys.next()
                    keys.remove()
                    if (!key.isValid) continue

                    val session = key.attachment() as? TcpSession ?: continue
                    if (key.isConnectable) {
                        val connected = runCatching { session.channel.finishConnect() }.getOrDefault(false)
                        if (connected && !session.synAckSent) {
                            session.synAckSent = true
                            val synAck = PacketParser.buildIpv4TcpPacket(
                                sourceIp = session.key.destinationIp,
                                sourcePort = session.key.destinationPort,
                                destinationIp = session.key.sourceIp,
                                destinationPort = session.key.sourcePort,
                                sequence = session.serverSeqNext,
                                acknowledgement = session.clientSeqNext,
                                flags = ParsedIpPacket.TCP_FLAG_SYN or ParsedIpPacket.TCP_FLAG_ACK
                            )
                            session.serverSeqNext = (session.serverSeqNext + 1L) and 0xFFFFFFFFL
                            writePacketToTun(synAck)
                            key.interestOps(SelectionKey.OP_READ)
                        } else if (!connected) {
                            closeTcpSession(session, sendRst = true)
                        }
                    } else if (key.isReadable) {
                        readBuffer.clear()
                        val bytesRead = runCatching { session.channel.read(readBuffer) }.getOrElse { -1 }
                        if (bytesRead <= 0) {
                            closeTcpSession(session, sendRst = bytesRead < 0)
                        } else {
                            val payload = ByteArray(bytesRead)
                            readBuffer.flip()
                            readBuffer.get(payload)
                            val dataPacket = PacketParser.buildIpv4TcpPacket(
                                sourceIp = session.key.destinationIp,
                                sourcePort = session.key.destinationPort,
                                destinationIp = session.key.sourceIp,
                                destinationPort = session.key.sourcePort,
                                sequence = session.serverSeqNext,
                                acknowledgement = session.clientSeqNext,
                                flags = ParsedIpPacket.TCP_FLAG_PSH or ParsedIpPacket.TCP_FLAG_ACK,
                                payload = payload,
                                payloadLength = bytesRead
                            )
                            session.serverSeqNext = (session.serverSeqNext + bytesRead) and 0xFFFFFFFFL
                            writePacketToTun(dataPacket)
                        }
                    }
                }
            }
        }
    }

    private fun closeTcpSession(session: TcpSession, sendRst: Boolean) {
        if (session.closed) return
        session.closed = true
        tcpSessions.remove(session.key)
        runCatching { session.channel.close() }
        val flags = if (sendRst) {
            ParsedIpPacket.TCP_FLAG_RST or ParsedIpPacket.TCP_FLAG_ACK
        } else {
            ParsedIpPacket.TCP_FLAG_FIN or ParsedIpPacket.TCP_FLAG_ACK
        }
        val packet = PacketParser.buildIpv4TcpPacket(
            sourceIp = session.key.destinationIp,
            sourcePort = session.key.destinationPort,
            destinationIp = session.key.sourceIp,
            destinationPort = session.key.sourcePort,
            sequence = session.serverSeqNext,
            acknowledgement = session.clientSeqNext,
            flags = flags
        )
        writePacketToTun(packet)
    }

    private fun startPeriodicFlushLoop() {
        periodicFlushJob = serviceScope.launch {
            while (isActive) {
                delay(FLUSH_INTERVAL_MS)
                repository.flushCacheNow()
            }
        }
    }

    private fun recordAccess(
        identity: AppIdentity,
        rawDomainOrIp: String,
        sampleUrl: String,
        destinationIp: String
    ) {
        hitCache.recordHit(
            sourcePackage = identity.packageName,
            sourceAppName = identity.appName,
            rawDomainOrIp = rawDomainOrIp,
            sampleUrl = sampleUrl,
            destinationIp = destinationIp
        )
        _runtimeState.value = _runtimeState.value.copy(
            lastObservedEvent = "${identity.appName} -> $rawDomainOrIp ($destinationIp)"
        )
    }

    private fun lookupMappedDomain(ip: String): String? {
        synchronized(dnsMapLock) {
            return dnsIpToDomain[ip]
        }
    }

    private fun writePacketToTun(packet: ByteArray) {
        synchronized(tunWriteLock) {
            runCatching {
                tunOutput?.write(packet)
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.vpn_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.vpn_notification_channel_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val launchIntent = Intent(this, MainActivity::class.java)
        val pendingLaunch = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, LocalTrafficVpnService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStop = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("TrafficLedger Local VPN")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setOngoing(true)
            .setContentIntent(pendingLaunch)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop VPN", pendingStop)
            .build()
    }

    companion object {
        const val ACTION_START = "com.trafficledger.vpn.START"
        const val ACTION_STOP = "com.trafficledger.vpn.STOP"
        const val ACTION_FLUSH_CACHE = "com.trafficledger.vpn.FLUSH_CACHE"
        private const val NOTIFICATION_CHANNEL_ID = "traffic_ledger_vpn"
        private const val NOTIFICATION_ID = 1001
        private const val FLUSH_INTERVAL_MS = 15_000L

        private val _runtimeState = MutableStateFlow(VpnRuntimeState())
        val runtimeState: StateFlow<VpnRuntimeState> = _runtimeState.asStateFlow()
    }
}
