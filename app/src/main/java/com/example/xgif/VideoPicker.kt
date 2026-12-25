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
    private val strip = Filmstrip(a)
    private val still = ImageView(a).apply { setBackgroundColor(0xff111b29.toInt()); scaleType = ImageView.ScaleType.FIT_CENTER }
    private val hint = TextView(a)
    private val frames = Frames(a,strip,still,hint)
    val crop = CropPanel(a)
    private val stage = FrameLayout(a)
    private val editor = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    fun mode(full: Boolean) { stop(); editor.visibility = if (full) View.GONE else View.VISIBLE }
    fun busy(value: Boolean) { crop.isEnabled = !value; strip.isEnabled = !value; quality.isEnabled = !value }
    private var cache: PreviewCache? = null
    private var caching: Job? = null
    private var local: java.io.File? = null
    private var sourceLink: String? = null
    private var sourceIndex = 1
    private var tried = false
    private val cacheAction = Button(a)

    private var audio: Quality? = null
    private var localMode = false
    private var localSound = false
    private var manualStream = false
    private val origin = TextView(a)
    private val meter = ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal).apply { visibility = View.GONE }
    private val position = TextView(a)
    private val seek = SeekBar(a).apply { contentDescription = "片段播放位置" }
    private var dragging = false
    private var resume = false
    private var cursor = 0
    private var picture: java.io.File? = null
    private var streams = emptyList<Quality>()
    private val rejected = mutableSetOf<String>()
    private fun stream() = PreviewSource.choose(selected,streams.filterNot { it.id in rejected })
        ?: PreviewSource.choose(selected,streams)
    private fun showSource() {
        val online = stream()
        preview.visibility = if (localMode || online != null) View.VISIBLE else View.GONE
        origin.text = when {
            localMode && !localSound -> "本機預覽 · 未取得音軌"
            localMode -> "本機預覽 · 含音訊"
            online == null -> "此影片未提供直接串流"
            online.silent && !manualStream && !tried -> "此串流無聲，按預覽將嘗試取得音軌"
            online.silent -> "串流預覽 · 無音軌"
            online.id != selected?.id -> "串流預覽 · ${online.height}p（匯出畫質不變）"
            else -> "串流預覽"
        }
        cacheAction.visibility = if (localMode && online == null) View.GONE else View.VISIBLE
        cacheAction.text = when {
            localMode -> "切換至串流預覽"
            local != null -> "切換至本機預覽"
            else -> "使用本機預覽"
        }
    }

    private fun showPosition(ms: Int) {
        val bounds = runCatching { times() }.getOrNull()
        seek.visibility = if (bounds == null || length <= 0) View.GONE else View.VISIBLE
        position.text = ""
        if (bounds == null || length <= 0) return
        val (lo,hi) = bounds
        cursor = ms.coerceIn(lo,hi)
        seek.max = hi-lo
        if (!dragging) seek.progress = cursor-lo
        position.text = clock(cursor-lo) + " / " + clock(hi-lo) + "  ·  原片 " + clock(cursor)
    }

    private fun attachSeek() {
        editor.addView(position)
        editor.addView(seek)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {
                dragging = true
                resume = playing != null
                pause()
            }
            override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                if (!user) return
                showPosition(read(start)+value)
                if (ready) {
                    player.seekTo(cursor)
                } else frames.seek(cursor)
            }
            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                if (resume && cursor < read(end)) play()
            }
        })
    }

    private fun clearCache() {
        caching?.cancel()
        caching = null
        cache?.close()
        cache = null
        local = null
        picture = null
        localMode = false
        manualStream = false
        meter.visibility = View.GONE
        origin.text = ""
        tried = false
        cacheAction.visibility = View.GONE
    }

    private fun fallback() {
        if (manualStream) { origin.text = "串流無法預覽，請切換至本機預覽"; return }
        if (tried) {
            if (picture != null || local != null) hint.text = "此預覽檔無法解碼，請重新偵測或用秒數剪輯。"
            return
        }
        if (editor.visibility == View.VISIBLE) downloadPreview()
    }

    private fun downloadPreview(autoplay: Boolean = false) {
        val link = sourceLink ?: return
        if (caching?.isActive == true) return
        tried = true
        stop()
        frames.reset()
        cache?.close()
        val session = PreviewCache(a.applicationContext)
        cache = session
        local = null
        preview.visibility = View.GONE
        cacheAction.visibility = View.VISIBLE
        cacheAction.text = "取消快取"
        meter.visibility = View.VISIBLE
        meter.isIndeterminate = true
        origin.text = "正在準備低畫質預覽…"
        if (BiliPreview.candidates(options).isNotEmpty()) thumbnails()
        val requestedRange = runCatching { times() }.getOrNull()
        val n = sourceIndex
        caching = a.lifecycleScope.launch {
            try {
                val file = session.fetch(link,n,options,audio,{ early ->
                    if (cache === session) {
                        picture = early
                        thumbnails()
                    }
                }) { value ->
                    hint.post {
                        if (cache === session && local == null) {
                            meter.isIndeterminate = value < 0
                            if (value >= 0) meter.progress = value
                            origin.text = if (value < 0) "正在合併音軌…" else "正在快取預覽：$value%"
                        }
                    }
                }
                ensureActive()
                if (cache !== session) return@launch
                localSound = withContext(Dispatchers.IO) { runCatching { PreviewAudio.hasAudio(file) }.getOrDefault(false) }
                local = file
                localMode = true
                manualStream = false
                meter.visibility = View.GONE
                showSource()
                if (picture == null) thumbnails()
                if (length == 0) hint.text = "預覽已快取，請按預覽讀取長度。"
                if (autoplay && editor.visibility == View.VISIBLE &&
                    a.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) &&
                    requestedRange != null && runCatching { times() }.getOrNull() == requestedRange) play()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (cache === session) {
                    cache = null
                    session.close()
                    meter.visibility = View.GONE
                    showSource()
                    cacheAction.text = "重試本機預覽"
                    hint.text = if (e.message?.startsWith("預覽") == true) e.message
                        else "快取失敗，請檢查網絡或更新擷取引擎。仍可用秒數剪輯。"
                }
            }
        }
    }

    private fun thumbnails() {
        val src = streams.minByOrNull { it.height }
        stage.visibility = if (src != null || local != null || picture != null) View.VISIBLE else View.GONE
        frames.load(src,length,read(start),picture ?: local) { if (caching?.isActive != true) fallback() }
    }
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
        val line = LinearLayout(a).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        line.addView(info,LinearLayout.LayoutParams(0,-2,1f))
        line.addView(Button(a).apply { text = "重新偵測"; setOnClickListener { detect(true) } })
        root.addView(line)
        root.addView(quality)
        root.addView(editor)
        stage.setBackgroundColor(0xff111b29.toInt())
        stage.addView(player,FrameLayout.LayoutParams(-1,-1,android.view.Gravity.CENTER))
        stage.addView(still,-1,-1)
        stage.addView(crop,-1,-1)
        still.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            private var last: android.graphics.drawable.Drawable? = null
            override fun onPreDraw(): Boolean {
                val drawable = still.drawable
                if (drawable != null && still.isShown && drawable !== last) {
                    crop.source(drawable.intrinsicWidth,drawable.intrinsicHeight)
                    last = drawable
                }
                return true
            }
        })
        stage.visibility = View.GONE
        editor.addView(stage,-1,(188*a.resources.displayMetrics.density).toInt())
        crop.attach(editor)
        attachSeek()
        editor.addView(range)
        editor.addView(strip,-1,(64*a.resources.displayMetrics.density).toInt())
        editor.addView(hint)
        editor.addView(origin)
        editor.addView(meter)
        editor.addView(preview)
        editor.addView(cacheAction)
        cacheAction.setOnClickListener {
            if (caching?.isActive == true) {
                frames.reset()
                clearCache()
                tried = true
                manualStream = true
                showSource()
                thumbnails()
                hint.text = "已取消快取。"
                cacheAction.visibility = View.VISIBLE
                cacheAction.text = "重試本機預覽"
            } else if (local != null) {
                stop()
                localMode = !localMode
                manualStream = !localMode
                showSource()
                frames.seek(cursor)
            } else downloadPreview()
        }
        strip.onCut = { lo,hi,t ->
            if (player.visibility == View.VISIBLE) stop()
            setTimes(lo,hi)
            frames.seek(t)
        }
        preview.setOnClickListener { play() }
        quality.onItemSelectedListener = listener { stop(); if (options.isNotEmpty() && caching?.isActive != true) showSource() }
        index.onItemSelectedListener = listener { detect() }
        url.doAfterTextChanged { detect() }
        start.doAfterTextChanged { syncFields() }
        end.doAfterTextChanged { syncFields() }
        a.lifecycle.addObserver(object: androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) { stop() }
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) { frames.reset(); clearCache(); cancelProbe() }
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
        clearCache()
        sourceLink = link
        sourceIndex = n
        frames.reset()
        stage.visibility = View.GONE
        length = 0
        if (reset) { crop.reset(); setTimes(0,10000) }
        syncFields()
        streams = emptyList()
        rejected.clear()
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
                streams = data.streams
                options = data.options
                audio = data.audio
                quality.adapter = ArrayAdapter(a, android.R.layout.simple_spinner_dropdown_item,
                    listOf("自動選擇畫質") + options.map { it.label })
                quality.visibility = View.VISIBLE
                preview.visibility = if (streams.isNotEmpty()) View.VISIBLE else View.GONE
                val duration = if (length > 0) clock(length) else "長度未知"
                info.text = data.title + "\n" + duration + " · " +
                    (if (options.isEmpty()) "僅自動畫質" else "可選 ${options.size} 種畫質") +
                    (if (preview.visibility != View.VISIBLE) "\n無可串流預覽來源，可手動選取時間。" else "")
                if (length > 0 && (read(end) > length || read(start) >= length))
                    setTimes(read(start).takeIf { it in 0 until length } ?: 0,length)
                syncFields()
                showSource()
                cacheAction.visibility = View.VISIBLE
                if (BiliPreview.candidates(options).isNotEmpty() && editor.visibility == View.VISIBLE) {
                    downloadPreview()
                } else {
                    thumbnails()
                    if (preview.visibility == View.GONE) fallback()
                }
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
        showPosition(read(start))
        strip.bind(length,read(start),read(end))
        strip.visibility = if (length > 0) View.VISIBLE else View.GONE
        range.text = runCatching {
            val (lo,hi) = times()
            clock(lo) + " → " + clock(hi) + "  ·  " + SharedVideo.time(hi-lo) + " 秒"
        }.getOrElse { "請調整起點及終點" }
    }

    private fun pause() {
        playing?.cancel()
        playing = null
        if (ready) player.pause()
        preview.text = if (cursor > read(start) && cursor < read(end)) "繼續預覽" else "預覽所選片段"
    }

    private fun stop() {
        pause()
        ready = false
        player.stopPlayback()
        player.visibility = View.GONE
        still.visibility = View.VISIBLE
        preview.isEnabled = true
    }

    private fun play() {
        if (playing != null) { pause(); return }
        val (lo,hi) = runCatching { times() }.getOrElse { return }
        fun beginPlayback() {
            val from = if (cursor in lo until hi) cursor else lo
            showPosition(from)
            player.seekTo(from)
            player.start()
            preview.text = "暫停預覽"
            playing = a.lifecycleScope.launch {
                delay(100)
                while (player.currentPosition < hi) { showPosition(player.currentPosition); delay(45) }
                showPosition(hi)
                pause()
            }
        }
        if (ready) { beginPlayback(); return }
        val source = stream()
        if (!localMode && !manualStream && !tried && source?.silent == true) {
            downloadPreview(autoplay = true)
            return
        }
        fun retryStream(): Boolean {
            if (localMode || manualStream || source == null || !rejected.add(source.id)) return false
            val another = streams.any { !it.silent && it.id !in rejected }
            if (!another && tried) return false
            stop()
            showSource()
            if (another) play() else downloadPreview(autoplay = true)
            return true
        }
        preview.isEnabled = false
        preview.text = "正在載入預覽…"
        still.visibility = View.GONE
        player.visibility = View.VISIBLE
        player.setOnErrorListener { _,_,_ ->
            if (retryStream()) return@setOnErrorListener true
            stop()
            preview.text = "預覽失敗，點此重試"
            fallback()
            true
        }
        player.setOnCompletionListener { showPosition(hi); pause() }
        player.setOnPreparedListener { media ->
            val hasAudio = runCatching {
                media.trackInfo.any { it.trackType == android.media.MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO }
            }.getOrNull()
            if (hasAudio == false && retryStream()) return@setOnPreparedListener
            if (hasAudio != null) {
                val kind = if (localMode) "本機預覽" else "串流預覽 · ${source?.height}p"
                origin.text = kind + if (hasAudio) " · 含音訊" else " · 未取得音軌"
            }
            crop.source(media.videoWidth,media.videoHeight)
            ready = true
            preview.isEnabled = true
            if (length == 0 && player.duration > 0) {
                length = player.duration
                thumbnails()
                syncFields()
            }
            if (runCatching { times() }.getOrNull() == (lo to hi)) beginPlayback() else pause()
        }
        runCatching {
            val file = local.takeIf { localMode }
            if (file != null) player.setVideoPath(file.absolutePath)
            else requireNotNull(source).let { player.setVideoURI(Uri.parse(it.preview!!), it.headers) }
        }
            .onFailure { if (!retryStream()) { stop(); preview.text = "預覽失敗，點此重試"; fallback() } }
    }
}
