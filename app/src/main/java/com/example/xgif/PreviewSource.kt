package com.example.xgif

object PreviewSource {
    fun choose(selected: Quality?, streams: List<Quality>): Quality? {
        val available = streams.filter { it.preview != null }
        val requested = selected?.let { choice -> available.firstOrNull { it.id == choice.id } }
        if (requested != null && !requested.silent) return requested
        val target = selected?.height ?: 360
        return available.filterNot { it.silent }.minWithOrNull(
            compareBy<Quality> { it.height != target }
                .thenBy { !it.avc }.thenBy { kotlin.math.abs(it.height-target) }
        ) ?: requested ?: available.minByOrNull { it.height }
    }
}
