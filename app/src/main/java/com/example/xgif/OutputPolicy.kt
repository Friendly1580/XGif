package com.example.xgif

import java.util.Locale

internal data class SavedOutput(
    val uri:String, val name:String, val mime:String, val bytes:Long, val time:Long
)

internal object OutputPolicy {
    private val suffix = Regex("""(?:\.(?:gif|mp4))+$""",RegexOption.IGNORE_CASE)
    private val reserved = Regex("""(?:con|prn|aux|nul|com[1-9]|lpt[1-9])""",RegexOption.IGNORE_CASE)
    private val forbidden = Regex("""[\p{Cc}\\/:*?"<>|\u202a-\u202e\u2066-\u2069]""")

    fun name(input:String, defaultName:String, mp4:Boolean):String {
        val raw=input.ifBlank { defaultName }
        require(!forbidden.containsMatchIn(raw)) { "檔名不可包含斜線、特殊符號或換行。" }
        val base=raw.trim().replace(suffix,"").trim()
        require(base.isNotBlank() && !base.startsWith('.') && !base.endsWith('.') &&
            !reserved.matches(base.substringBefore('.').trim())) { "請輸入有效檔名，或留空使用自動命名。" }
        // Allow space for the extension and a collision number even with multibyte names.
        require(base.toByteArray(Charsets.UTF_8).size<=220) { "檔名太長，請縮短至 220 位元組內。" }
        return base + if(mp4) ".mp4" else ".gif"
    }

    fun available(filename:String, existing:Collection<String>):String {
        val used=existing.mapTo(HashSet()){it.lowercase(Locale.ROOT)}
        val base=filename.substringBeforeLast('.')
        val ext=filename.substringAfterLast('.')
        var candidate=filename
        var i=1
        while(candidate.lowercase(Locale.ROOT) in used) candidate="$base (${i++}).$ext"
        return candidate
    }

    fun add(old:List<SavedOutput>, new:SavedOutput) =
        (listOf(new) + old.filterNot { it.uri==new.uri }).take(100)
}
