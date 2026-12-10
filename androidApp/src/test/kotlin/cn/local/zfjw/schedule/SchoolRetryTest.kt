package cn.local.zfjw.schedule

import com.xingheyuzhuan.shiguangschedule.SchoolRetry
import org.junit.Assert.*
import org.junit.Test

class SchoolRetryTest {
    private fun visit() = SchoolRetry().apply { sent(4, 500) }
    @Test fun twoStableChecksThenAtMostOneRetry() {
        val r=visit()
        assertFalse(r.observe(4,true,1449,12000))
        assertFalse(r.observe(4,true,1450,12000))
        assertFalse(r.observe(4,true,1569,12000))
        assertTrue(r.observe(4,true,1570,12000))
        assertTrue(r.pending)
        assertFalse(r.observe(4,true,1800,12000))
        assertFalse(r.permits(5,true))
        assertFalse(r.permits(4,false))
        r.sent(4,1900)
        assertFalse(r.pending)
        assertFalse(r.observe(4,true,4000,12000))
        assertFalse(r.observe(4,true,4200,12000))
    }
    @Test fun transientPopupOrOtherWindowPermanentlyVetoesRetry() {
        for ((id,clear) in listOf(4 to false, 5 to true, -1 to false)) {
            val r=visit()
            assertFalse(r.observe(id,clear,600,12000))
            assertFalse(r.observe(4,true,2000,12000))
            assertFalse(r.observe(4,true,2300,12000))
        }
    }
    @Test fun openingMenuWhileMatchingRevokesPermission() {
        val r=visit()
        r.observe(4,true,1500,12000)
        assertTrue(r.observe(4,true,1700,12000))
        r.cancel()
        assertFalse(r.pending)
        assertFalse(r.permits(4,true))
    }
    @Test fun neverExtendsDeadlineOrArmsWithoutFirstTap() {
        for (r in listOf(visit(), SchoolRetry())) {
            assertFalse(r.observe(4,true,1500,1800))
            assertFalse(r.observe(4,true,1700,1800))
            assertFalse(r.observe(4,true,1800,1800))
            assertFalse(r.pending)
        }
    }
}
