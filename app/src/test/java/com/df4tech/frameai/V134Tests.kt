package com.df4tech.frameai

import androidx.compose.ui.unit.dp
import com.df4tech.frameai.ui.Glass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.3.4: sistem spasi 4/8pt + target baris satu lapis. */
class V134Tests {
    @Test fun spacingScaleIs48pt() {
        assertEquals(4.dp, Glass.SpaceXs)
        assertEquals(8.dp, Glass.SpaceSm)
        assertEquals(16.dp, Glass.SpaceMd)
        assertEquals(24.dp, Glass.SpaceLg)
        assertEquals(32.dp, Glass.SpaceXl)
    }

    @Test fun rowHeightMeetsTouchTarget() {
        assertTrue(Glass.RowHeight >= 48.dp)
        assertTrue(Glass.EdgePadding >= 16.dp)
    }
}
