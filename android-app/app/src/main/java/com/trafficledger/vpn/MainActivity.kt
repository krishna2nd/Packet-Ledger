package com.trafficledger.vpn

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.trafficledger.vpn.ui.TrafficLedgerScreen
import com.trafficledger.vpn.ui.TrafficViewModel
import com.trafficledger.vpn.ui.theme.TrafficLedgerTheme
import com.trafficledger.vpn.vpn.LocalTrafficVpnService
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val viewModel: TrafficViewModel by viewModels()
    private var startupPrompted = false

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.refreshPermissionStatus()
        if (result.resultCode == Activity.RESULT_OK) {
            launchVpnService()
        } else {
            viewModel.notifyMessage("VPN permission is required to intercept traffic.")
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        requestVpnPermissionAndStart()
    }

    private val createCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            viewModel.exportCsvToUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TrafficLedgerTheme {
                TrafficLedgerScreen(
                    viewModel = viewModel,
                    onRequestVpnPermission = ::ensureNotificationThenRequestVpn,
                    onStartVpn = ::ensureNotificationThenRequestVpn,
                    onStopVpn = ::stopVpnService,
                    onSaveCsvClick = { suggestedName ->
                        createCsvLauncher.launch(suggestedName)
                    },
                    onShareCsvClick = ::shareCsvReport
                )
            }
        }

        if (savedInstanceState == null && !startupPrompted) {
            startupPrompted = true
            window.decorView.post {
                ensureNotificationThenRequestVpn()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissionStatus()
    }

    private fun ensureNotificationThenRequestVpn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        requestVpnPermissionAndStart()
    }

    private fun requestVpnPermissionAndStart() {
        val prepareIntent = VpnService.prepare(this)
        viewModel.refreshPermissionStatus()
        if (prepareIntent != null) {
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            launchVpnService()
        }
    }

    private fun launchVpnService() {
        val intent = Intent(this, LocalTrafficVpnService::class.java).apply {
            action = LocalTrafficVpnService.ACTION_START
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopVpnService() {
        val intent = Intent(this, LocalTrafficVpnService::class.java).apply {
            action = LocalTrafficVpnService.ACTION_STOP
        }
        startService(intent)
    }

    private fun shareCsvReport() {
        lifecycleScope.launch {
            val uri = viewModel.prepareShareCsvUri()
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, "Export TrafficLedger CSV"))
        }
    }
}
