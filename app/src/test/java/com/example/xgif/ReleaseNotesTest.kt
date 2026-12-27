package com.example.xgif

import org.junit.Assert.*
import org.junit.Test

class ReleaseNotesTest {
    @Test fun stripsInvisibleControlsAndFormatsReleaseText() {
        val raw = "## 新功能\r\n- **匯入**\u0000\r\n* 分享\u202E\u2067"
        assertEquals("新功能\n• 匯入\n• 分享",ReleaseNotes.clean(raw))
    }
    @Test fun limitsLengthWithoutSplittingEmoji() {
        assertEquals("a".repeat(1399)+"…",ReleaseNotes.clean("a".repeat(1399)+"📦xyz"))
        assertEquals("",ReleaseNotes.clean(" \n\u0000\u202E"))
    }
    @Test fun ignoresNotesFromMismatchedTag() {
        assertEquals("",ReleaseNotes.forTag("1.9.4","v1.9.3","舊資料"))
        assertEquals("更新",ReleaseNotes.forTag("1.9.4","v1.9.4","更新"))
    }
    @Test fun onlyProductionCanUpdateAndOnlyForward() {
        assertFalse(ReleaseNotes.allowInstall("com.example.xgif.test",17,18))
        assertFalse(ReleaseNotes.allowInstall("com.example.xgif",17,17))
        assertFalse(ReleaseNotes.allowInstall("com.example.xgif",17,16))
        assertTrue(ReleaseNotes.allowInstall("com.example.xgif",17,18))
    }
}
