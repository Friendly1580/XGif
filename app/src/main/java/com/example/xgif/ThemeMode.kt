package com.example.xgif

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat

/** Android recreates the activity on system night-mode changes. Keep media colors untouched. */
internal object ThemeMode {
    private val labels = arrayOf("跟隨系統", "淺色", "深色")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("appearance", Context.MODE_PRIVATE)
    private fun selection(ctx: Context) = prefs(ctx).getInt("theme",0).coerceIn(labels.indices)
    fun dark(ctx: Context) = when (selection(ctx)) {
        1 -> false
        2 -> true
        else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    fun page(ctx: Context) = if (dark(ctx)) 0xff0e171c.toInt() else 0xffeff4f6.toInt()
    fun card(ctx: Context) = if (dark(ctx)) 0xff19262d.toInt() else 0xffffffff.toInt()
    fun text(ctx: Context) = if (dark(ctx)) 0xffeef6f8.toInt() else 0xff12243b.toInt()
    fun accent(ctx: Context) = if (dark(ctx)) 0xff7ce4ce.toInt() else 0xff106859.toInt()
    fun button(ctx: Context, primary: Boolean) = if (primary) accent(ctx)
        else if (dark(ctx)) 0xff263e41.toInt() else 0xffe9f3f2.toInt()
    fun buttonText(ctx: Context, primary: Boolean) = if (dark(ctx)) {
        if (primary) 0xff07382f.toInt() else 0xffb8f4e7.toInt()
    } else if (primary) 0xffffffff.toInt() else 0xff14564c.toInt()

    fun apply(activity: ComponentActivity) {
        activity.setTheme(if (dark(activity)) android.R.style.Theme_Material_NoActionBar
            else android.R.style.Theme_Material_Light_NoActionBar)
    }

    @Suppress("DEPRECATION")
    fun attach(activity: ComponentActivity, settings: LinearLayout) {
        val window = activity.window
        val light = !dark(activity)
        // The system bars use the page color even on devices without edge-to-edge.
        window.statusBarColor = page(activity)
        window.navigationBarColor = page(activity)
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
        val current = selection(activity)
        settings.addView(Button(activity).apply {
            text = "外觀  ·  " + labels[current]
            setOnClickListener {
                AlertDialog.Builder(activity).setTitle("外觀")
                    .setSingleChoiceItems(labels,current) { dialog, which ->
                        dialog.dismiss()
                        if (which != current) {
                            prefs(activity).edit().putInt("theme",which).apply()
                            activity.recreate()
                        }
                    }
                    .setNegativeButton("取消",null).show()
            }
        }, -1, -2)
    }
}
