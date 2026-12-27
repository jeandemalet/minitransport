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
import androidx.core.content.FileProvider
import com.demalet.minitransport.core.Fetch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class Manifest(val version: String, val versionCode: Int, val file: String, val sha256: String, val size: Long, val notes: String? = null,
    /** Ce qu'Android compile des l'installation (fichier .dm en base 64) : sans lui, chaque mise a jour repart au ralenti pour un jour ou deux. */ val profile: String? = null)

sealed interface Update {
    data object Idle : Update
    data object Checking : Update
    data object UpToDate : Update
    data class Available(val m: Manifest) : Update
    data class Downloading(val part: Float) : Update
    data object Installing : Update
    /** m : version a reprendre ; file : deja telechargee, Android l'a refusee, on passe par son installateur. */
    data class Failed(val why: String, val m: Manifest? = null, val file: File? = null) : Update
}

/**
 * Mise a jour automatique, comme Nareader : lit latest.json, telecharge l'APK (Fetch) sur GitHub ou, a defaut, sur le site,
 * verifie son empreinte et l'installe. Android refuse un APK signe par une autre cle.
 * Un echec dit toujours pourquoi, et l'essai suivant reprend ou le precedent s'est arrete.
 */
class Updater(private val context: Context) {
    val state = MutableStateFlow<Update>(Update.Idle)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true }
    private var fetch: Pair<Manifest, List<Fetch>>? = null
    private var current: Pair<Manifest, File>? = null
    /** Question d'Android arrivee pendant que le jeu etait en arriere-plan : posee au retour. */
    private var asked: Intent? = null
    /** La question d'Android est a l'ecran, ou l'a ete : on ne parle plus de silence. */
    private var prompted = false
    private var front = false
    /** Une partie est a l'ecran : l'installation, qui ferme le jeu, attend l'accueil ou la mise en arriere-plan. */
    @Volatile var busy: () -> Boolean = { false }
    var before: suspend () -> Unit = {}

    init { live = this }

    fun check(manual: Boolean) {
        if (state.value is Update.Downloading || state.value is Update.Checking || state.value is Update.Installing) return
        state.value = Update.Checking; looked = android.os.SystemClock.elapsedRealtime()
        scope.launch {
            state.value = try {
                val m = json.decodeFromString<Manifest>(String((try { open(FILES + "latest.json?t=${System.currentTimeMillis()}") } catch (e: java.io.IOException) { open(GIT + "latest/download/latest.json") }).let { c -> try { c.inputStream.use { it.readBytes() } } finally { c.disconnect() } }))
                require(Regex("[0-9a-f]{64}").matches(m.sha256) && m.size in 1..(300L shl 20) && Regex("MiniTransport-[A-Za-z0-9._-]{1,80}\\.apk").matches(m.file))
                if (m.versionCode > BuildConfig.VERSION_CODE) Update.Available(m) else Update.UpToDate
            } catch (e: Exception) {
                if (manual) Update.Failed("Vérification impossible, réessaie avec une connexion") else Update.Idle
            }
        }
    }

    fun install() {
        val s = state.value
        val m = when (s) { is Update.Available -> s.m; is Update.Failed -> s.m; else -> null } ?: return check(true)
        if (!context.packageManager.canRequestPackageInstalls()) {
            // Autorisation Android a donner une seule fois, puis revenir et relancer.
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        (s as? Update.Failed)?.file?.takeIf { it.isFile }?.let { if (byHand(it)) return }
        state.value = Update.Downloading(0f)
        scope.launch {
            val f = File(File(context.cacheDir, "update").apply { mkdirs() }, m.file)
            try {
                f.parentFile?.listFiles()?.forEach { if (it != f) it.delete() }
                // Memes octets des deux cotes : le site reprend ce que GitHub a laisse, et inversement.
                val from = fetch?.takeIf { it.first == m }?.second ?: listOf(GIT + "download/v${m.version}/", FILES).map { Fetch(URL(it + m.file), m.size, m.sha256, f, "MiniTransport/${BuildConfig.VERSION_NAME}") }.also { fetch = m to it }
                try { from[0].get { k -> state.value = Update.Downloading(k) } } catch (e: java.io.IOException) { from[1].get { k -> state.value = Update.Downloading(k) } }
            } catch (e: Exception) {
                android.util.Log.w("MiniMaj", "telechargement", e)
                state.value = Update.Failed(if (e is java.net.UnknownHostException || e is java.net.ConnectException) "Pas de connexion" else if (context.filesDir.usableSpace < m.size + 20_000_000L) "Plus assez de place sur le téléphone" else "Connexion trop faible", m)
                return@launch
            }
            state.value = Update.Downloading(1f)
            while (busy()) delay(400)
            before()
            prompted = false; state.value = Update.Installing; current = m to f
            try { commit(f, m.profile) } catch (e: Exception) { android.util.Log.w("MiniMaj", "installation", e); refused("Installation refusée") ; return@launch }
            // Android ne repond pas toujours : au bout d'une minute, on propose son installateur.
            delay(60_000)
            if (state.value == Update.Installing && asked == null && !prompted) refused("Android ne répond pas")
        }
    }

    /** L'installateur du telephone, qui montre lui-meme ce qui bloque. */
    private fun byHand(f: File) = try {
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(context, context.packageName + ".files", f), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: Exception) { false }

    /** Reponse d'Android a l'installation. */
    internal fun answer(status: Int, message: String?, ask: Intent?) {
        android.util.Log.i("MiniMaj", "reponse $status $message")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> { prompted = true; asked = ask; if (front) resumed() }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> if (message?.contains("rejected", true) == true) state.value = current?.let { Update.Available(it.first) } ?: Update.Idle
                else refused("Bloquée par Android")
            PackageInstaller.STATUS_FAILURE_BLOCKED -> refused("Bloquée par le téléphone")
            PackageInstaller.STATUS_FAILURE_STORAGE -> refused("Plus assez de place")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> refused("Version incompatible")
            // Un profil refuse ne doit pas bloquer la mise a jour : le meme APK repart seul.
            else -> { val f = current?.second; if (f != null && tuned) try { commit(f) } catch (e: Exception) { refused("Installation refusée") } else refused("Installation refusée") }
        }
    }
    private fun refused(why: String) { state.value = Update.Failed(why, current?.first, current?.second) }

    private var looked = 0L
    fun resumed() {
        front = true
        asked?.let { asked = null; context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return }
        // De retour sans reponse d'Android : sa question a ete quittee. L'installateur du telephone prend le relais.
        if (prompted && state.value == Update.Installing) scope.launch { delay(20_000); if (front && asked == null && state.value == Update.Installing) refused("Installation interrompue") }
        // Un jeu garde en memoire plusieurs jours cherche aussi les nouveautes.
        else if ((state.value == Update.Idle || state.value == Update.UpToDate) && looked > 0 && android.os.SystemClock.elapsedRealtime() - looked > 6 * 3_600_000L) check(false)
    }
    fun paused() { front = false }

    private fun open(url: String): HttpURLConnection {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000; readTimeout = 30_000
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "MiniTransport/${BuildConfig.VERSION_NAME}")
        }
        if (c.responseCode != 200 || c.url.protocol != "https") { c.disconnect(); throw java.io.IOException("Reponse inattendue") }
        return c
    }

    /** Installation demandee avec un profil. */
    private var tuned = false
    internal fun commit(f: File, profile: String? = null) {
        val hints = profile?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() }?.takeIf { it.size in 1..4_000_000 }; tuned = hints != null
        val pi = context.packageManager.packageInstaller
        // Un essai interrompu laisse sa session ouverte et peut gener le suivant.
        pi.mySessions.forEach { try { pi.abandonSession(it.sessionId) } catch (_: Exception) {} }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(f.length() + (hints?.size ?: 0))
            setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = pi.createSession(params)
        pi.openSession(id).use { s ->
            s.openWrite("base.apk", 0, f.length()).use { out -> f.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            if (hints != null) s.openWrite("base.dm", 0, hints.size.toLong()).use { out -> out.write(hints); s.fsync(out) }
            val intent = Intent(context, InstallReceiver::class.java)
            s.commit(PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE).intentSender)
        }
    }

    companion object {
        const val GIT = "https://github.com/jeandemalet/minitransport/releases/"
        const val FILES = "https://jeandemalet.fr/minitransport/releases/"
        var live: Updater? = null
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        @Suppress("DEPRECATION")
        Updater.live?.answer(i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE), i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), i.getParcelableExtra(Intent.EXTRA_INTENT))
    }
}
