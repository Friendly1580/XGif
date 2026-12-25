package com.example.xgif

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Crop
import androidx.media3.transformer.*
import java.io.File
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@androidx.media3.common.util.UnstableApi
suspend fun cropClip(ctx: Context, source: File, crop: CropBox): File = withContext(Dispatchers.Main) {
    val dest = File(source.parentFile,"cropped.mp4")
    val effect = Crop(2*crop.x-1,2*(crop.x+crop.w)-1,1-2*(crop.y+crop.h),1-2*crop.y)
    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
        .setEffects(Effects(emptyList(),listOf(effect))).build()
    suspendCancellableCoroutine { cont ->
        val transformer = Transformer.Builder(ctx).setVideoMimeType(MimeTypes.VIDEO_H264)
            .addListener(object: Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    if (cont.isActive) cont.resume(dest)
                }
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            }).build()
        cont.invokeOnCancellation { android.os.Handler(ctx.mainLooper).post { transformer.cancel() } }
        transformer.start(item,dest.absolutePath)
    }
}
