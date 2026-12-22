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
    data object NeedsToken : Update
    data object Checking : Update
    data object UpToDate : Update
    data class Available(val m: Manifest, val asset: String) : Update
    data class Downloading(val part: Float) : Update
    data object Installing : Update
    data class Failed(val why: String) : Update
}

/**
 * Mise a jour depuis les publications du depot GitHub prive : lit latest.json, telecharge l'APK,
 * verifie son empreinte et l'installe. Android refuse un APK signe par une autre cle.
 */
class Updater(private val context: Context, private val store: Store) {
    val state = MutableStateFlow<Update>(Update.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private class Http(val code: Int) : Exception()

    init { live = this }

    fun check(manual: Boolean) {
        if (state.value is Update.Downloading || state.value is Update.Checking || state.value is Update.Installing) return
        val token = store.token ?: run { state.value = Update.NeedsToken; return }
        state.value = Update.Checking
        scope.launch {
            state.value = try {
                val rel = json.parseToJsonElement(String(get("https://api.github.com/repos/$REPO/releases/latest", token, "application/vnd.github+json"))).jsonObject
                val assets = rel.getValue("assets").jsonArray.associate {
                    it.jsonObject.getValue("name").jsonPrimitive.content to it.jsonObject.getValue("url").jsonPrimitive.content
                }
                val m = json.decodeFromString<Manifest>(String(get(assets.getValue("latest.json"), token, "application/octet-stream")))
                require(Regex("[0-9a-f]{64}").matches(m.sha256) && m.size in 1..(300L shl 20))
                if (m.versionCode > BuildConfig.VERSION_CODE) Update.Available(m, assets.getValue(m.file)) else Update.UpToDate
            } catch (e: Http) {
                if (e.code == 401 || e.code == 403 || e.code == 404) Update.Failed("GitHub refuse l'accès : jeton expiré ou sans droit sur le dépôt") else Update.Failed("GitHub ne répond pas (${e.code})")
            } catch (e: Exception) {
                if (manual) Update.Failed("Vérification impossible, réessaie avec une connexion") else Update.Idle
            }
        }
    }

    fun install() {
        val a = state.value as? Update.Available ?: return
        val token = store.token ?: return
        if (!context.packageManager.canRequestPackageInstalls()) {
            // Autorisation Android a donner une seule fois, puis revenir et relancer.
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        state.value = Update.Downloading(0f)
        scope.launch {
            try {
                val f = File(context.cacheDir, "update.apk")
                download(a, token, f)
                state.value = Update.Installing
                commit(f)
            } catch (e: Exception) {
                state.value = Update.Failed("Téléchargement interrompu, réessaie")
            }
        }
    }

    /** GitHub redirige vers un stockage signe : le jeton ne doit pas suivre la redirection. */
    private fun open(url: String, token: String, accept: String): HttpURLConnection {
        var c = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false; connectTimeout = 12_000; readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "MiniTransport")
        }
        if (c.responseCode in 301..308) {
            val to = URL(c.getHeaderField("Location"))
            require(to.protocol == "https")
            c.disconnect()
            c = (to.openConnection() as HttpURLConnection).apply { connectTimeout = 12_000; readTimeout = 30_000 }
        }
        if (c.responseCode != 200) { val code = c.responseCode; c.disconnect(); throw Http(code) }
        return c
    }

    private fun get(url: String, token: String, accept: String): ByteArray {
        val c = open(url, token, accept)
        try { return c.inputStream.use { it.readBytes() } } finally { c.disconnect() }
    }

    private fun download(a: Update.Available, token: String, f: File) {
        val c = open(a.asset, token, "application/octet-stream")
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
        const val REPO = "jeandemalet/minitransport"
        const val TOKEN_PAGE = "https://github.com/settings/personal-access-tokens/new?name=Mini%20Transport&description=Mises%20a%20jour%20du%20jeu&contents=read"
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
