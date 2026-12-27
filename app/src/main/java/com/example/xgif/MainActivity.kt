package com.example.xgif

import android.Manifest
import android.content.*
import android.graphics.Color
import android.net.Uri
import android.os.*
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import android.app.AlertDialog
import java.io.File

class MainActivity : ComponentActivity() {
    private var mode = 0
    private val remembered by lazy { ExportPrefs(this) }
    private lateinit var filename:EditText
    private var clearing=false
    private var submitting=false
    private fun busy()=clearing || submitting || ConvertService.state.value.busy || picker.importing
    private val selectVideo=registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri->
        if(uri!=null && !busy())picker.importVideo(uri)
    }
    private fun enter(intent:Intent) {
        startForegroundService(intent)
        submitting=true
        status.postDelayed({submitting=false},1500)
    }
    private fun outputName(mp4:Boolean):String {
        val raw=filename.text.toString()
        Outputs.name(raw,"XGIF",mp4)
        return raw
    }
    private lateinit var gifOptions:GifOptions
    private var shown:String?=null
    private var pendingSave:String?=null
    private fun savePreview(id:String){
        if(busy())return
        val tree=folder
        if(tree==null){
            pendingSave=id
            chooseFolder.launch(null)
            return
        }
        try{
            enter(Intent(this,ConvertService::class.java)
                .putExtra("filename",outputName(false))
                .putExtra("tree",tree.toString()).putExtra("gifAction","save").putExtra("previewId",id))
        }catch(e:Exception){status.text=e.message}
    }
    private fun round(color: Int, radius: Int) = android.graphics.drawable.GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    private fun paintButton(b: Button, primary: Boolean) {
        val bg = ThemeMode.button(this,primary)
        b.background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x24000000),round(bg,12),null)
        b.setTextColor(ThemeMode.buttonText(this,primary))
        b.isAllCaps = false
        b.minHeight = dp(46)
        b.stateListAnimator = null
    }
    private fun style(view: View) {
        if (view is Button && view !is CompoundButton) {
            paintButton(view,false)
            (view.layoutParams as? LinearLayout.LayoutParams)?.setMargins(dp(2),dp(4),dp(2),dp(4))
        }
        if (view is SeekBar) {
            val tint = android.content.res.ColorStateList.valueOf(ThemeMode.accent(this))
            view.thumbTintList = tint
            view.progressTintList = tint
        }
        if (view is ViewGroup && view !is Spinner) for (i in 0 until view.childCount) style(view.getChildAt(i))
    }
    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private lateinit var root: LinearLayout
    private lateinit var url: EditText
    private lateinit var folderText: TextView
    private lateinit var status: TextView
    private lateinit var start: EditText
    private lateinit var seconds: EditText
    private lateinit var picker: VideoPicker
    private lateinit var width: SeekBar
    private lateinit var fps: SeekBar
    private lateinit var index: Spinner
    private lateinit var open: Button
    private lateinit var progress: ProgressBar
    private val controls = mutableListOf<View>()
    private var folder: Uri? = null
    private var result: Uri? = null
    private var resultMime = "image/gif"
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val chooseFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val saving=pendingSave
        pendingSave=null
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val old = folder
                folder = uri
                prefs.edit().putString("folder", uri.toString()).apply()
                if (old != null && old != uri) runCatching {
                    contentResolver.releasePersistableUriPermission(old, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                showFolder()
                saving?.let{savePreview(it)}
            } catch (e: Exception) { status.text = "無法保存資料夾權限：${e.message}" }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeMode.apply(this)
        super.onCreate(savedInstanceState)
        val defaults=savedInstanceState ?: remembered.read()
        pendingSave=savedInstanceState?.getString("pendingSave")
        folder = prefs.getString("folder", null)?.let(Uri::parse)
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(14), dp(12), dp(24))
            setBackgroundColor(ThemeMode.page(this@MainActivity))
        }
        scroll.setBackgroundColor(ThemeMode.page(this@MainActivity))
        scroll.addView(root)
        setContentView(scroll)
        scroll.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
        val page = root
        fun card(): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = round(ThemeMode.card(context),20)
            setPadding(dp(14),dp(12),dp(14),dp(12))
            page.addView(this,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(12) })
        }
        fun row(parent: LinearLayout = root) = LinearLayout(this).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            parent.addView(this,-1,-2)
        }
        fun flex() = LinearLayout.LayoutParams(0,-2,1f)
        val head = row()
        head.addView(TextView(this).apply {
            text = "XGIF"; textSize = 31f; setTextColor(ThemeMode.text(context)); setTypeface(null,1)
            setPadding(dp(4),0,0,dp(10))
        },flex())
        head.addView(Button(this).apply{
            text="紀錄"
            contentDescription="下載與匯出紀錄"
            minWidth=0;minimumWidth=0
            setOnClickListener{Outputs.history(this@MainActivity)}
        },dp(62),-2)
        val gear = Button(this).apply { text = "設定與更新" }
        head.addView(gear)
        val settings = card()
        settings.visibility = View.GONE
        gear.setOnClickListener { settings.visibility = if(settings.visibility == View.GONE) View.VISIBLE else View.GONE }
        ThemeMode.attach(this,settings)
        settings.addView(CheckBox(this).apply{
            text="記住輸出模式及 GIF 設定"
            isChecked=remembered.enabled
            setOnCheckedChangeListener{_,checked->remembered.enabled=checked}
        })
        AppUpdates(this).attach(settings)
        root = settings
        button("管理快取"){ manageCache() }
        button("錯誤診斷"){ Diagnostics.show(this) }
        button("更新擷取引擎") { begin(true) }
        label("網上影片須可公開存取。手機影片可離線剪輯，每個檔案最多 2 GiB。",13f)
        root = card()
        val source = row()
        url = EditText(this).apply {
            hint = "貼上影片連結或分享文字"
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
            setText(savedInstanceState?.getString("url") ?: "")
            controls.add(this)
        }
        source.addView(url,flex())
        source.addView(Button(this).apply {
            text = "貼上"
            controls.add(this)
            setOnClickListener {
                val clip = getSystemService(ClipboardManager::class.java).primaryClip
                if (clip != null && clip.itemCount > 0) url.setText(clip.getItemAt(0).coerceToText(this@MainActivity))
            }
        })
        val localActions=row()
        val loadVideo=Button(this).apply{
            text="匯入手機影片"
            setOnClickListener{if(!busy())selectVideo.launch(arrayOf("video/*"))}
            controls.add(this)
        }
        val leaveVideo=Button(this).apply{
            visibility=View.GONE
            setOnClickListener { if(!clearing && !submitting && !ConvertService.state.value.busy)picker.clearImport() }
            controls.add(this)
        }
        localActions.addView(loadVideo,flex())
        localActions.addView(leaveVideo,flex())
        val multi = row()
        multi.addView(TextView(this).apply { text = "貼文影片序號" },flex())
        index = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("1","2","3","4"))
            setSelection(savedInstanceState?.getInt("index") ?: 0)
            controls.add(this)
        }
        multi.addView(index,dp(88),dp(44))
        root = card()
        val tabs = row()
        start = EditText(this)
        seconds = EditText(this)
        picker = VideoPicker(this, root, url, index, start, seconds)
        val times = row()
        fun timeField(field: EditText, title: String, value: String) {
            val group = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            group.addView(TextView(this).apply { text = title; textSize = 13f })
            field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            field.textSize=16f
            field.setText(value)
            field.setSingleLine()
            group.addView(field,-1,-2)
            controls.add(field)
            times.addView(group,flex())
        }
        timeField(start,"起點（分:秒.毫秒）",savedInstanceState?.getString("start") ?: "0")
        timeField(seconds,"終點（分:秒.毫秒）",savedInstanceState?.getString("seconds") ?: "10")
        val gif = card()
        root = gif
        label("GIF 設定  ·  最長 60 秒",16f)
        width = numberSlider("寬度",100,720,defaults.getInt("gifWidthValue",480),"px")
        val fpsGroup=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        gif.addView(fpsGroup)
        root=fpsGroup
        fps = numberSlider("播放幀率",1,50,defaults.getInt("gifFpsValue",24),"FPS")
        root=gif
        gifOptions=GifOptions(gif,controls,fpsGroup,defaults)
        val actions=row()
        fun gifButton(title:String,action:String){
            val b=Button(this).apply{
                text=title;textSize=14f;setPadding(0,0,0,0)
                setOnClickListener{begin(false,gifAction=action)}
            }
            controls.add(b)
            actions.addView(b,flex())
        }
        gifButton("估算容量","estimate")
        gifButton("預覽 GIF","preview")
        val feedback=label("",13f).apply{visibility=View.GONE}
        root = card()
        filename=EditText(this).apply{
            setSingleLine()
            inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            textSize=15f
            contentDescription="自訂輸出檔名"
            setText(savedInstanceState?.getString("filename").orEmpty())
            controls.add(this)
        }
        root.addView(filename,-1,-2)
        folderText = label("",13f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }
        showFolder()
        button("選擇保存位置") { chooseFolder.launch(folder) }
        val export = button("") {
            if (folder == null) chooseFolder.launch(null)
            else begin(false, videoOnly = mode != 0, trim = mode == 1)
        }
        val choices = listOf("GIF","片段 MP4","完整 MP4").map { name ->
            Button(this).apply {
                text = name
                textSize = 14f
                minimumWidth = 0
                minWidth = 0
                setPadding(0,0,0,0)
                controls.add(this)
                tabs.addView(this,flex())
            }
        }
        fun labels(){
            val local=picker.imported!=null
            leaveVideo.visibility=if(local || picker.importing)View.VISIBLE else View.GONE
            leaveVideo.text=if(picker.importing)"取消匯入" else "移除影片"
            loadVideo.text=if(local)"更換影片" else "匯入手機影片"
            loadVideo.isEnabled=!busy()
            filename.hint="檔名（留空自動命名）"+if(mode==0)".gif" else ".mp4"
            export.text=listOf("匯出 GIF","匯出 MP4 片段",if(local)"匯出完整 MP4" else "下載完整 MP4")[mode]
        }
        picker.onImportChanged={labels()}
        fun select(n: Int) {
            mode = n
            choices.forEachIndexed { i,b ->
                b.isSelected = i == n
                paintButton(b, i == n)
            }
            picker.mode(n==2)
            times.visibility = if(n==2) View.GONE else View.VISIBLE
            gif.visibility = if(n==0) View.VISIBLE else View.GONE
            labels()
        }
        choices.forEachIndexed { i,b -> b.setOnClickListener { select(i) } }
        progress = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true; visibility = View.GONE }
        root.addView(progress)
        status = label("", 15f).apply { setTextIsSelectable(true) }
        open = Button(this).apply {
            text = "開啟已保存的 GIF"; visibility = View.GONE
            setOnClickListener {
                result?.let { uri ->
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, resultMime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } catch (_: Exception) { status.text = "請確認檔案仍在原資料夾，並有開啟檔案的權限。" }
                }
            }
        }
        root.addView(open)
        val share=button("分享已保存的檔案"){result?.let{Outputs.share(this,it,resultMime)}}
        share.visibility=View.GONE
        val inspect=button("查看錯誤診斷"){Diagnostics.show(this)}
        inspect.visibility=View.GONE
        style(page)
        paintButton(export,true)
        savedInstanceState?.let { picker.crop.restore(it) }
        select(defaults.getInt("mode",0).coerceIn(0,2))
        savedInstanceState?.getString("import")?.let{picker.restoreImport(File(it))}
        consumeShare(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ConvertService.state.collect { state ->
                    if(state.busy)submitting=false
                    controls.forEach { it.isEnabled = !state.busy }
                    picker.busy(state.busy)
                    labels()
                    progress.visibility = if (state.busy) View.VISIBLE else View.GONE
                    val percent=TaskTools.progress(state.message)
                    progress.isIndeterminate = percent == null
                    if (percent != null) progress.progress = percent
                    status.text = state.message
                    feedback.text=state.message
                    feedback.visibility=if(state.busy || state.message.startsWith("估計") || state.message.startsWith("處理失敗") || state.previewId!=null)View.VISIBLE else View.GONE
                    if(state.busy)shown=null
                    state.previewId?.let{id->
                        if(id!=shown){
                            shown=id
                            val file=ConvertService.previewFile(id)
                            if(file!=null)showGifPreview(this@MainActivity,file,state.message,state.loops){savePreview(id)}
                            else feedback.text="預覽已過期，請重新產生。"
                        }
                    }
                    result = state.result
                    resultMime = state.mime
                    open.text = if (state.mime == "video/mp4") "播放已保存的影片" else "開啟已保存的 GIF"
                    open.visibility = if (result != null) View.VISIBLE else View.GONE
                    share.visibility=open.visibility
                    inspect.visibility=if(state.message.startsWith("處理失敗"))View.VISIBLE else View.GONE
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && prefs.getBoolean("askNotification", true)) {
            prefs.edit().putBoolean("askNotification", false).apply()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    private fun begin(update: Boolean, videoOnly: Boolean = false, trim: Boolean = false, gifAction:String="export") {
        if(busy()){
            if(picker.importing) Toast.makeText(this,"請等候影片匯入完成",Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(this, ConvertService::class.java).putExtra("update", update)
            if (!update) {
                val local=picker.imported
                if(local==null)intent.putExtra("url",SharedVideo.normalize(url.text.toString()))
                else intent.putExtra("local",local.absolutePath)
                if(gifAction=="export"){
                    val tree=folder ?: error("請先選擇保存資料夾。")
                    intent.putExtra("tree",tree.toString()).putExtra("filename",outputName(videoOnly))
                }
                intent.putExtra("gifAction",gifAction)
                    .putExtra("videoOnly", videoOnly)
                    .putExtra("index", index.selectedItem.toString().toInt())
                if(local==null)picker.selected?.let {
                    intent.putExtra("formatId", it.id).putExtra("silent", it.silent)
                }
                if (!videoOnly || trim) {
                    picker.crop.export()?.let { intent.putExtra("cropBox",it) }
                    val (lo, hi) = picker.times()
                    require(videoOnly || hi-lo <= 60000) { "GIF 片段最長 60 秒，請縮短選取範圍。" }
                    intent.putExtra("trim", trim).putExtra("startMs", lo).putExtra("endMs", hi)
                        .putExtra("width", width.progress + 100)
                        .putExtra("fps", fps.progress + 1)
                    if(!videoOnly)gifOptions.put(intent)
                }
            }
            rememberOptions()
            enter(intent)
        } catch (e: Exception) { status.text = e.message; Toast.makeText(this,e.message,Toast.LENGTH_SHORT).show() }
    }
    private fun rememberOptions(){
        if(::gifOptions.isInitialized)remembered.write(mode,width.progress+100,fps.progress+1,gifOptions)
    }
    override fun onStop(){
        rememberOptions()
        super.onStop()
    }
    private fun manageCache(){
        fun blocked():Boolean{
            if(!busy())return false
            Toast.makeText(this,"請等候匯入或轉換完成。",Toast.LENGTH_SHORT).show()
            return true
        }
        if(blocked())return
        lifecycleScope.launch{
            val size=withContext(Dispatchers.IO){WorkCache.size(cacheDir)}
            if(isFinishing || isDestroyed || blocked())return@launch
            AlertDialog.Builder(this@MainActivity)
                .setTitle("影片快取 · "+android.text.format.Formatter.formatFileSize(this@MainActivity,size))
                .setMessage("清理將結束目前預覽，移除已匯入的暫存副本、縮圖及 GIF 草稿。下次請重新匯入或偵測影片。\n\n手機原片、已保存檔案、下載紀錄和設定均會保留。")
                .setNegativeButton("取消",null)
                .setPositiveButton("清理快取"){_,_->
                    if(!blocked())clearWorkingFiles()
                }.show()
        }
    }
    private fun clearWorkingFiles(){
        clearing=true
        picker.clearPreviews()
        ConvertService.forgetCache()
        val dialog=AlertDialog.Builder(this).setMessage("正在清理影片快取…").setCancelable(false).show()
        lifecycleScope.launch {
            try{
                val remaining=withContext(Dispatchers.IO){WorkCache.clear(cacheDir);WorkCache.size(cacheDir)}
                status.text=if(remaining==0L)"已清理影片快取。" else
                    "已清理可移除的快取，尚餘 "+android.text.format.Formatter.formatFileSize(this@MainActivity,remaining)
                Toast.makeText(this@MainActivity,status.text,Toast.LENGTH_SHORT).show()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){status.text=Diagnostics.log(this@MainActivity,"清理快取",e)}
            finally{
                dialog.dismiss()
                clearing=false
                picker.onImportChanged()
            }
        }
    }
    private fun showFolder() {
        folderText.text = folder?.let {
            val name = runCatching { DocumentFile.fromTreeUri(this, it)?.name }.getOrNull()
            "${name ?: "已選擇的資料夾"}\n${Uri.decode(it.lastPathSegment.orEmpty())}"
        } ?: "尚未選擇。建議在 Download 中建立 XGIF 子資料夾。"
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); consumeShare(intent) }
    private fun consumeShare(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND) {
            intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.let { url.setText(it) }
            intent.action = Intent.ACTION_MAIN
        }
    }
    override fun onSaveInstanceState(out: Bundle) {
        out.putString("import",picker.imported?.absolutePath)
        out.putString("filename",filename.text.toString())
        picker.crop.save(out)
        gifOptions.save(out)
        out.putString("pendingSave",pendingSave)
        out.putInt("mode",mode)
        out.putString("url", url.text.toString()); out.putString("start", start.text.toString()); out.putString("seconds", seconds.text.toString())
        out.putInt("gifWidthValue", width.progress + 100)
        out.putInt("gifFpsValue", fps.progress + 1)
        out.putInt("index", index.selectedItemPosition)
        super.onSaveInstanceState(out)
    }
    private fun label(text: String, size: Float = 14f): TextView = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(ThemeMode.text(context)); setPadding(0, dp(12), 0, dp(8)); root.addView(this)
    }
    private fun button(text: String, action: () -> Unit): Button = Button(this).apply {
        this.text = text; isAllCaps = false; setOnClickListener { action() }; root.addView(this); controls.add(this)
    }
    private fun numberSlider(
    title: String,
    minimum: Int,
    maximum: Int,
    initial: Int,
    unit: String
    ): SeekBar {
    val valueText = label("", 15f)

    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
    }

    // progress 從 0 開始，實際值 = minimum + progress。
    val slider = SeekBar(this).apply {
        max = maximum - minimum
        progress = initial.coerceIn(minimum, maximum) - minimum
        keyProgressIncrement = 1
        contentDescription = title
        layoutParams = LinearLayout.LayoutParams(
            0,
            dp(48),
            1f
        )
    }

    fun refreshValue() {
        valueText.text = "$title    ${minimum + slider.progress} $unit"
    }

    slider.setOnSeekBarChangeListener(
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(
                seekBar: SeekBar?,
                progress: Int,
                fromUser: Boolean
            ) {
                refreshValue()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
    )

    fun stepButton(symbol: String, step: Int): Button {
        return Button(this).apply {
            text = symbol
            textSize = 18f
            isAllCaps = false
            minWidth = 0
            minimumWidth = 0
            setPadding(0, 0, 0, 0)

            contentDescription =
                "$title${if (step < 0) "減少" else "增加"} 1"

            layoutParams = LinearLayout.LayoutParams(
                dp(48),
                dp(48)
            )

            setOnClickListener {
                slider.progress =
                    (slider.progress + step).coerceIn(0, slider.max)
            }

            // 轉換中與其他設定一起停用。
            controls.add(this)
        }
    }

    row.addView(slider)
    row.addView(stepButton("◀", -1))
    row.addView(stepButton("▶", 1))

    root.addView(row)
    controls.add(slider)
    refreshValue()

    return slider
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
