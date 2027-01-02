package dev.t1m3.qplayer.desktop.kmp

import dev.t1m3.qplayer.util.Logger
import java.nio.charset.StandardCharsets
import java.util.Base64
import kotlin.concurrent.thread

/**
 * The Windows notification-centre toast shown when an update finishes downloading.
 *
 * Raised through the built-in Windows PowerShell's WinRT projection rather than hand-written
 * COM, in a hidden process so no console flashes. Toasts need a registered AppUserModelID:
 * the installed copy has one (Setup's Start-menu shortcut); a portable copy falls back to
 * PowerShell's own so the toast still appears, just under that name.
 */
internal object WindowsUpdateToast {
    private const val APP_ID = "dev.t1m3.qplayer"
    private const val POWERSHELL_APP_ID = "{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\\WindowsPowerShell\\v1.0\\powershell.exe"

    fun show(title: String, body: String, installed: Boolean) {
        thread(name = "qplayer-update-toast", isDaemon = true) {
            try {
                val appId = if (installed) APP_ID else POWERSHELL_APP_ID
                val xml = "<toast><visual><binding template=\"ToastGeneric\">" +
                    "<text>${escapeXml(title)}</text><text>${escapeXml(body)}</text>" +
                    "</binding></visual></toast>"
                val script = """
                    [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null
                    [Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime] | Out-Null
                    ${'$'}doc = New-Object Windows.Data.Xml.Dom.XmlDocument
                    ${'$'}doc.LoadXml(${psQuote(xml)})
                    [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier(${psQuote(appId)}).Show([Windows.UI.Notifications.ToastNotification]::new(${'$'}doc))
                """.trimIndent()
                val encoded = Base64.getEncoder().encodeToString(script.toByteArray(StandardCharsets.UTF_16LE))
                val process = ProcessBuilder(
                    "powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
                    "-WindowStyle", "Hidden", "-EncodedCommand", encoded,
                ).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
                if (!process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) process.destroy()
                else if (process.exitValue() != 0) Logger.warn("update toast exited with {}", process.exitValue())
            } catch (error: Exception) {
                Logger.warn("update toast failed: {}", error.toString())
            }
        }
    }

    internal fun escapeXml(text: String): String = text
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    /** A PowerShell single-quoted literal: only `'` needs doubling. */
    internal fun psQuote(text: String): String = "'" + text.replace("'", "''") + "'"
}
