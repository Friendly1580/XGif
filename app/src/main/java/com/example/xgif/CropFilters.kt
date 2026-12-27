package com.example.xgif

// GIF estimation, draft and export all prepend this chain to the same scaling step.
internal fun CropBox.filter(): String = buildString {
    when (turns) {
        1 -> append("transpose=clock,")
        2 -> append("hflip,vflip,")
        3 -> append("transpose=cclock,")
    }
    if (flipX) append("hflip,")
    if (flipY) append("vflip,")
    if (w != 1f || h != 1f) {
        // Match pixels() at the actual decoded size. Keep odd offsets on YUV 4:2:0.
        fun extent(input: String, fraction: Float) =
            "'min(2*floor($input/2),max(2,2*floor($input*${fraction.toDouble()}/2+0.5)))'"
        fun offset(input: String, output: String, fraction: Float) =
            "'clip(floor($input*${fraction.toDouble()}+0.5),0,$input-$output)'"
        append("crop=w=${extent("iw", w)}:h=${extent("ih", h)}")
        append(":x=${offset("iw", "ow", x)}:y=${offset("ih", "oh", y)}:exact=1,")
    }
}
