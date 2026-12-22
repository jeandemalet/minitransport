package com.demalet.minitransport

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

@Serializable
data class Manifest(val version: String, val versionCode: Int, val file: String, val sha256: String, val size: Long, val notes: String? = null)

sealed interface Update {
    data object Idle : Update
    data object Checking : Update
    data object UpToDate : Update
    data class Available(val m: Manifest) : Update
    data class Downloading(val part: Float) : Update
    data object Installing : Update
    data class Failed(val why: String) : Update
}

/**
 * Mise a jour automatique, comme Nareader : lit latest.json sur le site, telecharge l'APK,
 * verifie son empreinte et l'installe. Android refuse un APK signe par une autre cle.
 */
class Updater(private val context: Context) {
    val state = MutableStateFlow<Update>(Update.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }

    init { live = this }

    fun check(manual: Boolean) {
        if (state.value is Update.Downloading || state.value is Update.Checking || state.value is Update.Installing) return
        state.value = Update.Checking
        scope.launch {
            state.value = try {
                val m = json.decodeFromString<Manifest>(String(open("latest.json?t=${System.currentTimeMillis()}").let { c -> try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() } }))
                require(Regex("[0-9a-f]{64}").matches(m.sha256) && m.size in 1..(300L shl 20) && Regex("MiniTransport-[A-Za-z0-9._-]{1,80}\\.apk").matches(m.file))
                if (m.versionCode > BuildConfig.VERSION_CODE) Update.Available(m) else Update.UpToDate
            } catch (e: Exception) {
                if (manual) Update.Failed("Vérification impossible, réessaie avec une connexion") else Update.Idle
            }
        }
    }

    fun install() {
        val a = state.value as? Update.Available ?: return
        if (!context.packageManager.canRequestPackageInstalls()) {
            // Autorisation Android a donner une seule fois, puis revenir et relancer.
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        state.value = Update.Downloading(0f)
        scope.launch {
            try {
                val f = File(context.cacheDir, "update.apk")
                download(a, f)
                state.value = Update.Installing
                commit(f)
            } catch (e: Exception) {
                state.value = Update.Failed("Téléchargement interrompu, réessaie")
            }
        }
    }

    private fun open(name: String): HttpURLConnection {
        val c = (URL(FILES + name).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000; readTimeout = 30_000
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "MiniTransport/${BuildConfig.VERSION_NAME}")
        }
        if (c.responseCode != 200 || c.url.protocol != "https") { c.disconnect(); error("Reponse inattendue") }
        return c
    }

    private fun download(a: Update.Available, f: File) {
        val c = open(a.m.file)
        val md = MessageDigest.getInstance("SHA-256")
        var n = 0L
        try {
            c.inputStream.use { input -> f.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val k = input.read(buf)
                    if (k < 0) break
                    out.write(buf, 0, k); md.update(buf, 0, k); n += k
                    check(n <= a.m.size)
                    state.value = Update.Downloading(n.toFloat() / a.m.size)
                }
            } }
        } finally { c.disconnect() }
        check(n == a.m.size && md.digest().joinToString("") { "%02x".format(it) } == a.m.sha256) { "Fichier abîmé" }
    }

    internal fun commit(f: File) {
        val pi = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(f.length())
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val intent = Intent(context, InstallReceiver::class.java)
            s.commit(PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
        }
    }

    companion object {
        const val FILES = "https://jeandemalet.fr/minitransport/releases/"
        var live: Updater? = null
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                @Suppress("DEPRECATION")
                i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.live?.state?.value = Update.Idle
            else -> Updater.live?.state?.value = Update.Failed("Android a refusé l'installation")
        }
    }
}
