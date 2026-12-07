package dev.herdr.android.state

import dev.herdr.core.herdr.AgentChatSession
import dev.herdr.core.herdr.AgentStatus
import dev.herdr.core.herdr.TerminalRecord
import dev.herdr.core.transport.HostCapabilities
import dev.herdr.core.transport.HostProfile
import dev.herdr.core.transport.KnownHostPin
import dev.herdr.core.transport.TransportMode

sealed class SessionConnectionState {
    data object Idle : SessionConnectionState()
    data class Connecting(val stage: String) : SessionConnectionState()
    data class Authenticating(val reason: String) : SessionConnectionState()
    data class Connected(val detail: String, val rttMs: Int? = null) : SessionConnectionState()
    data class Reconnecting(
        val attempt: Int,
        val countdownSec: Int,
        val lastError: String,
    ) : SessionConnectionState()
    data class Disconnected(val message: String) : SessionConnectionState()
}

sealed class AuthPromptRequest {
    abstract val sessionKey: String
    abstract val hostName: String

    data class Password(
        override val sessionKey: String,
        override val hostName: String,
        val username: String,
        val allowSave: Boolean = true,
        val onSubmit: (password: String?, saveToHost: Boolean) -> Unit,
    ) : AuthPromptRequest()

    data class KeyPassphrase(
        override val sessionKey: String,
        override val hostName: String,
        val keyName: String,
        val onSubmit: (passphrase: String?) -> Unit,
    ) : AuthPromptRequest()

    data class KeyboardInteractive(
        override val sessionKey: String,
        override val hostName: String,
        val prompt: String,
        val onSubmit: (answer: String?) -> Unit,
    ) : AuthPromptRequest()

    data class HostKeyVerification(
        override val sessionKey: String,
        override val hostName: String,
        val hostPort: String,
        val algorithm: String,
        val newFingerprintSha256: String,
        val existingPin: KnownHostPin?,
        val onDecision: (accepted: Boolean, pin: Boolean) -> Unit,
    ) : AuthPromptRequest()

    data class TailscaleCheck(
        override val sessionKey: String,
        override val hostName: String,
        val message: String,
        val checkUrl: String?,
        val onCancel: () -> Unit,
    ) : AuthPromptRequest()
}

sealed class HostTestStatus {
    data object Idle : HostTestStatus()
    data object Testing : HostTestStatus()
    data class Success(val rttMs: Long, val capabilities: HostCapabilities) : HostTestStatus()
    data class Failed(val message: String) : HostTestStatus()
}

/**
 * Snapshot of a live or resumable session displayed on Home and in the Session Switcher.
 */
data class ActiveSessionSummary(
    val sessionKey: String,
    val hostId: String,
    val hostName: String,
    val hostIcon: String,
    val targetLabel: String,
    val resolvedTransport: TransportMode,
    val connectionState: SessionConnectionState,
    val terminalTitle: String,
    val multiplexerKind: String? = null, // "herdr" | "tmux" | null
    val multiplexerLabel: String? = null,
    val previewLines: List<String> = emptyList(),
    val activeAgentsCount: Int = 0,
    val blockedAgentsCount: Int = 0,
    val rttMs: Int? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
    val lastActivityMs: Long = System.currentTimeMillis(),
) {
    val isConnected: Boolean get() = connectionState is SessionConnectionState.Connected
}

data class AgentUsageQuota(
    val id: String,
    val provider: String,
    val planLabel: String,
    val sessionUsedPercent: Int,
    val sessionResetLabel: String,
    val weeklyUsedPercent: Int,
    val weeklyResetLabel: String,
    val activeSessions: Int,
    val tokenSummary: String,
)

/**
 * Real aggregated agent inbox item from any currently connected session.
 */
data class InboxEntry(
    val id: String, // "$sessionKey::${terminal.address}"
    val sessionKey: String,
    val hostId: String,
    val hostName: String,
    val spaceName: String,
    val terminal: TerminalRecord,
    val chatSession: AgentChatSession? = null,
) {
    val status: AgentStatus get() = terminal.effectiveStatus()
    val address: String get() = terminal.address
}
