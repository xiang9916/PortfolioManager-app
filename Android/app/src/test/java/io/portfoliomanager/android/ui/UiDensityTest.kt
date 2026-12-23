package io.portfoliomanager.android.ui

import io.portfoliomanager.android.domain.UiDensity
import org.junit.Assert.assertEquals
import org.junit.Test

/** 显示密度模型：id 解析容错与默认回退到紧凑。 */
class UiDensityTest {
    @Test
    fun fromIdResolvesKnownIdsTrimsInputAndDefaultsToCompact() {
        assertEquals(UiDensity.COMPACT, UiDensity.fromId(null))
        assertEquals(UiDensity.COMPACT, UiDensity.fromId(""))
        assertEquals(UiDensity.COMPACT, UiDensity.fromId("unknown"))
        assertEquals(UiDensity.COMPACT, UiDensity.fromId("compact"))
        assertEquals(UiDensity.STANDARD, UiDensity.fromId("standard"))
        assertEquals(UiDensity.STANDARD, UiDensity.fromId(" standard "))
    }

    @Test
    fun densityMetadataMatchesUiCopy() {
        assertEquals("compact", UiDensity.COMPACT.id)
        assertEquals("紧凑", UiDensity.COMPACT.label)
        assertEquals("高信息密度，单屏展示更多内容", UiDensity.COMPACT.subtitle)
        assertEquals("standard", UiDensity.STANDARD.id)
        assertEquals("标准", UiDensity.STANDARD.label)
        assertEquals("舒展间距与字号，阅读更轻松", UiDensity.STANDARD.subtitle)
    }
}
