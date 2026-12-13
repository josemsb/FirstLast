package com.appgrouplab.firstlast

import com.appgrouplab.firstlast.model.TopBottomRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TopBottomRuleTest {

    @Test
    fun `cantidad es el 25 por ciento redondeado hacia arriba`() {
        assertEquals(4, TopBottomRule.count(16))
        assertEquals(5, TopBottomRule.count(18))
        assertEquals(5, TopBottomRule.count(20))
        assertEquals(8, TopBottomRule.count(30))
    }

    @Test
    fun `el valor de la liga reemplaza al calculado`() {
        assertEquals(3, TopBottomRule.count(16, override = 3))
        assertEquals(4, TopBottomRule.count(16, override = 0))   // 0 o vacío = calculado
    }

    @Test
    fun `liga de 16 - primeros 1 a 4 contra 13 a 16`() {
        assertTrue(TopBottomRule.matches(1, 16, 16, 4))
        assertTrue(TopBottomRule.matches(13, 4, 16, 4))      // visitante arriba
        assertFalse(TopBottomRule.matches(5, 16, 16, 4))     // 5.º ya no es de los primeros
        assertFalse(TopBottomRule.matches(1, 12, 16, 4))     // 12.º no es de los últimos
    }

    @Test
    fun `liga de 18 - Chankas 2 contra Garcilaso 14 cumple`() {
        assertTrue(TopBottomRule.matches(2, 14, 18, TopBottomRule.count(18)))
    }

    @Test
    fun `argentina 30 - primeros 1 a 8 contra 23 a 30`() {
        val n = TopBottomRule.count(30)
        assertTrue(TopBottomRule.matches(3, 24, 30, n))     // Vélez 3.º vs Newell's 24.º
        assertFalse(TopBottomRule.matches(9, 30, 30, n))
    }

    @Test
    fun `dos de arriba o dos de abajo no cumplen`() {
        assertFalse(TopBottomRule.matches(1, 2, 20, 5))
        assertFalse(TopBottomRule.matches(19, 20, 20, 5))
    }

    @Test
    fun `grupos que se solapan no cumplen`() {
        assertFalse(TopBottomRule.matches(1, 6, 8, 5))
    }
}
