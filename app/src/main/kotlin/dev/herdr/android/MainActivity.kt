package dev.herdr.android

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import dev.herdr.android.notifications.AgentNotificationReceiver
import dev.herdr.android.state.AppController
import dev.herdr.android.ui.HcAppRoot
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val controller: AppController by viewModels()
    private var nfcAdapter: NfcAdapter? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Permissions enable offline whisper.cpp recording, QR camera, & notifications */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        requestOptionalRuntimePermissions()
        handleIncomingIntent(intent)

        lifecycleScope.launch {
            controller.settings.collect { s ->
                if (s.keepScreenAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }

        setContent {
            HcAppRoot(controller = controller)
        }
    }

    override fun onResume() {
        super.onResume()
        enableNfcForegroundDispatch()
    }

    override fun onPause() {
        super.onPause()
        runCatching { nfcAdapter?.disableForegroundDispatch(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && controller.settings.value.volumeDownDrawsRune) {
            controller.setShowRuneDrawOverlay(!controller.ui.value.showRuneDrawOverlay)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun enableNfcForegroundDispatch() {
        val adapter = nfcAdapter ?: return
        if (!adapter.isEnabled) return
        val intent = Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_MUTABLE)
        val filters = arrayOf(IntentFilter(NfcAdapter.ACTION_TECH_DISCOVERED))
        val techLists = arrayOf(arrayOf(IsoDep::class.java.name))
        runCatching { adapter.enableForegroundDispatch(this, pi, filters, techLists) }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        // NFC PIV Smart Card tag discovery
        val nfcTag: Tag? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        }
        if (nfcTag != null) {
            controller.onNfcTagDiscovered(nfcTag)
        }

        intent.getStringExtra(AgentNotificationReceiver.EXTRA_TERMINAL_ADDRESS)?.let { addr ->
            controller.focusTerminal(addr)
        }
        intent.dataString?.let { uri ->
            if (uri.startsWith("hc://") || uri.startsWith("herdr://") || uri.startsWith("ssh://") || uri.startsWith("tailscale://")) {
                if (controller.importHostFromUri(uri)) {
                    controller.toast("Imported host from URI")
                }
            }
        }
    }

    private fun requestOptionalRuntimePermissions() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed += Manifest.permission.RECORD_AUDIO
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }
}
