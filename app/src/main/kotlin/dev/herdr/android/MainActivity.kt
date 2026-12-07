package dev.herdr.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* Granted permissions automatically enable voice dictation & agent notifications */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(AgentNotificationReceiver.EXTRA_TERMINAL_ADDRESS)?.let { addr ->
            controller.focusTerminal(addr)
        }
        intent.dataString?.let { uri ->
            if (uri.startsWith("hc://") || uri.startsWith("herdr://") || uri.startsWith("ssh://")) {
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
