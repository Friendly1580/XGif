package com.example.xgif

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.*
import pl.droidsonroids.gif.GifDrawable

/** Preview the actual, final GIF; never substitute the source video or an FPS simulation. */
internal fun showGifPreview(a: ComponentActivity, file: File, summary: String, loops: Int, save: () -> Unit) {
    if (a.isFinishing || a.isDestroyed) return
    fun dp(n: Int) = (n * a.resources.displayMetrics.density + .5f).toInt()
    val dialog = Dialog(a)
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val root = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.WHITE)
    }
    val stage = FrameLayout(a)
    val surface = ImageView(a).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = "GIF 成品預覽"
        val tile = dp(10).coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(tile*2, tile*2, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(0xff253243.toInt())
            val ink = Paint().apply { color = 0xff303e50.toInt() }
            val t = tile.toFloat()
            drawRect(0f, 0f, t, t, ink)
            drawRect(t, t, 2*t, 2*t, ink)
        }
        background = BitmapDrawable(resources,bitmap).apply { setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT) }
    }
    val prompt = TextView(a).apply {
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        textSize = 14f
        setPadding(dp(12),0,dp(12),0)
    }
    stage.addView(surface,-1,-1)
    stage.addView(prompt,-1,-1)
    root.addView(stage,LinearLayout.LayoutParams(-1,0,1f))
    val info = TextView(a).apply {
        setTextColor(0xff153b39.toInt())
        textSize = 14f
        text = summary
        setPadding(dp(14),dp(8),dp(14),dp(4))
        maxLines = 3
        movementMethod = android.text.method.ScrollingMovementMethod.getInstance()
    }
    root.addView(info,-1,-2)
    val actions = LinearLayout(a).apply { setPadding(dp(6),dp(4),dp(6),dp(8)) }
    root.addView(actions,-1,-2)
    fun action(label: String, primary: Boolean = false, click: () -> Unit) = Button(a).apply {
        text = label
        textSize = 14f
        setPadding(0,0,0,0)
        isAllCaps = false
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(if (primary) 0xff106859.toInt() else 0xffe9f3f2.toInt())
        }
        setTextColor(if (primary) Color.WHITE else 0xff14564c.toInt())
        setOnClickListener { click() }
        actions.addView(this, LinearLayout.LayoutParams(0,dp(48),if (primary) 1.35f else 1f).apply {
            setMargins(dp(3),0,dp(3),0)
        })
    }
    var current: GifDrawable? = null
    var loader: Job? = null
    var paused = false
    fun release() {
        surface.setImageDrawable(null)
        current?.recycle()
        current = null
    }
    action("關閉") { dialog.dismiss() }
    lateinit var replay: Button
    fun play() {
        if (!dialog.isShowing || loader?.isActive == true) return
        release()
        replay.isEnabled = false
        prompt.text = "正在讀取 GIF…"
        // Reopen the file to reset the repeat counter even after a finite animation has ended.
        loader = a.lifecycleScope.launch {
            var pending: GifDrawable? = null
            try {
                withContext(Dispatchers.IO) {
                    pending = GifDrawable(file)
                    pending?.stop()
                    pending?.setLoopCount(loops.coerceIn(0,65535))
                }
                if (!dialog.isShowing) return@launch
                val gif = checkNotNull(pending)
                surface.setImageDrawable(gif)
                current = gif
                pending = null
                prompt.text = ""
                paused = !a.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                if (!paused) gif.start()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                prompt.text = "未能顯示 GIF，可按重播再試或儲存後開啟。"
            } catch (_: LinkageError) {
                prompt.text = "此裝置無法預覽 GIF，請儲存後開啟。"
            } finally {
                pending?.recycle()
                replay.isEnabled = true
            }
        }
    }
    replay = action("重播") { play() }
    action("儲存 GIF", true) { dialog.dismiss(); save() }
    dialog.setContentView(root)
    val host = a.window.decorView
    fun fit() {
        val w = host.width.takeIf { it>0 } ?: a.resources.displayMetrics.widthPixels
        val h = host.height.takeIf { it>0 } ?: a.resources.displayMetrics.heightPixels
        dialog.window?.setLayout(minOf(dp(840),(w*.97f).toInt()),(h*.9f).toInt())
        info.maxLines = if (h<dp(440)) 2 else 3
    }
    val resize = View.OnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> fit() }
    val observer = object : DefaultLifecycleObserver {
        override fun onStop(owner: LifecycleOwner) {
            paused = current?.isRunning == true
            current?.stop()
        }
        override fun onStart(owner: LifecycleOwner) {
            if (paused) current?.start()
            paused = false
        }
        override fun onDestroy(owner: LifecycleOwner) { dialog.dismiss() }
    }
    dialog.setOnDismissListener {
        host.removeOnLayoutChangeListener(resize)
        a.lifecycle.removeObserver(observer)
        loader?.cancel()
        release()
    }
    dialog.show()
    fit()
    host.addOnLayoutChangeListener(resize)
    a.lifecycle.addObserver(observer)
    play()
}
