package ai.nexa.personal.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class NexaOtaManifest(
    val latestVersionName: String,
    val versionCode: Int,
    val minAndroidSdk: Int,
    val targetSdk: Int,
    val releaseDate: String,
    val apkUrl: String,
    val apkSha256: String,
    val apkSizeBytes: Long,
    val changelog: String,
    val newFeatures: List<String>,
    val bugFixes: List<String>,
    val securityFixes: List<String>,
    val mandatory: Boolean
)

enum class OtaStage {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    VERIFYING,
    READY_TO_INSTALL,
    ERROR
}

data class OtaState(
    val stage: OtaStage = OtaStage.IDLE,
    val progress: Int = 0,
    val message: String = "",
    val manifest: NexaOtaManifest? = null,
    val verifiedApk: File? = null
)

/**
 * Self-hosted OTA update client for NEXA ONE.
 * Enforces SHA-256 checksum, packageName == "ai.nexa.personal", versionCode > installed,
 * and signing certificate SHA-256 continuity before launching Android's official package installer.
 */
object NexaOtaUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(OtaState())
    val state: StateFlow<OtaState> = _state.asStateFlow()

    @Volatile
    private var activeJob: Job? = null

    fun parseManifest(rawJson: String): NexaOtaManifest {
        val o = JSONObject(rawJson)
        fun strList(key: String): List<String> {
            val arr = o.optJSONArray(key) ?: return emptyList()
            return List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        }
        val sha = o.getString("apkSha256").trim().lowercase()
        require(sha.length == 64 && sha.all { it in '0'..'9' || it in 'a'..'f' } && sha.any { it != '0' }) {
            "Invalid or placeholder apkSha256 in OTA manifest"
        }
        val sizeBytes = o.optLong("apkSizeBytes", 0L)
        require(sizeBytes > 0L) { "OTA manifest apkSizeBytes must be > 0" }
        val url = o.getString("apkUrl").trim()
        require(url.startsWith("https://")) { "OTA apkUrl must use HTTPS" }
        return NexaOtaManifest(
            latestVersionName = o.getString("latestVersionName").trim(),
            versionCode = o.getInt("versionCode"),
            minAndroidSdk = o.optInt("minAndroidSdk", 24),
            targetSdk = o.optInt("targetSdk", 36),
            releaseDate = o.optString("releaseDate", ""),
            apkUrl = url,
            apkSha256 = sha,
            apkSizeBytes = sizeBytes,
            changelog = o.optString("changelog", ""),
            newFeatures = strList("newFeatures"),
            bugFixes = strList("bugFixes"),
            securityFixes = strList("securityFixes"),
            mandatory = o.optBoolean("mandatory", false)
        )
    }

    fun isUpdateEligible(
        manifest: NexaOtaManifest,
        installedVersionCode: Int,
        deviceSdkInt: Int = Build.VERSION.SDK_INT
    ): Boolean {
        if (deviceSdkInt < manifest.minAndroidSdk) return false
        if (manifest.versionCode <= installedVersionCode) return false
        return true
    }

    fun checkForUpdate(context: Context, currentVersionCode: Int) {
        if (activeJob?.isActive == true) return
        val url = NexaPrefs.otaManifestUrl
        if (!url.startsWith("https://")) {
            _state.value = OtaState(OtaStage.ERROR, 0, "OTA manifest URL must use HTTPS.")
            return
        }
        _state.value = OtaState(OtaStage.CHECKING, 0, "Checking for NEXA ONE updates…")
        activeJob = scope.launch {
            runCatching {
                val client = OkHttpClient.Builder()
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .build()
                val req = Request.Builder().url(url).get().build()
                client.newCall(req).execute().use { resp ->
                    check(resp.isSuccessful) { "Manifest check failed: HTTP ${resp.code}" }
                    val body = resp.body?.string() ?: error("Empty OTA manifest")
                    parseManifest(body)
                }
            }.fold(
                onSuccess = { manifest ->
                    if (isUpdateEligible(manifest, currentVersionCode)) {
                        _state.value = OtaState(
                            stage = OtaStage.AVAILABLE,
                            progress = 0,
                            message = "NEXA ONE v${manifest.latestVersionName} (${manifest.versionCode}) is available.",
                            manifest = manifest
                        )
                    } else {
                        _state.value = OtaState(
                            stage = OtaStage.UP_TO_DATE,
                            progress = 100,
                            message = "You are on the latest version.",
                            manifest = manifest
                        )
                    }
                },
                onFailure = { err ->
                    _state.value = OtaState(OtaStage.ERROR, 0, "Update check failed: ${err.message ?: "network error"}")
                }
            )
        }
    }

    fun downloadAndVerifyUpdate(context: Context, manifest: NexaOtaManifest, currentVersionCode: Int) {
        if (activeJob?.isActive == true) return
        val appCtx = context.applicationContext
        _state.value = OtaState(OtaStage.DOWNLOADING, 2, "Downloading v${manifest.latestVersionName}…", manifest)
        activeJob = scope.launch {
            val dir = File(appCtx.filesDir, "ota").apply { mkdirs() }
            val partFile = File(dir, "nexa-${manifest.versionCode}.apk.part")
            val finalFile = File(dir, "nexa-${manifest.versionCode}.apk")
            runCatching {
                val existingBytes = if (partFile.isFile) partFile.length() else 0L
                val client = OkHttpClient.Builder()
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.MINUTES)
                    .callTimeout(10, TimeUnit.MINUTES)
                    .build()
                val req = Request.Builder().url(manifest.apkUrl).apply {
                    if (existingBytes > 0L) header("Range", "bytes=$existingBytes-")
                }.build()
                client.newCall(req).execute().use { resp ->
                    val append = resp.code == 206 && existingBytes > 0L
                    if (!append && resp.code == 416 && existingBytes > 0L) {
                        // Already downloaded
                    } else {
                        check(resp.isSuccessful) { "APK download failed: HTTP ${resp.code}" }
                        val body = resp.body ?: error("Empty APK download")
                        val base = if (append) existingBytes else 0L
                        val total = (body.contentLength().coerceAtLeast(1L)) + base
                        var downloaded = base
                        var lastEmit = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(partFile, append).use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    downloaded += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 180L) {
                                        lastEmit = now
                                        val pct = ((downloaded * 85L) / total).toInt().coerceIn(2, 85)
                                        _state.value = OtaState(OtaStage.DOWNLOADING, pct, "Downloading (${downloaded / (1024 * 1024)} MB)…", manifest)
                                    }
                                }
                                out.fd.sync()
                            }
                        }
                    }
                }

                _state.value = OtaState(OtaStage.VERIFYING, 90, "Verifying SHA-256 & signing certificate…", manifest)
                if (manifest.apkSizeBytes > 0L && partFile.length() != manifest.apkSizeBytes) {
                    partFile.delete()
                    error("Downloaded APK size (${partFile.length()} B) does not match manifest (${manifest.apkSizeBytes} B).")
                }
                val actualSha = sha256(partFile)
                check(actualSha.equals(manifest.apkSha256, ignoreCase = true)) {
                    partFile.delete()
                    "APK SHA-256 mismatch (expected ${manifest.apkSha256.take(12)}, got ${actualSha.take(12)})."
                }

                check(verifyApkIdentityAndSignature(appCtx, partFile, currentVersionCode)) {
                    partFile.delete()
                    "APK rejected: package identity, version, or signing certificate does not match."
                }

                finalFile.delete()
                check(partFile.renameTo(finalFile)) { "Could not stage verified APK." }
                finalFile
            }.fold(
                onSuccess = { apk ->
                    _state.value = OtaState(
                        stage = OtaStage.READY_TO_INSTALL,
                        progress = 100,
                        message = "Verified v${manifest.latestVersionName} ready to install.",
                        manifest = manifest,
                        verifiedApk = apk
                    )
                },
                onFailure = { err ->
                    if (err is CancellationException) throw err
                    _state.value = OtaState(
                        stage = OtaStage.ERROR,
                        progress = 0,
                        message = err.message ?: "OTA download/verification failed.",
                        manifest = manifest
                    )
                }
            )
        }
    }

    fun skipUpdate(manifest: NexaOtaManifest) {
        if (manifest.mandatory) return
        NexaPrefs.otaSkippedVersionCode = manifest.versionCode
        _state.value = OtaState(
            stage = OtaStage.UP_TO_DATE,
            progress = 100,
            message = "Update v${manifest.latestVersionName} postponed.",
            manifest = manifest
        )
    }

    fun doSigningCertificatesMatch(installedCerts: Set<String>, archiveCerts: Set<String>): Boolean {
        if (installedCerts.isEmpty() || archiveCerts.isEmpty()) return false
        return installedCerts.intersect(archiveCerts).isNotEmpty()
    }

    fun verifyApkIdentityAndSignature(context: Context, apkFile: File, currentVersionCode: Int): Boolean {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
        } ?: return false

        if (archiveInfo.packageName != context.packageName) return false
        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }
        if (archiveVersionCode <= currentVersionCode.toLong()) return false

        val installedCerts = extractCertSha256Set(getInstalledPackageInfo(pm, context.packageName, flags))
        val archiveCerts = extractCertSha256Set(archiveInfo)
        return doSigningCertificatesMatch(installedCerts, archiveCerts)
    }

    private fun getInstalledPackageInfo(pm: PackageManager, pkg: String, flags: Int): PackageInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, flags)
        }
    }.getOrNull()

    private fun extractCertSha256Set(info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    fun launchInstaller(context: Context, verifiedApk: File): String {
        if (!verifiedApk.isFile) return "Verified APK file is missing."
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            return "Allow 'Install unknown apps' for NEXA ONE in Settings, then tap Install again."
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", verifiedApk)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(installIntent)
        return "Android package installer opened."
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
