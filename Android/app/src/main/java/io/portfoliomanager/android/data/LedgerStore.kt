package io.portfoliomanager.android.data

import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.DailyNavSnapshot
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.LedgerBook
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.PricePoint
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.domain.Subcategory
import io.portfoliomanager.android.domain.TxType

/** MainViewModel 所需的账本读写边界；生产实现为 LedgerRepository，JVM 单测可注入内存实现。 */
interface LedgerStore {
    fun close()
    fun loadSnapshot(): AppSnapshot
    fun setThemeId(themeId: String)
    fun setUiDensity(densityId: String)
    fun upsertAccount(account: Account): Long
    fun softDeleteAccount(accountId: Long, deletedAt: Long = System.currentTimeMillis()): Int
    fun upsertCategory(category: Category): Long
    fun addOrUpdateTransaction(transaction: LedgerTransaction): Long
    fun softDeleteTransaction(transactionId: Long, deletedAt: Long = System.currentTimeMillis()): Int
    fun upsertSecurityHolding(asset: Asset, holding: Holding, quote: Quote? = null): Long
    fun deleteSecurityHolding(assetKey: String): Int
    fun upsertQuote(quote: Quote): Long
    fun upsertFxRate(rate: FxRate): Long
    /** 批量写入历史日线（prices 表，UNIQUE(asset_key, date) 覆盖）。 */
    fun upsertPrices(points: List<PricePoint>) {}
    /** 记录/反算每日净值快照并返回按日期升序的全部快照；today < 2027-01-01 时不写入。 */
    fun recordAndBackfillDailyNav(today: String): List<DailyNavSnapshot> = loadSnapshot().dailyNavSnapshots
    /** 单个事务内批量写入行情、汇率，并按规则补齐资产名称；返回写入或更新的条目数。 */
    fun applyMarketSync(
        quotes: List<Quote>,
        fxRates: List<FxRate>,
        assetNames: Map<String, String> = emptyMap(),
    ): Int
    /** 行情刷新落库：额外写入抓到的历史日线，并按最新价兜底写入当日价格。 */
    fun applyMarketSyncWithPrices(
        quotes: List<Quote>,
        fxRates: List<FxRate>,
        assetNames: Map<String, String> = emptyMap(),
        prices: List<PricePoint> = emptyList(),
    ): Int {
        if (prices.isNotEmpty()) upsertPrices(prices)
        return applyMarketSync(quotes, fxRates, assetNames)
    }
    fun exportBackupJson(): String
    fun importBackupJson(
        jsonText: String,
        clearPortfolio: Boolean = false,
        clearLedger: Boolean = false,
    ): JsonImportReport
    fun exportTransactionsCsv(): String
    fun exportHoldingsCsv(): String
    fun importCsvBytes(bytes: ByteArray, defaultAccountId: Long): CsvImportReport
    fun importBudgetXlsxBytes(bytes: ByteArray, clearLedger: Boolean = false): XlsxImportReport
    /** 策略分组与手动排序能力；JVM 单测的轻量假存储可按需覆盖。 */
    fun saveStrategyGroup(group: StrategyGroup) { throw UnsupportedOperationException("saveStrategyGroup") }
    fun deleteStrategyGroup(id: String) { throw UnsupportedOperationException("deleteStrategyGroup") }
    fun reorderStrategyGroups(orderedIds: List<String>) {
        throw UnsupportedOperationException("reorderStrategyGroups")
    }
    fun assignAssetsToStrategyGroup(assetKeys: List<String>, groupId: String) {
        throw UnsupportedOperationException("assignAssetsToStrategyGroup")
    }
    fun reorderAccounts(orderedAccountIds: List<Long>) { throw UnsupportedOperationException("reorderAccounts") }
    fun reorderAssets(orderedAssetKeys: List<String>) { throw UnsupportedOperationException("reorderAssets") }
    /** 多币种独立账本管理。 */
    fun createBook(name: String, currency: String, copyCategoriesFromBookId: Long? = null): LedgerBook {
        throw UnsupportedOperationException("createBook")
    }
    fun renameBook(bookId: Long, newName: String) { throw UnsupportedOperationException("renameBook") }
    fun reorderBooks(orderedBookIds: List<Long>) { throw UnsupportedOperationException("reorderBooks") }
    fun deleteBook(bookId: Long) { throw UnsupportedOperationException("deleteBook") }
    fun setActiveBookId(bookId: Long) { throw UnsupportedOperationException("setActiveBookId") }
    /** 一级/二级分类管理。 */
    fun reorderCategories(bookId: Long, txType: TxType, orderedCategoryIds: List<Long>) {
        throw UnsupportedOperationException("reorderCategories")
    }
    fun softDeleteCategory(categoryId: Long) { throw UnsupportedOperationException("softDeleteCategory") }
    fun restoreDefaultCategories(bookId: Long, txType: TxType? = null) {
        throw UnsupportedOperationException("restoreDefaultCategories")
    }
    fun upsertSubcategory(subcategory: Subcategory): Long {
        throw UnsupportedOperationException("upsertSubcategory")
    }
    fun reorderSubcategories(categoryId: Long, orderedSubcategoryIds: List<Long>) {
        throw UnsupportedOperationException("reorderSubcategories")
    }
    fun softDeleteSubcategory(subcategoryId: Long) { throw UnsupportedOperationException("softDeleteSubcategory") }
    /** 跨策略分组原子移动资产。 */
    fun moveAssetToStrategyGroup(assetKey: String, targetGroupId: String, orderedAssetKeys: List<String>) {
        throw UnsupportedOperationException("moveAssetToStrategyGroup")
    }
    fun exportAssetOnlyJson(): ByteArray = throw UnsupportedOperationException("exportAssetOnlyJson")
    fun overwriteAssetsFromSyncJson(bytes: ByteArray, createAutoBackup: Boolean = true): AssetSyncPreview =
        throw UnsupportedOperationException("overwriteAssetsFromSyncJson")
}
