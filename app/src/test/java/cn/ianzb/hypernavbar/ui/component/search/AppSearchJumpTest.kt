package cn.ianzb.hypernavbar.ui.component.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AppSearchJumpTest {

    @Test
    fun requestReplacesPendingAndConsumeOnlyClearsSameRequest() {
        AppSearchJump.clear()
        AppSearchJump.request("first")
        val first = AppSearchJump.pending
        assertEquals("first", first?.specKey)

        AppSearchJump.request("second")
        val second = AppSearchJump.pending
        assertEquals("second", second?.specKey)

        // 旧请求的消费不能清掉之后新登记的请求。
        AppSearchJump.consume(first!!)
        assertSame(second, AppSearchJump.pending)

        AppSearchJump.consume(second!!)
        assertNull(AppSearchJump.pending)
    }

    @Test
    fun clearDropsPendingRequest() {
        AppSearchJump.request("key")
        AppSearchJump.clear()
        assertNull(AppSearchJump.pending)
    }
}
