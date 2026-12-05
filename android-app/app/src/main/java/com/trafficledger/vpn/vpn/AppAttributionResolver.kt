package com.trafficledger.vpn.vpn

import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress

data class AppIdentity(
    val uid: Int,
    val packageName: String,
    val appName: String
)

/**
 * Resolves outbound packet 5-tuple to the originating Android app UID, package name, and label.
 */
class AppAttributionResolver(private val context: Context) {

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val packageManager: PackageManager = context.packageManager

    private val uidCacheLock = Any()
    private val uidCache = object : LinkedHashMap<Int, AppIdentity>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, AppIdentity>?): Boolean {
            return size > 256
        }
    }

    fun resolveApp(
        protocol: Int,
        sourceIp: String,
        sourcePort: Int,
        destinationIp: String,
        destinationPort: Int
    ): AppIdentity {
        val uid = resolveUid(protocol, sourceIp, sourcePort, destinationIp, destinationPort)
        if (uid <= 0) {
            return AppIdentity(
                uid = uid,
                packageName = "system.kernel",
                appName = "System / Unknown"
            )
        }
        return resolveIdentityForUid(uid)
    }

    private fun resolveUid(
        protocol: Int,
        sourceIp: String,
        sourcePort: Int,
        destinationIp: String,
        destinationPort: Int
    ): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val local = InetSocketAddress(InetAddress.getByName(sourceIp), sourcePort)
                val remote = InetSocketAddress(InetAddress.getByName(destinationIp), destinationPort)
                val uid = connectivityManager.getConnectionOwnerUid(protocol, local, remote)
                if (uid != Process.INVALID_UID && uid >= 0) {
                    return uid
                }
            }
        }
        return lookupUidFromProcNet(protocol, sourcePort)
    }

    private fun lookupUidFromProcNet(protocol: Int, localPort: Int): Int {
        val procPaths = when (protocol) {
            ParsedIpPacket.PROTOCOL_TCP -> listOf("/proc/net/tcp6", "/proc/net/tcp")
            ParsedIpPacket.PROTOCOL_UDP -> listOf("/proc/net/udp6", "/proc/net/udp")
            else -> emptyList()
        }
        val portHex = localPort.toString(16).uppercase().padStart(4, '0')

        for (path in procPaths) {
            val file = File(path)
            if (!file.canRead()) continue
            runCatching {
                file.useLines { lines ->
                    for (line in lines.drop(1)) {
                        val cols = line.trim().split(Regex("\\s+"))
                        if (cols.size > 7) {
                            val localPortHex = cols[1].substringAfter(':', "")
                            if (localPortHex.equals(portHex, ignoreCase = true)) {
                                val uid = cols[7].toIntOrNull()
                                if (uid != null && uid >= 0) return uid
                            }
                        }
                    }
                }
            }
        }
        return Process.INVALID_UID
    }

    private fun resolveIdentityForUid(uid: Int): AppIdentity {
        synchronized(uidCacheLock) {
            uidCache[uid]?.let { return it }
        }

        val packages = runCatching { packageManager.getPackagesForUid(uid) }.getOrNull()
        val pkg = packages?.firstOrNull() ?: "uid.$uid"
        val label = if (packages != null && packages.isNotEmpty()) {
            runCatching {
                val appInfo = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(appInfo).toString()
            }.getOrDefault(pkg)
        } else {
            when (uid) {
                0 -> "Root / Kernel"
                1000 -> "Android System"
                else -> "UID $uid"
            }
        }

        val identity = AppIdentity(uid = uid, packageName = pkg, appName = label)
        synchronized(uidCacheLock) {
            uidCache[uid] = identity
        }
        return identity
    }
}
