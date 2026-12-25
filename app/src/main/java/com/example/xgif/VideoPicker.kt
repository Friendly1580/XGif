package com.example.xgif

import android.net.Uri
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.util.UUID

class VideoPicker(
    private val a: ComponentActivity, private val root: LinearLayout,
    private val url: EditText, private val index: Spinner,
    private val start: EditText, private val end: EditText
) {
    private val info = TextView(a)
    private val quality = Spinner(a)
    private val player = VideoView(a)
    private val preview = Button(a)
    private val range = TextView(a)
    private val left = SeekBar(a)
    private val right = SeekBar(a)
    private var options = emptyList<Quality>()
    private var job: Job? = null
    private var pid: String? = null
    private var playing: Job? = null
    private var key = ""
    private var syncing = false
    private var length = 0
    private var ready = false
    val selected get() = options.getOrNull(quality.selectedItemPosition - 1)

    init {
        root.addView(info)
        root.addView(Button(a).apply { text = "重新偵測影片"; setOnClickListener { detect(true) } })
        root.addView(quality)
        root.addView(player, -1, (210*a.resources.displayMetrics.density).toInt())
        root.addView(preview)
        root.addView(range)
        for ((bar, name) in listOf(left to "起點", right to "終點")) {
            root.addView(TextView(a).apply { text = name })
            root.addView(bar)
            bar.contentDescription = name
            bar.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(s: SeekBar) { pause() }
                override fun onProgressChanged(s: SeekBar, value: Int, user: Boolean) {
                    if (!user || syncing || length <= 0) return
                    val low = if (s === left) value.coerceAtMost(length - 1) else left.progress.coerceAtMost((value-1).coerceAtLeast(0))
                    val high = if (s === right) value.coerceAtLeast(1) else right.progress.coerceAtLeast(low+1)
                    setTimes(low,high)
                }
                override fun onStopTrackingTouch(s: SeekBar) {
                    if (ready) player.seekTo(s.progress.coerceAtMost((length-1).coerceAtLeast(0)))
                }
            })
        }
        preview.setOnClickListener { play() }
        quality.onItemSelectedListener = listener { stop() }
        index.onItemSelectedListener = listener { detect() }
        url.doAfterTextChanged { detect() }
        start.doAfterTextChanged { syncFields() }
        end.doAfterTextChanged { syncFields() }
        a.lifecycle.addObserver(object: androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) { stop() }
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) { cancelProbe() }
        })
        detect()
    }

    private fun listener(fn: () -> Unit) = object: AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) = fn()
        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    private fun cancelProbe() {
        job?.cancel()
        pid?.let { id -> CoroutineScope(Dispatchers.IO).launch {
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        } }
        pid = null
    }

    private fun detect(force: Boolean = false) {
        val link = runCatching { SharedVideo.normalize(url.text.toString()) }.getOrNull()
        val n = index.selectedItemPosition.coerceAtLeast(0)+1
        val newKey = "$link#$n"
        if (!force && key == newKey) return
        val reset = key.isNotEmpty() && key != newKey
        key = newKey
        cancelProbe()
        stop()
        length = 0
        if (reset) setTimes(0,10000)
        syncFields()
        options = emptyList()
        quality.visibility = View.GONE
        preview.visibility = View.GONE
        info.text = if (link == null) "請貼上公開影片分享連結" else "正在偵測影片及可下載畫質…"
        if (link == null) return
        job = a.lifecycleScope.launch {
            delay(650)
            val id = UUID.randomUUID().toString()
            pid = id
            try {
                val data = withContext(Dispatchers.IO) {
                    engineLock.withLock { probe(a.applicationContext, link, n, id) }
                }
                length = data.duration
                options = data.options
                quality.adapter = ArrayAdapter(a, android.R.layout.simple_spinner_dropdown_item,
                    listOf("自動選擇畫質") + options.map { it.label })
                quality.visibility = View.VISIBLE
                preview.visibility = if (options.any { it.preview != null }) View.VISIBLE else View.GONE
                val duration = if (length > 0) clock(length) else "長度未知"
                info.text = data.title + "\n" + duration + " · " +
                    (if (options.isEmpty()) "僅自動畫質" else "可選 ${options.size} 種畫質") +
                    (if (preview.visibility != View.VISIBLE) "\n無可串流預覽來源，可手動選取時間。" else "")
                if (length > 0 && (read(end) > length || read(start) >= length))
                    setTimes(read(start).takeIf { it in 0 until length } ?: 0,length)
                syncFields()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                info.text = "偵測失敗。請確認連結、網絡及公開權限，或更新擷取引擎後重試。仍可用自動畫質下載。"
            } finally { if (pid == id) pid = null }
        }
    }

    private fun clock(ms: Int) = "%02d:%02d.%03d".format(java.util.Locale.US,ms/60000,ms/1000%60,ms%1000)
    private fun read(field: EditText) = field.text.toString().toBigDecimalOrNull()
        ?.takeIf { it >= java.math.BigDecimal.ZERO && it <= java.math.BigDecimal(86400) }
        ?.movePointRight(3)?.toInt() ?: -1

    fun times(): Pair<Int,Int> {
        val lo = read(start)
        val hi = read(end)
        require(lo >= 0 && hi > lo && (length == 0 || hi <= length)) { "請確認起點早於終點，且在影片長度內。" }
        return lo to hi
    }

    private fun setTimes(lo: Int, hi: Int) {
        syncing = true
        start.setText(SharedVideo.time(lo))
        end.setText(SharedVideo.time(hi))
        syncing = false
        syncFields()
    }

    private fun syncFields() {
        if (syncing) return
        pause()
        left.isEnabled = length > 0
        right.isEnabled = length > 0
        left.max = length
        right.max = length
        left.progress = read(start)
        right.progress = read(end)
        range.text = runCatching {
            val (lo,hi) = times()
            clock(lo) + " → " + clock(hi) + "  ·  " + SharedVideo.time(hi-lo) + " 秒"
        }.getOrElse { "請調整起點及終點" }
    }

    private fun pause() {
        playing?.cancel()
        playing = null
        if (ready) player.pause()
        preview.text = "預覽所選片段"
    }

    private fun stop() {
        pause()
        ready = false
        player.stopPlayback()
        player.visibility = View.GONE
        preview.isEnabled = true
    }

    private fun play() {
        if (playing != null) { pause(); return }
        val (lo,hi) = runCatching { times() }.getOrElse { return }
        fun beginPlayback() {
            player.seekTo(lo)
            player.start()
            preview.text = "暫停預覽"
            playing = a.lifecycleScope.launch {
                delay(100)
                while (player.currentPosition < hi) delay(40)
                pause()
            }
        }
        if (ready) { beginPlayback(); return }
        val source = selected?.takeIf { it.preview != null } ?:
            options.lastOrNull { it.preview != null && !it.silent } ?: options.last { it.preview != null }
        preview.isEnabled = false
        preview.text = "正在載入預覽…"
        player.visibility = View.VISIBLE
        player.setOnErrorListener { _,_,_ ->
            stop()
            preview.text = "預覽失敗，點此重試"
            true
        }
        player.setOnCompletionListener { pause() }
        player.setOnPreparedListener {
            ready = true
            preview.isEnabled = true
            if (length == 0 && player.duration > 0) {
                length = player.duration
                syncFields()
            }
            if (runCatching { times() }.getOrNull() == (lo to hi)) beginPlayback() else pause()
        }
        runCatching { player.setVideoURI(Uri.parse(source.preview!!), source.headers) }
            .onFailure { stop(); preview.text = "預覽失敗，點此重試" }
    }
}
