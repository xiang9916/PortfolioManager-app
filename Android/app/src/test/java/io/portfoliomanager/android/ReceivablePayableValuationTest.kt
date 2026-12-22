package io.portfoliomanager.android

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.ValuationEngine
import io.portfoliomanager.android.ui.accountTypeLabel
import io.portfoliomanager.android.ui.accountTypeGlyph
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 应收/应付余额与净资产口径；全部为虚构 fixture。 */
class ReceivablePayableValuationTest {
    private val fx = mapOf("CNY" to 1.0, "USD" to 7.0)

    private fun account(
        id: Long,
        type: AccountType,
        initial: Double,
        currency: String = "CNY",
        include: Boolean = true,
        creditLimit: Double? = null,
    ) = Account(
        id = id,
        uuid = "fixture-account-$id",
        name = "虚构账户 $id",
        type = type,
        currency = currency,
        initialBalance = initial,
        includeInAssets = include,
        creditLimit = creditLimit,
        note = "虚构备注",
        dueDate = "2031-12-31",
    )

    private fun tx(
        id: Long,
        type: TxType,
        accountId: Long,
        amount: Double,
        targetId: Long? = null,
        targetAmount: Double? = null,
        currency: String = "CNY",
    ) = LedgerTransaction(
        id = id,
        uuid = "fixture-tx-$id",
        txType = type,
        accountId = accountId,
        toAccountId = targetId,
        amount = amount,
        currency = currency,
        toAmount = targetAmount,
        toCurrency = if (targetId != null) currency else null,
        date = "2031-02-01",
        timestampMillis = id,
    )

    @Test
    fun receivableUsesCashBalanceFormulaAndCountsInTotalAssets() {
        val accounts = listOf(
            account(1, AccountType.CASH, 500.0),
            account(2, AccountType.RECEIVABLE, 100.0),
            account(3, AccountType.RECEIVABLE, 20.0, currency = "USD", include = false),
        )
        val transactions = listOf(
            tx(1, TxType.INCOME, 2, 40.0),
            tx(2, TxType.EXPENSE, 2, 10.0),
            tx(3, TxType.TRANSFER, 1, 25.0, targetId = 2),
            tx(4, TxType.TRANSFER, 2, 5.0, targetId = 1),
            tx(5, TxType.INCOME, 3, 5.0, currency = "USD"),
        )
        val balances = ValuationEngine.accountBalances(accounts, transactions, fx)
        val receivable = balances.byAccountId(2)!!
        assertEquals(150.0, receivable.balance, 1e-9)
        assertEquals(150.0, receivable.balanceCny, 1e-9)
        assertNull(receivable.outstandingDebt)
        assertNull(receivable.availableCredit)
        assertEquals(25.0, balances.byAccountId(3)!!.balance, 1e-9)
        assertEquals(480.0, balances.byAccountId(1)!!.balance, 1e-9)

        val summary = ValuationEngine.netWorth(accounts, transactions, emptyList(), emptyList(), emptyMap(), fx)
        assertEquals(150.0, summary.receivableCny, 1e-9)
        assertEquals(630.0, summary.totalAssetsCny, 1e-9)
        assertEquals(0.0, summary.totalLiabilitiesCny, 1e-9)
        assertEquals(630.0, summary.netWorthCny, 1e-9)
    }

    @Test
    fun payableOutstandingDebtMatchesCreditAndReducesNetWorth() {
        val accounts = listOf(
            account(1, AccountType.CASH, 500.0),
            account(2, AccountType.CREDIT, -100.0, creditLimit = 1000.0),
            account(3, AccountType.PAYABLE, -200.0),
            account(4, AccountType.PAYABLE, 100.0),
            account(5, AccountType.PAYABLE, -80.0, include = false),
        )
        val transactions = listOf(
            tx(1, TxType.EXPENSE, 2, 20.0),
            tx(2, TxType.EXPENSE, 3, 50.0),
            tx(3, TxType.INCOME, 4, 30.0),
        )
        val balances = ValuationEngine.accountBalances(accounts, transactions, fx)
        assertEquals(120.0, balances.byAccountId(2)!!.outstandingDebt!!, 1e-9)
        assertEquals(250.0, balances.byAccountId(3)!!.outstandingDebt!!, 1e-9)
        assertEquals(250.0, balances.byAccountId(3)!!.outstandingDebtCny!!, 1e-9)
        assertNull(balances.byAccountId(3)!!.availableCredit)
        assertEquals(0.0, balances.byAccountId(4)!!.outstandingDebt!!, 1e-9)
        assertEquals(80.0, balances.byAccountId(5)!!.outstandingDebt!!, 1e-9)

        val summary = ValuationEngine.netWorth(accounts, transactions, emptyList(), emptyList(), emptyMap(), fx)
        assertEquals(500.0, summary.totalAssetsCny, 1e-9)
        assertEquals(250.0, summary.payableDebtCny, 1e-9)
        assertEquals(370.0, summary.totalLiabilitiesCny, 1e-9)
        assertEquals(370.0, summary.creditCardDebtCny, 1e-9)
        assertEquals(130.0, summary.netWorthCny, 1e-9)
        assertEquals(130.0, summary.netWorthDisplay, 1e-9)
    }

    @Test
    fun newAccountTypesHaveExplicitLabelsAndGlyphs() {
        assertEquals("应收", accountTypeLabel(AccountType.RECEIVABLE))
        assertEquals("应付", accountTypeLabel(AccountType.PAYABLE))
        assertEquals("收", accountTypeGlyph(AccountType.RECEIVABLE))
        assertEquals("付", accountTypeGlyph(AccountType.PAYABLE))
        val account = account(1, AccountType.RECEIVABLE, 0.0)
        assertEquals("", Account(1, "id", "n", AccountType.CASH, "CNY").note)
        assertEquals("", Account(1, "id", "n", AccountType.CASH, "CNY").dueDate)
        assertEquals("虚构备注", account.note)
    }
}
