package dev.herdr.android.i18n

import androidx.compose.runtime.compositionLocalOf
import java.util.Locale

data class AppStrings(
    val languageCode: String,
    val languageName: String,
    val spaces: String,
    val agents: String,
    val inbox: String,
    val diff: String,
    val files: String,
    val preview: String,
    val hosts: String,
    val keys: String,
    val settings: String,
    val terminal: String,
    val chat: String,
    val approve: String,
    val deny: String,
    val connect: String,
    val scanQr: String,
    val lanScan: String,
    val voiceDictation: String,
    val drawRune: String,
    val screenshot: String,
    val unlockTitle: String,
)

object AppLocalizations {
    val En = AppStrings("en", "English", "Spaces", "Agents", "Agent Inbox", "Diff", "Files", "Preview", "Hosts", "Keys", "Settings", "Term", "Chat", "Approve", "Deny", "Connect", "Scan QR", "LAN Scan", "Voice Dictation", "Draw Rune", "Shot", "Unlock Herdr")
    val Zh = AppStrings("zh", "简体中文", "工作区", "智能体", "智能体收件箱", "变更", "文件", "预览", "主机", "密钥", "设置", "终端", "对话", "批准", "拒绝", "连接", "扫码", "局域网扫描", "语音听写", "手势画符", "截屏", "解锁 Herdr")
    val Ja = AppStrings("ja", "日本語", "スペース", "エージェント", "受信トレイ", "差分", "ファイル", "プレビュー", "ホスト", "鍵", "設定", "端末", "チャット", "承認", "拒否", "接続", "QRスキャン", "LAN検索", "音声入力", "ルーン描画", "スクショ", "Herdr のロック解除")
    val Es = AppStrings("es", "Español", "Espacios", "Agentes", "Bandeja", "Diff", "Archivos", "Vista", "Hosts", "Claves", "Ajustes", "Term", "Chat", "Aprobar", "Rechazar", "Conectar", "Escanear QR", "Escaneo LAN", "Dictado", "Dibujar Runa", "Captura", "Desbloquear Herdr")
    val De = AppStrings("de", "Deutsch", "Bereiche", "Agenten", "Posteingang", "Diff", "Dateien", "Vorschau", "Hosts", "Schlüssel", "Einstellungen", "Term", "Chat", "Genehmigen", "Ablehnen", "Verbinden", "QR-Scan", "LAN-Scan", "Diktat", "Rune zeichnen", "Foto", "Herdr entsperren")
    val Fr = AppStrings("fr", "Français", "Espaces", "Agents", "Boîte", "Diff", "Fichiers", "Aperçu", "Hôtes", "Clés", "Paramètres", "Term", "Chat", "Approuver", "Refuser", "Connecter", "Scanner QR", "Scan LAN", "Dictée", "Tracer Rune", "Capture", "Déverrouiller Herdr")
    val Ko = AppStrings("ko", "한국어", "스페이스", "에이전트", "받은함", "변경", "파일", "미리보기", "호스트", "키", "설정", "터미널", "채팅", "승인", "거부", "연결", "QR 스캔", "LAN 스캔", "음성 입력", "룬 그리기", "캡처", "Herdr 잠금 해제")

    val all: List<AppStrings> = listOf(En, Zh, Ja, Es, De, Fr, Ko)

    fun resolve(code: String): AppStrings {
        val effective = if (code == "system" || code.isBlank()) Locale.getDefault().language else code
        return all.firstOrNull { it.languageCode.equals(effective, ignoreCase = true) } ?: En
    }
}

val LocalAppStrings = compositionLocalOf { AppLocalizations.En }
