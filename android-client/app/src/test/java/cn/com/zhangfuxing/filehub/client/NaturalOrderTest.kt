package cn.com.zhangfuxing.filehub.client

import cn.com.zhangfuxing.filehub.client.util.NaturalOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalOrderTest {

    @Test
    fun sortsNumericNamesNaturally() {
        val names = listOf("c33", "c3", "c12", "c1", "c23", "c2")
        assertEquals(listOf("c1", "c2", "c3", "c12", "c23", "c33"), names.sortedWith(NaturalOrder))
    }

    @Test
    fun handlesEmbeddedNumbersAndCase() {
        val names = listOf("第10集.mp4", "第2集.mp4", "第1集.mp4", "Abc2", "abc10", "abc1")
        assertEquals(
            listOf("abc1", "Abc2", "abc10", "第1集.mp4", "第2集.mp4", "第10集.mp4"),
            names.sortedWith(NaturalOrder)
        )
    }
}
