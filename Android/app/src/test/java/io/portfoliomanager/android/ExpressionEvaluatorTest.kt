package io.portfoliomanager.android

import io.portfoliomanager.android.domain.ExpressionEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressionEvaluatorTest {
    @Test
    fun plusMinusAndPrecedence() {
        assertEquals(22.0, ExpressionEvaluator.evaluate("14+8")!!, 1e-9)
        assertEquals(14.0, ExpressionEvaluator.evaluate("2+3*4")!!, 1e-9)
        assertEquals(20.0, ExpressionEvaluator.evaluate("12.5*2-5")!!, 1e-9)
        assertEquals(12.0, ExpressionEvaluator.evaluate("20-5-3")!!, 1e-9)
        assertEquals(3.0, ExpressionEvaluator.evaluate("-5+8")!!, 1e-9)
        assertEquals(-6.0, ExpressionEvaluator.evaluate("2*-3")!!, 1e-9)
    }

    @Test
    fun decimalsAndUnicodeMultiplyDivide() {
        assertEquals(0.3, ExpressionEvaluator.evaluate("0.1+0.2")!!, 1e-9)
        assertEquals(6.0, ExpressionEvaluator.evaluate("8×3÷4")!!, 1e-9)
        assertEquals(7.0, ExpressionEvaluator.evaluate("15÷3+2")!!, 1e-9)
        assertEquals(6.0, ExpressionEvaluator.evaluate("8*3/4")!!, 1e-9)
        assertEquals(2.0, ExpressionEvaluator.evaluate("24/6/2")!!, 1e-9)
        assertEquals(0.5, ExpressionEvaluator.evaluate(".5")!!, 1e-9)
        assertEquals(12.0, ExpressionEvaluator.evaluate("12.")!!, 1e-9)
    }

    @Test
    fun trailingUnfinishedOperatorIsTolerated() {
        assertEquals(14.0, ExpressionEvaluator.evaluate("14+")!!, 1e-9)
        assertEquals(14.0, ExpressionEvaluator.evaluate("14-")!!, 1e-9)
        assertEquals(12.0, ExpressionEvaluator.evaluate("12*")!!, 1e-9)
        assertEquals(12.0, ExpressionEvaluator.evaluate("12×")!!, 1e-9)
        assertEquals(9.5, ExpressionEvaluator.evaluate("9.5/")!!, 1e-9)
        assertEquals(25.0, ExpressionEvaluator.evaluate("12.5*2-")!!, 1e-9)
        assertEquals(14.0, ExpressionEvaluator.evaluate("14 + ")!!, 1e-9)
    }

    @Test
    fun divisionByZeroAndInvalidInputReturnNull() {
        assertNull(ExpressionEvaluator.evaluate("5/0"))
        assertNull(ExpressionEvaluator.evaluate("5÷0.0"))
        assertNull(ExpressionEvaluator.evaluate("0/0"))
        assertNull(ExpressionEvaluator.evaluate(""))
        assertNull(ExpressionEvaluator.evaluate("abc"))
        assertNull(ExpressionEvaluator.evaluate("1+abc"))
        assertNull(ExpressionEvaluator.evaluate("1..2"))
        assertNull(ExpressionEvaluator.evaluate("1 2"))
        assertNull(ExpressionEvaluator.evaluate("1++"))
        assertNull(ExpressionEvaluator.evaluate("1+*2"))
        assertNull(ExpressionEvaluator.evaluate("1e3"))
        assertNull(ExpressionEvaluator.evaluate("+"))
        assertNull(ExpressionEvaluator.evaluate("-"))
        assertNull(ExpressionEvaluator.evaluate("."))
    }

    @Test
    fun hasOperatorDetectsAllFourOperators() {
        assertFalse(ExpressionEvaluator.hasOperator(""))
        assertFalse(ExpressionEvaluator.hasOperator("14"))
        assertFalse(ExpressionEvaluator.hasOperator("1.5"))
        assertTrue(ExpressionEvaluator.hasOperator("14+"))
        assertTrue(ExpressionEvaluator.hasOperator("9-2"))
        assertTrue(ExpressionEvaluator.hasOperator("2×3"))
        assertTrue(ExpressionEvaluator.hasOperator("8÷4"))
        assertTrue(ExpressionEvaluator.hasOperator("6*7"))
        assertTrue(ExpressionEvaluator.hasOperator("6/3"))
    }
}
