package com.example.xgif

import android.content.Context
import android.net.Uri
import android.graphics.Matrix
import androidx.media3.common.Effect
import androidx.media3.common.util.Size
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Crop
import androidx.media3.transformer.*
import java.io.File
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Resolve against the decoded video's dimensions, not the lower resolution preview. */
@androidx.media3.common.util.UnstableApi
private class PixelCrop(private val box: CropBox) : MatrixTransformation {
    private lateinit var effect: Crop

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val p = box.pixels(inputWidth, inputHeight)
        effect = Crop(
            2f * p.x / inputWidth - 1f,
            2f * (p.x + p.width) / inputWidth - 1f,
            1f - 2f * (p.y + p.height) / inputHeight,
            1f - 2f * p.y / inputHeight
        )
        return effect.configure(inputWidth, inputHeight)
    }

    override fun getMatrix(presentationTimeUs: Long): Matrix = effect.getMatrix(presentationTimeUs)
}

@androidx.media3.common.util.UnstableApi
suspend fun cropClip(ctx: Context, source: File, crop: CropBox): File = withContext(Dispatchers.Main) {
    val dest = File(source.parentFile,"cropped.mp4")
    // Media3 angles are counterclockwise. Mirror in display axes AFTER rotating.
    val effects = buildList<Effect> {
        if (crop.turns != 0) add(ScaleAndRotateTransformation.Builder()
            .setRotationDegrees((4 - crop.turns) * 90f).build())
        if (crop.flipX || crop.flipY) add(ScaleAndRotateTransformation.Builder()
            .setScale(if (crop.flipX) -1f else 1f, if (crop.flipY) -1f else 1f).build())
        if (crop.w != 1f || crop.h != 1f) add(PixelCrop(crop))
    }
    val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
        .setEffects(Effects(emptyList(),effects)).build()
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
