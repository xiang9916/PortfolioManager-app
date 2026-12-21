package io.portfoliomanager.android

import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultCatalogTest {
    @Test
    fun expenseAndIncomePresetsMatchMacaronPalette() {
        val expectedExpense = mapOf(
            "餐饮" to ("#FECC5A" to "#FFF6E0"),
            "交通" to ("#5AA6FE" to "#EAF4FF"),
            "购物" to ("#FE5A5A" to "#FFECEC"),
            "娱乐" to ("#BC92E8" to "#F4ECFF"),
            "医教" to ("#20DAB8" to "#E6FAF5"),
            "居家" to ("#FE9F5A" to "#FFF0E6"),
            "人情" to ("#FE81AB" to "#FFEDF3"),
            "旅行" to ("#7BA0E9" to "#EDF3FF"),
            "其他支出" to ("#54C4AA" to "#E6F7F3"),
        )
        assertEquals(expectedExpense.keys.toList(), DefaultCatalog.expenseCategories.map { it.name })
        for (preset in DefaultCatalog.expenseCategories) {
            val expected = expectedExpense.getValue(preset.name)
            assertEquals(expected.first, preset.colorHex)
            assertEquals(expected.second, preset.cardBgHex)
            assertEquals(TxType.EXPENSE, preset.txType)
            assertTrue(preset.iconKey.isNotBlank())
        }

        val expectedIncome = mapOf(
            "工资" to ("#5BDAA4" to "#E8FAF2"),
            "奖金" to ("#FECC5A" to "#FFF6E0"),
            "兼职" to ("#FE9F5A" to "#FFF0E6"),
            "理财收益" to ("#7BA0E9" to "#EDF3FF"),
            "分红利息" to ("#20DAB8" to "#E6FAF5"),
            "报销" to ("#5BDAD3" to "#E6FAF9"),
            "其他收入" to ("#FF7774" to "#FFECEB"),
        )
        assertEquals(expectedIncome.keys.toList(), DefaultCatalog.incomeCategories.map { it.name })
        for (preset in DefaultCatalog.incomeCategories) {
            val expected = expectedIncome.getValue(preset.name)
            assertEquals(expected.first, preset.colorHex)
            assertEquals(expected.second, preset.cardBgHex)
            assertEquals(TxType.INCOME, preset.txType)
        }
    }

    @Test
    fun subcategoriesCoverPresetExpenseAndIncomeCategories() {
        assertEquals(
            listOf("早餐", "午餐", "晚餐", "夜宵", "零食", "饮料水果", "买菜原料", "油盐酱醋"),
            DefaultCatalog.subcategoriesFor("餐饮"),
        )
        assertEquals(listOf("地铁公交", "打车", "加油", "停车", "火车机票"), DefaultCatalog.subcategoriesFor("交通"))
        assertEquals(listOf("服饰", "数码", "日用", "美妆", "家居"), DefaultCatalog.subcategoriesFor("购物"))
        assertEquals(listOf("电影", "游戏", "运动", "聚会", "会员"), DefaultCatalog.subcategoriesFor("娱乐"))
        assertEquals(listOf("药品", "看病", "书籍", "课程"), DefaultCatalog.subcategoriesFor("医教"))
        assertEquals(listOf("房租", "水电煤", "物业", "宽带"), DefaultCatalog.subcategoriesFor("居家"))
        assertEquals(listOf("基本工资", "绩效", "补贴"), DefaultCatalog.subcategoriesFor("工资"))
        assertEquals(listOf("基本工资", "绩效", "补贴"), DefaultCatalog.subcategoriesFor(" 工资 "))
        assertTrue(DefaultCatalog.subcategoriesFor("不存在的分类").isEmpty())
        for (preset in DefaultCatalog.categories) {
            assertTrue(preset.name, DefaultCatalog.subcategoriesFor(preset.name).isNotEmpty())
        }
    }

    @Test
    fun accountTemplatesIncludeWalletsCashDebitAndZeroBalanceCredit() {
        val templates = DefaultCatalog.accountTemplates
        assertEquals(listOf("微信钱包", "支付宝", "现金", "储蓄卡", "信用卡"), templates.map { it.name })
        assertEquals(
            listOf(AccountType.EWALLET, AccountType.EWALLET, AccountType.CASH, AccountType.DEBIT, AccountType.CREDIT),
            templates.map { it.type },
        )
        assertTrue(templates.all { it.initialBalance == 0.0 })
        assertEquals("0.0", templates.last().initialBalance.toString())
    }
}
