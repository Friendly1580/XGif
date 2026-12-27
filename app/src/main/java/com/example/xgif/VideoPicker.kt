package com.example.xgif

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import android.net.Uri
import java.io.File
import android.view.TextureView
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.core.widget.doAfterTextChanged
import androidx.core.widget.doBeforeTextChanged
import androidx.lifecycle.lifecycleScope
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.util.UUID

@androidx.media3.common.util.UnstableApi
class VideoPicker(
    private val a: ComponentActivity, private val root: LinearLayout,
    private val url: EditText, private val index: Spinner,
    private val start: EditText, private val end: EditText
) {
    private val info = TextView(a)
    private val quality = Spinner(a)
    private val player = TextureView(a)
    private var engine: ExoPlayer? = null
    private val preview = Button(a)
    private val range = TextView(a)
    private val strip = Filmstrip(a)
    private val still = ImageView(a).apply { setBackgroundColor(0xff111b29.toInt()); scaleType = ImageView.ScaleType.FIT_XY }
    private val hint = TextView(a)
    private val frames = Frames(a,strip,still,hint)
    val crop = CropPanel(a)
    private val stage = FrameLayout(a)
    private val editor = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    fun mode(full: Boolean) { stop(); editor.visibility = if (full) View.GONE else View.VISIBLE }
    fun busy(value: Boolean) { if(value) pause(); crop.enableEditing(!value); strip.isEnabled = !value; quality.isEnabled = !value }
    private var cache: PreviewCache? = null
    private var caching: Job? = null
    private var local: java.io.File? = null
    private var sourceLink: String? = null
    private var sourceIndex = 1
    private var tried = false
    private val pref=a.getSharedPreferences("preview",0)
    private val expand=Button(a).apply{text="全螢幕剪輯";visibility=View.GONE}
    private lateinit var focusEditor:FocusEditor
    private val level=SeekBar(a).apply{max=100;progress=pref.getInt("level",100);contentDescription="預覽音量"}
    private val mute=CheckBox(a).apply{text="靜音";isChecked=pref.getBoolean("mute",false)}
    private val volumeText=TextView(a)
    private val buffered=TextView(a).apply{textSize=12f;visibility=View.GONE}
    private fun volume(){
        val value=PreviewPlan.volume(level.progress,mute.isChecked)
        engine?.volume=value
        volumeText.text="音量 "+level.progress+"%"
    }
    private fun controls(){
        val row=LinearLayout(a).apply{gravity=android.view.Gravity.CENTER_VERTICAL}
        row.addView(volumeText)
        row.addView(level,LinearLayout.LayoutParams(0,-2,1f))
        row.addView(mute)
        editor.addView(row)
        editor.addView(expand)
        focusEditor=FocusEditor(a,editor,stage,expand)
        volume()
        level.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onStartTrackingTouch(bar:SeekBar){}
            override fun onProgressChanged(bar:SeekBar,n:Int,user:Boolean){
                if(user && n>0)mute.isChecked=false
                volume()
            }
            override fun onStopTrackingTouch(bar:SeekBar){pref.edit().putInt("level",bar.progress).apply()}
        })
        mute.setOnCheckedChangeListener{_,checked->
            volume();pref.edit().putBoolean("mute",checked).apply()
        }
    }
    private var bufferTask:Job?=null
    private fun trackBuffer(active:ExoPlayer,limit:Int){
        bufferTask?.cancel()
        bufferTask=a.lifecycleScope.launch{
            while(engine===active){
                val n=PreviewPlan.buffered(active.bufferedPosition,limit,localMode)
                seek.secondaryProgress=n
                buffered.visibility=View.VISIBLE
                buffered.text=if(localMode)"本機 · 片段已載入" else
                    (if(active.playbackState==Player.STATE_BUFFERING)"緩衝中" else "已緩衝")+
                        " 至 "+clock(n)+" · "+(100L*n/limit)+"%"
                delay(250)
            }
        }
    }
    private fun remember(local:Boolean){
        pref.edit().putString("source",if(local)"local" else "stream").apply()
    }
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
        strip.point(cursor,playing!=null || dragging)
        seek.max = hi-lo
        if (!dragging) seek.progress = cursor-lo
        position.text = clock(cursor-lo) + " / " + clock(hi-lo) + "  ·  原片 " + clock(cursor)
    }

    private fun attachSeek() {
        editor.addView(position)
        editor.addView(seek)
        seek.secondaryProgressTintList=android.content.res.ColorStateList.valueOf(0xff85d4c7.toInt())
        editor.addView(buffered)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {
                dragging = true
                resume = playing != null
                pause()
            }
            override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                if (!user) return
                showPosition(read(start)+value)
                val active = engine
                if (active == null) frames.seek(cursor.coerceAtMost(read(end)-1))
                else active.seekTo(value.coerceAtMost(bar.max - 1).toLong())
            }
            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                if (resume && cursor < read(end) && preview.isEnabled) play() else updateButton()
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
        if(imported!=null){
            hint.text="此影片無法預覽，仍可輸入時間剪輯。"
            return
        }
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
        picture=null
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
                            origin.text = if(value == -2)"連線中斷，正在重試…" else if (value < 0) "正在合併音軌…" else "正在快取預覽：$value%"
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
                    Diagnostics.log(a,"預覽快取",e)
                    cache = null
                    picture=null
                    session.close()
                    if(stream()!=null)thumbnails()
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
        expand.visibility=stage.visibility
        frames.load(src,length,if (length > 0) cursor.coerceAtMost(read(end)-1) else 0,picture ?: local) { if (caching?.isActive != true) fallback() }
    }
    private var options = emptyList<Quality>()
    private var job: Job? = null
    private var pid: String? = null
    private var playing: Job? = null
    private var key = ""
    private var syncing = false
    private var length = 0
    val selected get() = options.getOrNull(quality.selectedItemPosition - 1)

    private data class Edit(val lo:Int,val hi:Int,val crop:CropPanel.State)
    private val history=EditStack<Edit>()
    private var before:Edit?=null
    private var typing=false
    private var stepping:Job?=null
    private val loop=CheckBox(a).apply { text="循環" }
    private var rate=1f
    private val tools=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
    private fun state()=runCatching{val (l,h)=times();Edit(l,h,crop.snapshot())}.getOrNull()
    private fun finishEdit(){
        val old=before
        before=null;typing=false
        if(old!=null)state()?.let{history.record(old,it)}
    }
    private fun beginEdit(){
        stepping?.cancel()
        finishEdit()
        before=state()
    }
    private fun jump(redo:Boolean){
        stepping?.cancel()
        finishEdit()
        val saved=history.jump(state()?:return,redo)
        if(saved==null){note(if(redo)"沒有可重做的操作" else "沒有可復原的操作");return}
        crop.applyState(saved.crop)
        setTimes(saved.lo,saved.hi)
        strip.fit()
    }
    private fun note(msg:String)=Toast.makeText(a,msg,Toast.LENGTH_SHORT).show()
    private fun change(left:Boolean,t:Int){
        val now=state()?:return
        if(!strip.isEnabled || t !in 0..length || (if(left)t>=now.hi else t<=now.lo)){
            note("已到片段邊界");return
        }
        beginEdit()
        setTimes(if(left)t else now.lo,if(left)now.hi else t,t)
        strip.point(t,true)
        finishEdit()
    }
    private fun step(left:Boolean,forward:Boolean){
        val now=state()?:return
        val at=if(left)now.lo else now.hi
        pause()
        stepping?.cancel()
        stepping=a.lifecycleScope.launch {
            try{
                val t=frameStep(local ?: picture,stream(),at,forward,length)
                ensureActive()
                stepping=null
                if(t==null)note("已到影片邊界")
                else if(state()==now)change(left,t)
            }catch(e:CancellationException){throw e}
            catch(_:Exception){note("讀不到影格時間，請試用本機預覽")}
        }
    }
    private fun setupTools(){
        editor.addView(tools)
        fun row()=LinearLayout(a).also{tools.addView(it)}
        fun LinearLayout.add(v:View,weight:Float=1f){
            addView(v,LinearLayout.LayoutParams(0,-2,weight))
        }
        fun LinearLayout.key(label:String,fn:()->Unit){
            add(Button(a).apply{
                text=label;textSize=12f;minWidth=0;minimumWidth=0
                setPadding(0,0,0,0)
                setOnClickListener{if(strip.isEnabled)fn()}
            })
        }
        row().apply{
            key("全片"){strip.fit(true)}
            key("放大選段"){strip.fit()}
            key("復原"){jump(false)}
            key("重做"){jump(true)}
        }
        for(left in listOf(true,false)){
            val name=if(left)"起點" else "終點"
            row().apply{
                add(TextView(a).apply{text=name;textSize=13f},.55f)
                key("−1 幀"){step(left,false)}
                key("設於指針"){change(left,cursor)}
                key("+1 幀"){step(left,true)}
            }
        }
        val speeds=listOf(.25f,.5f,1f,1.5f,2f)
        row().apply{
            gravity=android.view.Gravity.CENTER_VERTICAL
            add(loop)
            add(TextView(a).apply{text="預覽速度"})
            add(Spinner(a).apply{
                adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,speeds.map{"$it×"})
                setSelection(2)
                onItemSelectedListener=listener{rate=speeds[selectedItemPosition.coerceIn(0,4)];engine?.setPlaybackSpeed(rate)}
            },1.35f)
        }
        loop.setOnCheckedChangeListener{_,v->engine?.repeatMode=if(v)Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF}
        tools.addView(TextView(a).apply {
            text="雙指縮放 · 拖刻度平移 · 拖框內移動整段\n點選段定位 · 時間可輸入秒數或 03:54.266"
            textSize=12f
        })
        strip.edit={if(it)beginEdit() else finishEdit()}
        strip.locate={t->
            stop();showPosition(t);frames.seek(t.coerceAtMost(read(end)-1));updateButton()
        }
        crop.beforeChange={beginEdit()}
        crop.afterChange={finishEdit()}
        for(field in listOf(start,end)){
            field.setOnFocusChangeListener{_,focused->if(!focused && typing)finishEdit()}
            field.doBeforeTextChanged{_,_,_,_->
                if(!syncing && !typing){beginEdit();typing=true}
            }
        }
    }

    private val rescan=Button(a).apply { text="重新偵測";setOnClickListener { detect(true) } }
    private var importTask:Job?=null
    private var importVersion=0L
    private var resettingUrl=false
    var imported:File?=null
        private set
    var importing=false
        private set
    var onImportChanged:()->Unit={}

    fun importVideo(uri:Uri)=startImport(uri,LocalVideo.newFile(a.cacheDir))
    fun restoreImport(file:File)=startImport(null,file)

    private fun startImport(uri:Uri?,dest:File) {
        val version=++importVersion
        importTask?.cancel()
        resetMedia(uri!=null)
        sourceLink=null
        sourceIndex=1
        key="import"
        resettingUrl=true
        try { if(url.text.isNotEmpty())url.setText("") } finally { resettingUrl=false }
        rescan.visibility=View.GONE
        (index.parent as? View)?.visibility=View.GONE
        imported=null
        importing=true
        info.text=if(uri!=null)"正在匯入手機影片…" else "正在重新載入手機影片…"
        onImportChanged()
        importTask=a.lifecycleScope.launch {
            var accepted=false
            try {
                val data=LocalVideo.read(a.applicationContext,uri,dest){ bytes,size ->
                    info.post {
                        if(version==importVersion && importing) {
                            val value=if(size>0)"${minOf(99L,bytes*100/size)}%" else "${bytes/1048576} MiB"
                            info.text="正在匯入手機影片 · $value"
                        }
                    }
                }
                ensureActive()
                if(version!=importVersion)return@launch
                imported=data.file
                local=data.file
                localMode=true
                localSound=data.sound
                tried=true
                length=data.ms
                info.text=data.title+"\n手機影片 · ${data.w} × ${data.h} · "+clock(data.ms)
                crop.resolution(data.w,data.h,false)
                crop.source(data.w,data.h)
                if(uri==null && runCatching { times() }.isSuccess)syncFields()
                else setTimes(0,minOf(10000,data.ms))
                showSource()
                thumbnails()
                accepted=true
            } catch(e:CancellationException){throw e}
            catch(e:Exception){
                ensureActive()
                if(version!=importVersion)return@launch
                Diagnostics.log(a,"手機影片匯入",e)
                imported=null
                resetMedia(true)
                key=""
                rescan.visibility=View.VISIBLE
                (index.parent as? View)?.visibility=View.VISIBLE
                info.text=when(e){
                    is LocalVideo.Problem->e.message
                    is SecurityException->"沒有權限讀取影片，請重新選擇檔案。"
                    else->"無法讀取影片，請確認檔案完整且手機支援此格式。"
                }
            } finally {
                if(version==importVersion){
                    importing=false
                    onImportChanged()
                }
                if(uri!=null && !accepted)withContext(NonCancellable+Dispatchers.IO){ dest.delete() }
            }
        }
    }
    private fun detachImport() {
        if(imported==null && !importing)return
        importVersion++
        importTask?.cancel()
        importTask=null
        imported=null
        importing=false
        rescan.visibility=View.VISIBLE
        (index.parent as? View)?.visibility=View.VISIBLE
        onImportChanged()
    }
    fun clearImport(){
        if(imported==null && !importing)return
        detachImport()
        detect(true)
    }
    fun clearPreviews(){
        val wasImported=imported!=null || importing
        detachImport()
        resetMedia(wasImported)
        sourceLink=null
        if(wasImported)key=""
        info.text=if(url.text.isBlank())"請匯入手機影片或貼上分享連結。" else "已清理預覽快取。按「重新偵測」載入影片。"
    }

    private fun resetMedia(reset:Boolean){
        cancelProbe()
        stop()
        frames.reset()
        clearCache()
        stage.visibility=View.GONE
        expand.visibility=View.GONE
        focusEditor.close()
        length=0
        if(reset){ crop.reset();setTimes(0,10000) }
        before=null;typing=false;history.clear();stepping?.cancel()
        syncFields()
        streams=emptyList()
        rejected.clear()
        options=emptyList()
        audio=null
        quality.visibility=View.GONE
        preview.visibility=View.GONE
    }

    init {
        val line = LinearLayout(a).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        line.addView(info,LinearLayout.LayoutParams(0,-2,1f))
        line.addView(rescan)
        root.addView(line)
        root.addView(quality)
        root.addView(editor)
        stage.setBackgroundColor(0xff111b29.toInt())
        stage.addView(player,FrameLayout.LayoutParams(-1,-1,android.view.Gravity.CENTER))
        stage.addView(still,-1,-1)
        stage.addView(crop,-1,-1)
        crop.bind(player,still)
        frames.onSize={w,h-> if(engine==null)crop.source(w,h) }
        stage.visibility = View.GONE
        editor.addView(stage,-1,(188*a.resources.displayMetrics.density).toInt())
        crop.attach(editor)
        attachSeek()
        editor.addView(preview)
        controls()
        editor.addView(range)
        editor.addView(strip,-1,(96*a.resources.displayMetrics.density).toInt())
        setupTools()
        editor.addView(hint)
        editor.addView(origin)
        editor.addView(meter)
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
                remember(localMode)
                showSource()
                frames.seek(cursor)
            } else { remember(true);downloadPreview() }
        }
        strip.onCut = { lo,hi,t ->
            setTimes(lo,hi,t)
        }
        preview.setOnClickListener { play() }
        quality.onItemSelectedListener = listener {
            if(imported!=null || importing)return@listener
            stop()
            setCropResolution()
            if (options.isNotEmpty() && caching?.isActive != true) showSource()
        }
        index.onItemSelectedListener = listener { if(imported==null && !importing)detect() }
        url.doAfterTextChanged { if(!resettingUrl){ detachImport();detect() } }
        start.doAfterTextChanged { syncFields() }
        end.doAfterTextChanged { syncFields(read(end)) }
        a.lifecycle.addObserver(object: androidx.lifecycle.DefaultLifecycleObserver {
            override fun onStop(owner: androidx.lifecycle.LifecycleOwner) { stepping?.cancel();stop() }
            override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) { importVersion++;importTask?.cancel();frames.reset(); clearCache(); cancelProbe() }
        })
        detect()
    }

    private fun listener(fn: () -> Unit) = object: AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) = fn()
        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    private fun setCropResolution() {
        val picked=selected
        val output=picked ?: options.firstOrNull { it.width>1 && it.height>1 }
        crop.resolution(output?.width ?: 0,output?.height ?: 0,picked==null)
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
        resetMedia(reset)
        sourceLink = link
        sourceIndex = n
        info.text = if (link == null) "請匯入手機影片或貼上公開分享連結" else "正在偵測影片及可下載畫質…"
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
                setCropResolution()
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
                val preference=pref.getString("source",null)
                manualStream=preference=="stream" && stream()!=null
                showSource()
                if (PreviewPlan.preferLocal(preference,BiliPreview.candidates(options).isNotEmpty(),stream()!=null) && editor.visibility == View.VISIBLE) {
                    downloadPreview()
                } else {
                    thumbnails()
                    if (preview.visibility == View.GONE) fallback()
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Diagnostics.log(a,"影片偵測",e)
                info.text = "偵測失敗。請確認連結、網絡及公開權限，或更新擷取引擎後重試。仍可用自動畫質下載。"
            } finally { if (pid == id) pid = null }
        }
    }

    private fun clock(ms: Int) = "%02d:%02d.%03d".format(java.util.Locale.US,ms/60000,ms/1000%60,ms%1000)
    private fun read(field: EditText) = Timeline.parse(field.text.toString())

    fun times(): Pair<Int,Int> {
        val lo = read(start)
        val hi = read(end)
        require(lo >= 0 && hi > lo && (length == 0 || hi <= length)) { "請確認起點早於終點，且在影片長度內。" }
        return lo to hi
    }

    private fun setTimes(lo: Int, hi: Int, at: Int = lo) {
        syncing = true
        start.setText(clock(lo))
        end.setText(clock(hi))
        syncing = false
        syncFields(at)
    }

    private fun syncFields(at: Int = read(start)) {
        if (syncing) return
        stop()
        showPosition(at)
        if (seek.visibility == View.VISIBLE) frames.seek(cursor.coerceAtMost(read(end)-1))
        updateButton()
        strip.bind(length,read(start),read(end))
        strip.visibility = if (length > 0) View.VISIBLE else View.GONE
        tools.visibility=strip.visibility
        range.text = runCatching {
            val (lo,hi) = times()
            clock(lo) + " → " + clock(hi) + "  ·  " + SharedVideo.time(hi-lo) + " 秒"
        }.getOrElse { "請調整起點及終點" }
    }

    private fun pause() {
        playing?.cancel()
        playing = null
        engine?.pause()
        updateButton()
    }

    private fun updateButton() {
        preview.text = if (cursor > read(start) && cursor < read(end)) "繼續預覽" else "預覽所選片段"
    }

    private fun stop() {
        pause()
        bufferTask?.cancel();bufferTask=null
        buffered.visibility=View.GONE;seek.secondaryProgress=0
        val old = engine
        engine = null
        if (old != null) {
            old.clearVideoTextureView(player)
            old.release()
        }
        player.visibility = View.GONE
        still.visibility = View.VISIBLE
        if (old != null && length > 0) frames.seek(cursor.coerceAtMost(read(end)-1))
        preview.isEnabled = true
    }

    private fun play() {
        if (playing != null) { pause(); return }
        val (lo,hi) = runCatching { times() }.getOrElse { return }
        // The clipped media timeline starts at zero. Only the UI uses original timestamps.
        fun beginPlayback(active: ExoPlayer) {
            val from = if (cursor in lo until hi) cursor else lo
            if (active.playbackState == Player.STATE_ENDED || active.currentPosition != (from-lo).toLong())
                active.seekTo((from-lo).toLong())
            showPosition(from)
            preview.text = "暫停預覽"
            playing = a.lifecycleScope.launch {
                while (engine === active) {
                    showPosition(lo + active.currentPosition.toInt())
                    delay(16)
                }
            }
            active.play()
        }
        engine?.let { beginPlayback(it); return }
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
        fun failed() {
            if (retryStream()) return
            stop()
            preview.text = "預覽失敗，點此重試"
            fallback()
        }
        runCatching {
            val file = local.takeIf { localMode }
            val http = DefaultHttpDataSource.Factory()
            val uri = if (file != null) android.net.Uri.fromFile(file) else {
                val online = requireNotNull(source)
                http.setDefaultRequestProperties(online.headers)
                android.net.Uri.parse(requireNotNull(online.preview))
            }
            val factory = DefaultMediaSourceFactory(DefaultDataSource.Factory(a,http))
            val active = ExoPlayer.Builder(a).setMediaSourceFactory(factory).build()
            engine = active
            active.setVideoTextureView(player)
            active.setSeekParameters(SeekParameters.EXACT)
            volume()
            if(length>0)trackBuffer(active,hi-lo)
            active.setPlaybackSpeed(rate)
            active.repeatMode=if(loop.isChecked) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            val measuring = length == 0
            val item = MediaItem.Builder().setUri(uri)
            if (!measuring) item.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(lo.toLong())
                .setEndPositionMs(hi.toLong())
                .setStartsAtKeyFrame(false)
                .build())
            var prepared = false
            active.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (active === engine) { Diagnostics.log(a,"影片播放",error);failed() }
                }
                override fun onVideoSizeChanged(size: VideoSize) {
                    if (active === engine && size.width > 0 && size.height > 0)
                        crop.source(size.width,size.height)
                }
                override fun onPlaybackStateChanged(state: Int) {
                    if (active !== engine) return
                    if (state == Player.STATE_ENDED) {
                        showPosition(hi)
                        pause()
                    } else if (state == Player.STATE_READY && !prepared) {
                        prepared = true
                        if (measuring) {
                            val duration = active.duration
                            stop()
                            if (duration !in 1L..Int.MAX_VALUE.toLong()) {
                                hint.text = "無法取得影片長度，請重新偵測。"
                                return
                            }
                            length = duration.toInt()
                            setTimes(if (lo < length) lo else 0,minOf(length,hi))
                            thumbnails()
                            play()
                            return
                        }
                        val hasAudio = active.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)
                        if (!hasAudio && retryStream()) return
                        val kind = if (localMode) "本機預覽" else "串流預覽 · ${source?.height}p"
                        origin.text = kind + if (hasAudio) " · 含音訊" else " · 未取得音軌"
                        preview.isEnabled = true
                        if (!dragging) beginPlayback(active) else updateButton()
                    }
                }
            })
            active.setMediaItem(item.build(),if (cursor in lo until hi) (cursor-lo).toLong() else 0L)
            active.prepare()
        }.onFailure { failed() }
    }
}
