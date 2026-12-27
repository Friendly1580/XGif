package com.example.xgif

import android.app.AlertDialog
import android.content.Intent
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

@Suppress("DEPRECATION")
class AppUpdates(private val activity: ComponentActivity) {
    private val rootUrl = "https://github.com/Friendly1580/XGif/releases/"
    private val prefs = activity.getSharedPreferences("app_updates", 0)
    private val progress = ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal).apply {
        visibility = android.view.View.GONE
        max = 100
    }
    private val status = TextView(activity)
    private val manual = Button(activity)
    private val action = Button(activity)
    private val pm = activity.packageManager
    private val installed = pm.getPackageInfo(activity.packageName, PackageManager.GET_SIGNATURES)
    private val directory = File(activity.cacheDir, "updates")
    private val production = activity.packageName == "com.example.xgif"
    private val details = Button(activity).apply { visibility = android.view.View.GONE }
    private data class Release(val code: Int, val name: String, val hash: String, val size: Long,
                               val notes: String) {
        val content get() = notes.ifBlank { "此版本未提供更新內容，或暫時無法載入。" }
    }

    // Older update.json manifests have no notes. Fetch only the matching public tag,
    // independently of the authenticated APK identity and without following redirects.
    private fun fetchNotes(version: String): String {
        val endpoint = "https://api.github.com/repos/Friendly1580/XGif/releases/tags/v$version"
        val c = URL(endpoint).openConnection() as HttpsURLConnection
        return try {
            c.connectTimeout = 3500
            c.readTimeout = 4000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent","XGif-Android")
            if (c.responseCode != 200) return ""
            val json = c.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(131072)
                var n = 0
                while (n < buffer.size) {
                    val count = reader.read(buffer,n,buffer.size-n)
                    if (count < 0) break
                    n += count
                }
                if (n == buffer.size) return ""
                JSONObject(String(buffer,0,n))
            }
            ReleaseNotes.forTag(version,json.optString("tag_name"),json.opt("body") as? String ?: "")
        } finally { c.disconnect() }
    }

    private fun showNotes(title: String, content: String) {
        AlertDialog.Builder(activity).setTitle(title).setMessage(content)
            .setPositiveButton("知道了",null).show()
    }
    private var pending: Release? = null

    // Keep "Later" across rotations, but allow a new prompt on the next launch.
    class PromptState : ViewModel() {
        var deferredCode: Int? = null
    }
    private val promptState = ViewModelProvider(activity)[PromptState::class.java]

    private fun promptWhenVisible(release: Release) {
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            private var dialog: AlertDialog? = null

            override fun onResume(owner: LifecycleOwner) {
                if (dialog != null) return
                if (activity.isFinishing || activity.isDestroyed || pending !== release ||
                    !prefs.getBoolean("auto", true) || promptState.deferredCode == release.code) {
                    owner.lifecycle.removeObserver(this)
                    return
                }
                dialog = AlertDialog.Builder(activity)
                    .setTitle("發現新版 XGIF v${release.name}")
                    .setMessage("目前版本：v${installed.versionName}\n下載大小：約 ${(release.size + 1048575) / 1048576} MB\n\n更新內容\n${release.content}\n\n要現在下載並安裝嗎？")
                    .setPositiveButton("立即更新") { _, _ ->
                        if (pending === release && action.isEnabled) install(release)
                    }
                    .setNegativeButton("稍後再說") { _, _ -> promptState.deferredCode = release.code }
                    .setOnCancelListener { promptState.deferredCode = release.code }
                    .setOnDismissListener { owner.lifecycle.removeObserver(this) }
                    .show()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                dialog?.dismiss()
                dialog = null
            }
        })
    }

    fun attach(root: LinearLayout) {
        val auto = CheckBox(activity).apply {
            text = "啟動時自動檢查 App 更新"
            isChecked = prefs.getBoolean("auto", true)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("auto", checked).apply()
                if (checked && manual.isEnabled && pending == null) checkLatest(automatic = true)
            }
        }
        val row = LinearLayout(activity).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(TextView(activity).apply {
                text = "XGIF v" + installed.versionName
                textSize = 16f
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(manual)
        }
        manual.text = "手動檢查更新"
        manual.setOnClickListener { checkLatest() }
        action.text = "下載並安裝新版"
        action.setOnClickListener { pending?.let { install(it) } }
        action.visibility = android.view.View.GONE
        status.accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        status.visibility = android.view.View.GONE
        root.addView(row)
        if (!production) {
            root.addView(Button(activity).apply {
                text = "查看本輪更新內容"
                setOnClickListener { showNotes("XGIF 測試版 v${installed.versionName}", ReleaseNotes.roundFive) }
            },-1,-2)
            manual.text = "查閱正式版"
        } else root.addView(auto)
        root.addView(status)
        root.addView(progress,-1,-2)
        root.addView(action)
        root.addView(details,-1,-2)
        if (production && auto.isChecked) checkLatest(automatic = true)
    }

    private fun checkLatest(automatic: Boolean = false) {
        if (!manual.isEnabled) return
        manual.isEnabled = false
        pending = null
        details.visibility = android.view.View.GONE
        action.visibility = android.view.View.GONE
        status.visibility = android.view.View.VISIBLE
        status.text = "正在檢查 XGIF 更新…"
        activity.lifecycleScope.launch {
            try {
                val release = withContext(Dispatchers.IO) {
                    readUrl(rootUrl + "latest/download/update.json") { connection ->
                        val raw = connection.inputStream.bufferedReader().use { reader ->
                            val buffer = CharArray(16384)
                            var length = 0
                            while (length < buffer.size) {
                                val count = reader.read(buffer, length, buffer.size - length)
                                if (count < 0) break
                                length += count
                            }
                            require(length < buffer.size)
                            String(buffer, 0, length)
                        }
                        val json = JSONObject(raw)
                        Release(json.getInt("versionCode"), json.getString("versionName"),
                            json.getString("sha256"), json.getLong("size"),
                            ReleaseNotes.clean(json.opt("notes") as? String ?: "")).also {
                            require(it.name.matches(Regex("[0-9]+([.][0-9]+){1,3}")))
                            require(it.hash.matches(Regex("[a-f0-9]{64}")) && it.size in 1L..536870912L)
                        }
                    }
                }
                if (!automatic || release.code > installed.versionCode) {
                    val notes = if (release.notes.isNotBlank()) release.notes else {
                        try {
                            withContext(Dispatchers.IO) { fetchNotes(release.name) }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { "" }
                    }
                    details.text = "查看正式版 v${release.name} 更新內容"
                    details.setOnClickListener {
                        showNotes("XGIF v${release.name}",notes.ifBlank { release.content })
                    }
                    details.visibility = android.view.View.VISIBLE
                    if (!production) {
                        status.text = "最新正式版：v${release.name}。此測試版獨立安裝。"
                        return@launch
                    }
                    if (ReleaseNotes.allowInstall(activity.packageName,installed.versionCode,release.code)) {
                        val next = release.copy(notes=notes)
                        pending = next
                        status.text = "發現新版 XGIF " + release.name + "（" + ((release.size + 1048575) / 1048576) + " MB）"
                        action.visibility = android.view.View.VISIBLE
                        if (automatic) promptWhenVisible(next)
                        return@launch
                    }
                }
                status.text = "XGIF " + installed.versionName + " 已是最新版本"
                withContext(Dispatchers.IO) { directory.listFiles()?.filter { it.name.endsWith(".apk") }?.forEach { it.delete() } }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status.text = "暫時無法檢查 App 更新，可繼續使用。" }
            finally { manual.isEnabled = true }
        }
    }

    private fun install(release: Release) {
        if (!ReleaseNotes.allowInstall(activity.packageName,installed.versionCode,release.code)) return
        (status.parent as? android.view.View)?.visibility = android.view.View.VISIBLE
        status.post { status.requestRectangleOnScreen(android.graphics.Rect(0,0,status.width,status.height + 160)) }
        if (!pm.canRequestPackageInstalls()) {
            status.text = "請允許 XGIF 安裝應用程式，返回後再按一次更新。"
            runCatching {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.packageName)))
            }.onFailure { status.text = "請在系統設定內允許 XGIF 安裝未知應用程式。" }
            return
        }
        manual.isEnabled = false
        action.isEnabled = false
        status.text = "正在下載 XGIF ${release.name} · 0%"
        progress.progress = 0
        progress.visibility = android.view.View.VISIBLE
        activity.lifecycleScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    directory.mkdirs()
                    val temp = File.createTempFile("install-", ".part", directory)
                    try {
                        val digest = MessageDigest.getInstance("SHA-256")
                        readUrl(rootUrl + "download/v" + release.name + "/XGif-" + release.name + ".apk") { c ->
                            c.inputStream.use { input ->
                                temp.outputStream().buffered().use { out ->
                                    val buffer = ByteArray(65536)
                                    var count = 0L
                                    var previous = -1
                                    while (true) {
                                        ensureActive()
                                        val n = input.read(buffer)
                                        if (n < 0) break
                                        count += n
                                        check(count <= release.size)
                                        digest.update(buffer, 0, n)
                                        out.write(buffer, 0, n)
                                        val pct = (count*100/release.size).toInt()
                                        if (pct != previous) {
                                            previous = pct
                                            val downloaded = count
                                            activity.runOnUiThread {
                                                if (!activity.isDestroyed && !manual.isEnabled) {
                                                    progress.progress = pct
                                                    status.text = if (pct == 100) "下載完成 100% · 正在驗證 APK 簽署…"
                                                        else "正在下載 XGIF ${release.name} · $pct%\n" + "%.1f / %.1f MB".format(downloaded/1048576.0,release.size/1048576.0)
                                                }
                                            }
                                        }
                                    }
                                    check(count == release.size)
                                }
                            }
                        }
                        check(digest.digest().joinToString("") { "%02x".format(it) } == release.hash)
                        val file = File(directory, release.hash + ".apk")
                        check(temp.renameTo(file))
                        val candidate = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
                        val current = installed.signatures.orEmpty()
                        if (candidate == null || candidate.packageName != installed.packageName ||
                            candidate.versionCode != release.code || candidate.versionName != release.name ||
                            current.isEmpty() || current.toSet() != candidate.signatures.orEmpty().toSet()) {
                            file.delete()
                            error("APK signature or identity mismatch")
                        }
                        file
                    } finally { temp.delete() }
                }
                val uri = FileProvider.getUriForFile(activity, activity.packageName + ".updates", apk)
                activity.startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                status.text = "請在 Android 安裝畫面確認更新。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                status.text = "下載、簽名驗證或安裝失敗。請檢查網絡、空間及版本來源。"
                pending = null
                action.visibility = android.view.View.GONE
            } finally { progress.visibility = android.view.View.GONE; action.isEnabled = true; manual.isEnabled = true }
        }
    }

    private fun <T> readUrl(address: String, read: (HttpsURLConnection) -> T): T {
        var url = URL(address)
        repeat(6) {
            require(url.protocol == "https" && (url.host == "github.com" || url.host.endsWith(".githubusercontent.com")))
            val c = url.openConnection() as HttpsURLConnection
            try {
                c.connectTimeout = 10000
                c.readTimeout = 30000
                c.instanceFollowRedirects = false
                c.useCaches = false
                c.setRequestProperty("User-Agent", "XGif-Android")
                when (c.responseCode) {
                    200 -> return read(c)
                    301, 302, 303, 307, 308 -> url = URL(url, requireNotNull(c.getHeaderField("Location")))
                    else -> error("HTTP " + c.responseCode)
                }
            } finally { c.disconnect() }
        }
        error("Too many redirects")
    }
}
