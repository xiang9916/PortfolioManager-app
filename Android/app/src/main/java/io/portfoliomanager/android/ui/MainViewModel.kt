package io.portfoliomanager.android.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Immutable
import io.portfoliomanager.android.BuildConfig
import io.portfoliomanager.android.data.AppSnapshot
import io.portfoliomanager.android.data.AssetSyncPreview
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.JsonImportReport
import io.portfoliomanager.android.data.LanSyncClient
import io.portfoliomanager.android.data.LanSyncQrPayload
import io.portfoliomanager.android.data.LedgerStore
import io.portfoliomanager.android.data.PortfolioBackupCodec
import io.portfoliomanager.android.data.UpdateCache
import io.portfoliomanager.android.data.UpdateCheckOutcome
import io.portfoliomanager.android.data.UpdateChecker
import io.portfoliomanager.android.data.UpdateSource
import io.portfoliomanager.android.data.VersionComparator
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.data.market.AssetLookupResult
import io.portfoliomanager.android.data.market.MarketDataClient
import io.portfoliomanager.android.data.market.MarketDataSyncService
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountBalances
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetIdentity
import io.portfoliomanager.android.domain.AssetTicker
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.CategoryPeriodTotal
import io.portfoliomanager.android.domain.DailyNavSnapshot
import io.portfoliomanager.android.domain.DaySummary
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.FIRST_DAILY_NAV_SNAPSHOT_DATE
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.HomePeriod
import io.portfoliomanager.android.domain.LedgerBook
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.MonthlySummary
import io.portfoliomanager.android.domain.NetWorthSummary
import io.portfoliomanager.android.domain.PricePoint
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.SecuritiesValuation
import io.portfoliomanager.android.domain.StrategyGroup
import io.portfoliomanager.android.domain.Subcategory
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
import io.portfoliomanager.android.domain.UiDensity
import io.portfoliomanager.android.domain.ValuationEngine
import io.portfoliomanager.android.ui.theme.LedgerThemePreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** 明细页视图：记录（日历 + 流水）与报表（走势 + 类别）。 */
enum class DetailsSubTab { RECORDS, CHARTS }

/** 空快照：首帧加载前使用，所有派生估值为零值。 */
fun emptySnapshot(): AppSnapshot = AppSnapshot(
    accounts = emptyList(),
    categories = emptyList(),
    transactions = emptyList(),
    assets = emptyList(),
    holdings = emptyList(),
    fxRates = emptyList(),
    quotes = emptyList(),
    syncMeta = SyncMeta(deviceId = ""),
)

/** 不可变派生索引：同一快照数据 + 展示偏好的估值结果只算一次，随状态 copy 引用继承。 */
@Immutable
data class SnapshotDerivedIndex(
    val fxRates: Map<String, Double>,
    val normalizedFxRates: Map<String, Double>,
    val activeAccounts: List<Account>,
    val archivedAccounts: List<Account>,
    val allActiveAccounts: List<Account>,
    val activeCategories: List<Category>,
    val activeTransactions: List<LedgerTransaction>,
    val activeBook: LedgerBook,
    val activeBookCategories: List<Category>,
    val allCategoriesById: Map<Long, Category>,
    val subcategoriesByCategoryId: Map<Long, List<Subcategory>>,
    val activeBookTransactions: List<LedgerTransaction>,
    val globalTransfers: List<LedgerTransaction>,
    val accountsById: Map<Long, Account>,
    val categoriesById: Map<Long, Category>,
    val assetsByKey: Map<String, Asset>,
    val holdingsByKey: Map<String, Holding>,
    val quotesByKey: Map<String, Quote>,
    val netWorthCurrency: String,
    val netWorthSummary: NetWorthSummary,
    val monthlyYearMonth: String,
    val monthlyStats: MonthlySummary,
    val homePeriod: HomePeriod,
    val homeAnchorDate: String,
    val homeCategoryTotals: List<CategoryPeriodTotal>,
    val homeExpenseTotalCny: Double,
    val homeIncomeTotalCny: Double,
    val missingFxCurrencies: Set<String>,
    val sourceSnapshot: AppSnapshot,
) {
    /** 只有七张业务表的引用真正变化才失效；syncMeta（主题等）变化可复用全部估值缓存。 */
    fun matchesSnapshotData(snapshot: AppSnapshot): Boolean =
        sourceSnapshot.accounts === snapshot.accounts &&
            sourceSnapshot.categories === snapshot.categories &&
            sourceSnapshot.transactions === snapshot.transactions &&
            sourceSnapshot.assets === snapshot.assets &&
            sourceSnapshot.holdings === snapshot.holdings &&
            sourceSnapshot.fxRates === snapshot.fxRates &&
            sourceSnapshot.quotes === snapshot.quotes &&
            sourceSnapshot.books === snapshot.books &&
            sourceSnapshot.subcategories === snapshot.subcategories &&
            activeBook.id == resolveActiveBook(snapshot).id

    fun matchesPrefs(
        displayCurrency: String,
        selectedYearMonth: String,
        homePeriod: HomePeriod,
        homeAnchorDate: String,
    ): Boolean =
        netWorthCurrency == normalizeCurrencyKey(displayCurrency) &&
            monthlyYearMonth == selectedYearMonth &&
            this.homePeriod == homePeriod &&
            this.homeAnchorDate == homeAnchorDate

    fun matches(
        snapshot: AppSnapshot,
        displayCurrency: String,
        selectedYearMonth: String,
        homePeriod: HomePeriod,
        homeAnchorDate: String,
    ): Boolean = matchesSnapshotData(snapshot) &&
        matchesPrefs(displayCurrency, selectedYearMonth, homePeriod, homeAnchorDate)

    companion object {
        /**
         * 精准派生：快照业务数据不变时只算偏好变化的受影响项；其余列表、map 与估值保持原引用。
         * 传入 previous 可在 UI 线程 copy 的兜底路径中仍避免重复计算无关项。
         */
        fun derive(
            snapshot: AppSnapshot,
            displayCurrency: String,
            selectedYearMonth: String,
            homePeriod: HomePeriod,
            homeAnchorDate: String,
            previous: SnapshotDerivedIndex? = null,
        ): SnapshotDerivedIndex {
            val currencyKey = normalizeCurrencyKey(displayCurrency)
            if (previous != null && previous.matchesSnapshotData(snapshot)) {
                val sameNetWorth = previous.netWorthCurrency == currencyKey
                val sameMonthly = previous.monthlyYearMonth == selectedYearMonth
                val sameHome = previous.homePeriod == homePeriod && previous.homeAnchorDate == homeAnchorDate
                if (sameNetWorth && sameMonthly && sameHome) return previous
                val netWorth = if (sameNetWorth) {
                    previous.netWorthSummary
                } else {
                    ValuationEngine.netWorthNormalized(
                        accounts = snapshot.accounts,
                        transactions = snapshot.transactions,
                        holdings = snapshot.holdings,
                        assets = snapshot.assets,
                        quotes = previous.quotesByKey,
                        normalizedFxRates = previous.normalizedFxRates,
                        displayCurrency = currencyKey,
                    )
                }
                val monthly = if (sameMonthly) {
                    previous.monthlyStats
                } else {
                    val yearMonth = runCatching { YearMonth.parse(selectedYearMonth) }.getOrDefault(YearMonth.now())
                    ValuationEngine.monthlySummaryNormalized(
                        transactions = previous.activeBookTransactions,
                        categories = snapshot.categories,
                        year = yearMonth.year,
                        month = yearMonth.monthValue,
                        normalizedFxRates = previous.normalizedFxRates,
                        bookId = previous.activeBook.id,
                    )
                }
                val home = if (sameHome) {
                    previous.homeCategoryTotals
                } else {
                    ValuationEngine.computeCategoryTotalsForPeriodNormalized(
                        period = homePeriod,
                        anchorDate = homeAnchorDate,
                        categories = previous.activeBookCategories,
                        transactions = previous.activeBookTransactions,
                        normalizedFxRates = previous.normalizedFxRates,
                        bookId = previous.activeBook.id,
                    )
                }
                val missingFx = if (netWorth === previous.netWorthSummary && monthly === previous.monthlyStats) {
                    previous.missingFxCurrencies
                } else {
                    (netWorth.missingFxCurrencies + monthly.missingFxCurrencies).toSet()
                }
                return previous.copy(
                    netWorthCurrency = currencyKey,
                    netWorthSummary = netWorth,
                    monthlyYearMonth = selectedYearMonth,
                    monthlyStats = monthly,
                    homePeriod = homePeriod,
                    homeAnchorDate = homeAnchorDate,
                    homeCategoryTotals = home,
                    homeExpenseTotalCny = home.filter { it.category.txType == TxType.EXPENSE }.sumOf { it.amountCny },
                    homeIncomeTotalCny = home.filter { it.category.txType == TxType.INCOME }.sumOf { it.amountCny },
                    missingFxCurrencies = missingFx,
                    sourceSnapshot = snapshot,
                )
            }

            val fxRates = DefaultCatalog.fxRatesWithOverrides(snapshot.fxRates)
            val normalizedFxRates = ValuationEngine.normalizeFxRates(fxRates)
            val allActiveAccounts = snapshot.accounts.filter { it.deletedAt == null }
            val activeAccounts = allActiveAccounts.filter { !it.archived }
            val archivedAccounts = allActiveAccounts.filter { it.archived }
            val activeCategories = snapshot.categories.filter { it.deletedAt == null }
            val activeTransactions = snapshot.transactions.filter { it.deletedAt == null }
            val activeBook = resolveActiveBook(snapshot)
            val activeBookCategories = snapshot.categories
                .filter { it.deletedAt == null && it.bookId == activeBook.id }
                .sortedWith(compareBy({ it.sortOrder }, { it.id }))
            val allCategoriesById = snapshot.categories.associateBy { it.id }
            val subcategoriesByCategoryId = snapshot.subcategories
                .filter { it.deletedAt == null }
                .groupBy { it.categoryId }
                .mapValues { (_, list) -> list.sortedWith(compareBy({ it.sortOrder }, { it.id })) }
            val activeBookTransactions = snapshot.transactions.filter {
                it.deletedAt == null && it.txType != TxType.TRANSFER && it.bookId == activeBook.id
            }
            val globalTransfers = snapshot.transactions
                .filter { it.deletedAt == null && it.txType == TxType.TRANSFER }
                .sortedWith(compareByDescending<LedgerTransaction> { it.date }.thenByDescending { it.timestampMillis })
            val accountsById = snapshot.accounts.associateBy { it.id }
            val categoriesById = snapshot.categories.associateBy { it.id }
            val assetsByKey = snapshot.assets.associateBy { it.key }
            val holdingsByKey = snapshot.holdings.associateBy { it.assetKey }
            val quotesByKey = snapshot.quotes.associateBy { it.symbol }
            val netWorth = ValuationEngine.netWorthNormalized(
                accounts = snapshot.accounts,
                transactions = snapshot.transactions,
                holdings = snapshot.holdings,
                assets = snapshot.assets,
                quotes = quotesByKey,
                normalizedFxRates = normalizedFxRates,
                displayCurrency = currencyKey,
            )
            val yearMonth = runCatching { YearMonth.parse(selectedYearMonth) }.getOrDefault(YearMonth.now())
            val monthly = ValuationEngine.monthlySummaryNormalized(
                transactions = activeBookTransactions,
                categories = snapshot.categories,
                year = yearMonth.year,
                month = yearMonth.monthValue,
                normalizedFxRates = normalizedFxRates,
                bookId = activeBook.id,
            )
            val home = ValuationEngine.computeCategoryTotalsForPeriodNormalized(
                period = homePeriod,
                anchorDate = homeAnchorDate,
                categories = activeBookCategories,
                transactions = activeBookTransactions,
                normalizedFxRates = normalizedFxRates,
                bookId = activeBook.id,
            )
            return SnapshotDerivedIndex(
                fxRates = fxRates,
                normalizedFxRates = normalizedFxRates,
                activeAccounts = activeAccounts,
                archivedAccounts = archivedAccounts,
                allActiveAccounts = allActiveAccounts,
                activeCategories = activeCategories,
                activeTransactions = activeTransactions,
                activeBook = activeBook,
                activeBookCategories = activeBookCategories,
                allCategoriesById = allCategoriesById,
                subcategoriesByCategoryId = subcategoriesByCategoryId,
                activeBookTransactions = activeBookTransactions,
                globalTransfers = globalTransfers,
                accountsById = accountsById,
                categoriesById = categoriesById,
                assetsByKey = assetsByKey,
                holdingsByKey = holdingsByKey,
                quotesByKey = quotesByKey,
                netWorthCurrency = currencyKey,
                netWorthSummary = netWorth,
                monthlyYearMonth = selectedYearMonth,
                monthlyStats = monthly,
                homePeriod = homePeriod,
                homeAnchorDate = homeAnchorDate,
                homeCategoryTotals = home,
                homeExpenseTotalCny = home.filter { it.category.txType == TxType.EXPENSE }.sumOf { it.amountCny },
                homeIncomeTotalCny = home.filter { it.category.txType == TxType.INCOME }.sumOf { it.amountCny },
                missingFxCurrencies = (netWorth.missingFxCurrencies + monthly.missingFxCurrencies).toSet(),
                sourceSnapshot = snapshot,
            )
        }
    }
}

/** 应用更新检查状态：检查中 / 是否有新版本 / 最新 tag 与来源 / 提示文案。 */
@Immutable
data class UpdateUiState(
    val checking: Boolean = false,
    val available: Boolean = false,
    val latestTag: String? = null,
    val latestSource: UpdateSource? = null,
    val releaseUrl: String? = null,
    val releaseName: String? = null,
    val message: String? = null,
    val errorMessage: String? = null,
) {
    val hasUpdate: Boolean get() = available
    val updateAvailable: Boolean get() = available
    val latestVersion: String? get() = latestTag
}

/** 由快照与展示偏好唯一派生全部 UI 状态；所有重计算由不可变派生索引预先承载。 */
@Immutable
data class MainUiState(
    val snapshot: AppSnapshot = emptySnapshot(),
    val displayCurrency: String = "CNY",
    val selectedYearMonth: String = YearMonth.now().toString(),
    val selectedCalendarDate: String? = LocalDate.now().toString(),
    val homePeriod: HomePeriod = HomePeriod.MONTH,
    val homeAnchorDate: String = LocalDate.now().toString(),
    val privacyMasked: Boolean = false,
    val searchQuery: String = "",
    val detailsSubTab: DetailsSubTab = DetailsSubTab.RECORDS,
    val todayDate: String = LocalDate.now().toString(),
    val loading: Boolean = false,
    val syncingMarket: Boolean = false,
    val snackbarMessage: String? = null,
    val errorMessage: String? = null,
    /** 局域网同步：最近一次从 Mac 拉取的资产摘要（等待用户确认覆盖）。 */
    val lanSyncPreview: AssetSyncPreview? = null,
    val lanSyncBusy: Boolean = false,
    /** 应用更新检查状态（UpdateChecker / UpdateCache）。 */
    val updateState: UpdateUiState = UpdateUiState(),
    /** 预先在后台（或构造时）算好的派生索引；UI-only copy 直接继承同一引用。 */
    val derivedIndex: SnapshotDerivedIndex = SnapshotDerivedIndex.derive(
        snapshot = snapshot,
        displayCurrency = displayCurrency,
        selectedYearMonth = selectedYearMonth,
        homePeriod = homePeriod,
        homeAnchorDate = homeAnchorDate,
    ),
) {
    /** 兼容外部直接 copy：仅当传入索引与当前快照/偏好不匹配时，按受影响项精准补齐。 */
    private val activeDerivedIndex: SnapshotDerivedIndex =
        derivedIndex.takeIf {
            it.matches(snapshot, displayCurrency, selectedYearMonth, homePeriod, homeAnchorDate)
        } ?: SnapshotDerivedIndex.derive(
            snapshot = snapshot,
            displayCurrency = displayCurrency,
            selectedYearMonth = selectedYearMonth,
            homePeriod = homePeriod,
            homeAnchorDate = homeAnchorDate,
            previous = derivedIndex,
        )

    val fxRates: Map<String, Double> get() = activeDerivedIndex.fxRates
    val normalizedFxRates: Map<String, Double> get() = activeDerivedIndex.normalizedFxRates
    val activeAccounts: List<Account> get() = activeDerivedIndex.activeAccounts
    val archivedAccounts: List<Account> get() = activeDerivedIndex.archivedAccounts
    val allActiveAccounts: List<Account> get() = activeDerivedIndex.allActiveAccounts
    val activeCategories: List<Category> get() = activeDerivedIndex.activeCategories
    val activeTransactions: List<LedgerTransaction> get() = activeDerivedIndex.activeTransactions
    /** 活跃账本（按 sortOrder 排序）。 */
    val books: List<LedgerBook>
        get() = snapshot.books.filter { it.deletedAt == null }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    /** 当前账本；来自 syncMeta.activeBookId，回退首个活跃账本。 */
    val activeBook: LedgerBook get() = activeDerivedIndex.activeBook
    val activeBookCategories: List<Category> get() = activeDerivedIndex.activeBookCategories
    val allCategoriesById: Map<Long, Category> get() = activeDerivedIndex.allCategoriesById
    val subcategoriesByCategoryId: Map<Long, List<Subcategory>> get() = activeDerivedIndex.subcategoriesByCategoryId
    val activeBookTransactions: List<LedgerTransaction> get() = activeDerivedIndex.activeBookTransactions
    val globalTransfers: List<LedgerTransaction> get() = activeDerivedIndex.globalTransfers
    val accountsById: Map<Long, Account> get() = activeDerivedIndex.accountsById
    val categoriesById: Map<Long, Category> get() = activeDerivedIndex.categoriesById
    val assetsByKey: Map<String, Asset> get() = activeDerivedIndex.assetsByKey
    val holdingsByKey: Map<String, Holding> get() = activeDerivedIndex.holdingsByKey
    val quotesByKey: Map<String, Quote> get() = activeDerivedIndex.quotesByKey

    /** 总净资产汇总（展示币种净资产 + 证券持仓估值 + 账户余额）。 */
    val netWorthSummary: NetWorthSummary get() = activeDerivedIndex.netWorthSummary
    /** 当前策略分组（默认分组始终存在）。 */
    val strategyGroups: List<StrategyGroup> get() = snapshot.strategyGroups
    val accountBalances: AccountBalances get() = netWorthSummary.accountBalances
    val portfolioValuation: SecuritiesValuation get() = netWorthSummary.securities
    val monthlyStats: MonthlySummary get() = activeDerivedIndex.monthlyStats
    val calendarDayMap: Map<String, DaySummary> get() = monthlyStats.daily

    /** 主页 3 列分类卡片数据：按 homePeriod + homeAnchorDate 汇总。 */
    val homeCategoryTotals: List<CategoryPeriodTotal> get() = activeDerivedIndex.homeCategoryTotals

    /** 主页当前周期支出合计（CNY）。 */
    val homeExpenseTotalCny: Double get() = activeDerivedIndex.homeExpenseTotalCny

    /** 主页当前周期收入合计（CNY）。 */
    val homeIncomeTotalCny: Double get() = activeDerivedIndex.homeIncomeTotalCny

    /** 现金 + 储蓄 + 电子钱包 + 证券账户现金，全部折 CNY。 */
    val totalCashCny: Double get() =
        netWorthSummary.cashCny + netWorthSummary.savingsCny +
            netWorthSummary.eWalletCny + netWorthSummary.brokerageCashCny

    /** 应收账户余额（折 CNY）。 */
    val totalReceivableCny: Double get() = netWorthSummary.receivableCny

    /** 总负债（信用卡欠款 + 应付欠款，折 CNY）。 */
    val totalDebtCny: Double get() = netWorthSummary.totalLiabilitiesCny

    /** 任意涉及的币种缺汇率时提示，按 1:1 估算。 */
    val missingFxCurrencies: Set<String> get() = activeDerivedIndex.missingFxCurrencies

    /** 当前选中日期（仅当属于所选月份）。 */
    val selectedDate: String?
        get() = selectedCalendarDate?.takeIf { it.startsWith("$selectedYearMonth-") }

    val displayCurrencySymbol: String get() = currencyPrefix(displayCurrency).trim()

    /** 把 CNY 金额折成当前展示币种。 */
    fun convertFromCny(amountCny: Double): Double =
        ValuationEngine.convertNormalized(amountCny, "CNY", displayCurrency, normalizedFxRates).amount

    /** 展示币种金额文案（去多余尾零）。 */
    fun displayMoney(amountCny: Double, signed: Boolean = false): String =
        formatTrimMoney(convertFromCny(amountCny), displayCurrency, signed)

    /** 展示币种紧凑金额文案。 */
    fun displayPlainMoney(amountCny: Double): String =
        formatPlainTrimMoney(convertFromCny(amountCny), displayCurrency)

    /** 把 CNY 金额折算为当前账本主币种。 */
    fun convertFromCnyToBook(amountCny: Double): Double =
        ValuationEngine.convertNormalized(amountCny, "CNY", activeBook.currency, normalizedFxRates).amount

    /** 当前账本主币种金额文案（去多余尾零）。 */
    fun bookMoney(amountCny: Double, signed: Boolean = false): String =
        formatTrimMoney(convertFromCnyToBook(amountCny), activeBook.currency, signed)

    /** 当前账本主币种紧凑金额文案。 */
    fun bookPlainMoney(amountCny: Double): String =
        formatPlainTrimMoney(convertFromCnyToBook(amountCny), activeBook.currency)
}

private fun resolveActiveBook(snapshot: AppSnapshot): LedgerBook {
    val activeBooks = snapshot.books
        .filter { it.deletedAt == null }
        .sortedWith(compareBy({ it.sortOrder }, { it.id }))
    return activeBooks.firstOrNull { it.id == snapshot.syncMeta.activeBookId }
        ?: activeBooks.firstOrNull()
        ?: LedgerBook(
            id = 1L,
            uuid = LedgerBook.DEFAULT_UUID,
            name = LedgerBook.DEFAULT_NAME,
            currency = LedgerBook.DEFAULT_CURRENCY,
            sortOrder = 0,
        )
}

private fun normalizeCurrencyKey(code: String): String =
    code.trim().uppercase(Locale.ROOT).ifEmpty { "CNY" }

/**
 * 轻量状态管理：持有 LedgerStore（生产为 LedgerRepository），全部 DB 读写都在单线程执行器上串行执行，
 * 估值派生也在执行器内预先完成，结果回主线程写入 [state]。不依赖 ViewModel/Hilt 等外部库。
 */
class MainViewModel(
    private val repository: LedgerStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val today: () -> String = { LocalDate.now().toString() },
    private val marketClient: MarketDataClient = MarketDataSyncService(),
    private val updateChecker: UpdateChecker? = null,
    private val updateCache: UpdateCache? = null,
    private val currentVersion: String = BuildConfig.VERSION_NAME,
) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "portfolio-ledger-db").apply { isDaemon = true }
    }
    private val networkExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "portfolio-market-sync").apply { isDaemon = true }
    }
    private val mainHandler: Handler? = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()
    val uiState: StateFlow<MainUiState> get() = state
    @Volatile
    private var closed: Boolean = false
    @Volatile
    private var pendingLanSyncBytes: ByteArray? = null
    @Volatile
    private var pendingLanSyncPayload: LanSyncQrPayload? = null

    private fun initialState(): MainUiState {
        val todayKey = today()
        val monthKey = runCatching { YearMonth.from(LocalDate.parse(todayKey)) }.getOrDefault(YearMonth.now()).toString()
        return MainUiState(
            selectedYearMonth = monthKey,
            selectedCalendarDate = todayKey,
            homeAnchorDate = todayKey,
            todayDate = todayKey,
            updateState = initialUpdateState(),
        )
    }

    private fun initialUpdateState(): UpdateUiState {
        val cachedTag = updateCache?.latestTag
        val cachedSource = updateCache?.latestSource
        return UpdateUiState(
            available = cachedTag != null && VersionComparator.compare(currentVersion, cachedTag) < 0,
            latestTag = cachedTag,
            latestSource = cachedSource,
        )
    }

    init {
        refresh()
        if (updateChecker != null) checkForUpdates(manual = false)
    }

    /** 释放后台线程与数据库连接：先拒绝新回调，再把关闭排到 IO 队列尾部，短等待不阻塞主线程。 */
    fun close() {
        if (closed) return
        closed = true
        runCatching { mainHandler?.removeCallbacksAndMessages(null) }
        runCatching { networkExecutor.shutdownNow() }
        val closeTask = Runnable { runCatching { repository.close() } }
        val queued = runCatching { executor.execute(closeTask) }.isSuccess
        runCatching { executor.shutdown() }
        if (!queued) {
            runCatching { closeTask.run() }
        }
        runCatching { executor.awaitTermination(CLOSE_WAIT_MILLIS, TimeUnit.MILLISECONDS) }
    }

    // ---- 状态派生与提示 ----

    private data class DerivedPreferences(
        val displayCurrency: String,
        val selectedYearMonth: String,
        val homePeriod: HomePeriod,
        val homeAnchorDate: String,
    ) {
        companion object {
            fun from(state: MainUiState) = DerivedPreferences(
                displayCurrency = state.displayCurrency,
                selectedYearMonth = state.selectedYearMonth,
                homePeriod = state.homePeriod,
                homeAnchorDate = state.homeAnchorDate,
            )
        }
    }

    /** 如果排队期间偏好又变了，只按最新偏好补算其受影响项；正常路径不会进入主线程重算。 */
    private fun alignedDerived(
        snapshot: AppSnapshot,
        precomputed: SnapshotDerivedIndex,
        latest: MainUiState,
    ): SnapshotDerivedIndex = if (
        precomputed.matches(
            snapshot,
            latest.displayCurrency,
            latest.selectedYearMonth,
            latest.homePeriod,
            latest.homeAnchorDate,
        )
    ) {
        precomputed
    } else {
        SnapshotDerivedIndex.derive(
            snapshot = snapshot,
            displayCurrency = latest.displayCurrency,
            selectedYearMonth = latest.selectedYearMonth,
            homePeriod = latest.homePeriod,
            homeAnchorDate = latest.homeAnchorDate,
            previous = precomputed,
        )
    }

    private fun derivedFor(
        state: MainUiState,
        displayCurrency: String = state.displayCurrency,
        selectedYearMonth: String = state.selectedYearMonth,
        homePeriod: HomePeriod = state.homePeriod,
        homeAnchorDate: String = state.homeAnchorDate,
    ): SnapshotDerivedIndex = SnapshotDerivedIndex.derive(
        snapshot = state.snapshot,
        displayCurrency = displayCurrency,
        selectedYearMonth = selectedYearMonth,
        homePeriod = homePeriod,
        homeAnchorDate = homeAnchorDate,
        previous = state.derivedIndex,
    )

    private fun post(block: () -> Unit) {
        if (closed) return
        val handler = mainHandler
        if (handler == null) block() else handler.post { if (!closed) block() }
    }

    private fun reportError(message: String) {
        if (!closed) _state.value = _state.value.copy(errorMessage = message)
    }

    private fun <T> rejected(message: String, onDone: ((Result<T>) -> Unit)?): Boolean {
        reportError(message)
        onDone?.invoke(Result.failure(IllegalArgumentException(message)))
        return true
    }

    /** 主线程可直接调用的提示入口（Activity 的 SAF 回调使用）。 */
    fun postMessage(text: String) {
        if (!closed) _state.value = _state.value.copy(snackbarMessage = text, errorMessage = null)
    }

    fun postError(text: String) { reportError(text) }

    fun clearMessage() {
        _state.value = _state.value.copy(snackbarMessage = null)
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    // ---- 读取与筛选 ----

    /** 2027-01-01 前零写入；之后记录今日并补齐漏记日，返回最新快照列表。 */
    private fun recordDailyNav(): List<DailyNavSnapshot>? {
        val day = today()
        if (day < FIRST_DAILY_NAV_SNAPSHOT_DATE) return null
        return repository.recordAndBackfillDailyNav(day)
    }

    private fun loadSnapshotWithDailyNav(): AppSnapshot {
        val recorded = recordDailyNav()
        val loaded = repository.loadSnapshot()
        return if (recorded != null) loaded.copy(dailyNavSnapshots = recorded) else loaded
    }

    /** 重新从本地 SQLite 加载全部快照；派生索引与估值在后台执行器内一次算好再回主线程。 */
    fun refresh() {
        if (closed) return
        val current = _state.value
        val prefs = DerivedPreferences.from(current)
        val previous = current.derivedIndex
        _state.value = current.copy(loading = true, errorMessage = null)
        executor.execute {
            val outcome = runCatching {
                val snapshot = loadSnapshotWithDailyNav()
                val derived = SnapshotDerivedIndex.derive(
                    snapshot = snapshot,
                    displayCurrency = prefs.displayCurrency,
                    selectedYearMonth = prefs.selectedYearMonth,
                    homePeriod = prefs.homePeriod,
                    homeAnchorDate = prefs.homeAnchorDate,
                    previous = previous,
                )
                snapshot to derived
            }
            post {
                outcome.onSuccess { (snapshot, derived) ->
                    val latest = _state.value
                    _state.value = latest.copy(
                        snapshot = snapshot,
                        loading = false,
                        errorMessage = null,
                        derivedIndex = alignedDerived(snapshot, derived, latest),
                    )
                }.onFailure { error ->
                    val latest = _state.value
                    _state.value = latest.copy(
                        loading = false,
                        errorMessage = "读取本地数据失败：${error.userFacingMessage()}",
                    )
                }
            }
        }
    }

    /** 切换展示币种（仅限内置七种常用币种）；只重算净资产这一项。 */
    fun setDisplayCurrency(code: String) {
        val normalized = code.trim().uppercase(Locale.ROOT)
        if (DefaultCatalog.currencies.none { it.code == normalized }) {
            reportError("暂不支持展示币种：$code")
            return
        }
        val current = _state.value
        if (current.displayCurrency == normalized) return
        _state.value = current.copy(
            displayCurrency = normalized,
            derivedIndex = derivedFor(current, displayCurrency = normalized),
        )
    }

    // ---- 主页周期与隐私遮罩 ----

    fun setHomePeriod(period: HomePeriod) {
        val current = _state.value
        if (current.homePeriod == period) return
        _state.value = current.copy(
            homePeriod = period,
            derivedIndex = derivedFor(current, homePeriod = period),
        )
    }

    /** 点击主页中央文案：今天 → 本月 → 今年 循环。 */
    fun cycleHomePeriod() {
        val next = when (_state.value.homePeriod) {
            HomePeriod.DAY -> HomePeriod.MONTH
            HomePeriod.MONTH -> HomePeriod.YEAR
            HomePeriod.YEAR -> HomePeriod.DAY
        }
        setHomePeriod(next)
    }

    /** 按当前周期平移主页锚定日期：日 +N 天、月 +N 月、年 +N 年。 */
    fun shiftHomeAnchor(delta: Long) {
        val current = _state.value
        val anchor = runCatching { LocalDate.parse(current.homeAnchorDate) }.getOrNull()
            ?: runCatching { LocalDate.parse(today()) }.getOrNull()
            ?: return
        val target = when (current.homePeriod) {
            HomePeriod.DAY -> anchor.plusDays(delta)
            HomePeriod.MONTH -> anchor.plusMonths(delta)
            HomePeriod.YEAR -> anchor.plusYears(delta)
        }.toString()
        if (target == current.homeAnchorDate) return
        _state.value = current.copy(
            homeAnchorDate = target,
            derivedIndex = derivedFor(current, homeAnchorDate = target),
        )
    }

    fun setHomeAnchorToday() {
        val current = _state.value
        val target = today()
        if (target == current.homeAnchorDate) return
        _state.value = current.copy(
            homeAnchorDate = target,
            derivedIndex = derivedFor(current, homeAnchorDate = target),
        )
    }

    fun togglePrivacyMasked() {
        _state.value = _state.value.copy(privacyMasked = !_state.value.privacyMasked)
    }

    fun setSearchQuery(query: String) {
        _state.value = _state.value.copy(searchQuery = query)
    }

    fun setDetailsSubTab(tab: DetailsSubTab) {
        _state.value = _state.value.copy(detailsSubTab = tab)
    }

    /** 乐观切换外观：立即复用除 syncMeta 外的全部缓存，后台只写 theme_id，不重读八张表。 */
    fun setThemePreset(themeId: String) {
        val preset = LedgerThemePreset.entries.firstOrNull { it.id == themeId.trim() }
        if (preset == null) {
            reportError("未知外观主题：$themeId")
            return
        }
        val current = _state.value
        val previousThemeId = current.snapshot.syncMeta.themeId
        if (previousThemeId != preset.id) {
            _state.value = current.copy(
                snapshot = current.snapshot.copy(
                    syncMeta = current.snapshot.syncMeta.copy(themeId = preset.id),
                ),
                errorMessage = null,
            )
        }
        if (closed) return
        runCatching {
            executor.execute {
                val outcome = runCatching { repository.setThemeId(preset.id) }
                outcome.onFailure { error ->
                    post {
                        val latest = _state.value
                        val revert = latest.snapshot.syncMeta.themeId == preset.id
                        _state.value = latest.copy(
                            snapshot = if (revert) {
                                latest.snapshot.copy(
                                    syncMeta = latest.snapshot.syncMeta.copy(themeId = previousThemeId),
                                )
                            } else {
                                latest.snapshot
                            },
                            errorMessage = "保存外观主题失败：${error.userFacingMessage()}",
                        )
                    }
                }
            }
        }
    }

    /** 乐观切换显示密度：立即复用现有缓存，后台只写 ui_density，不重读八张表。 */
    fun setUiDensity(densityId: String) {
        val density = UiDensity.entries.firstOrNull { it.id == densityId.trim() }
        if (density == null) {
            reportError("未知显示密度：$densityId")
            return
        }
        val current = _state.value
        val previousDensity = current.snapshot.syncMeta.uiDensity
        if (previousDensity != density.id) {
            _state.value = current.copy(
                snapshot = current.snapshot.copy(
                    syncMeta = current.snapshot.syncMeta.copy(uiDensity = density.id),
                ),
                errorMessage = null,
            )
        }
        if (closed) return
        runCatching {
            executor.execute {
                val outcome = runCatching { repository.setUiDensity(density.id) }
                outcome.onFailure { error ->
                    post {
                        val latest = _state.value
                        val revert = latest.snapshot.syncMeta.uiDensity == density.id
                        _state.value = latest.copy(
                            snapshot = if (revert) {
                                latest.snapshot.copy(
                                    syncMeta = latest.snapshot.syncMeta.copy(uiDensity = previousDensity),
                                )
                            } else {
                                latest.snapshot
                            },
                            errorMessage = "保存显示密度失败：${error.userFacingMessage()}",
                        )
                    }
                }
            }
        }
    }

    /** 按月切换；切换月份时清空选中日期避免跨月残留旧筛选；只重算月度统计。 */
    fun shiftMonth(delta: Long) {
        val current = _state.value
        val month = runCatching { YearMonth.parse(current.selectedYearMonth) }.getOrDefault(YearMonth.now())
        val target = month.plusMonths(delta)
        val key = target.toString()
        if (key == current.selectedYearMonth) return
        _state.value = current.copy(
            selectedYearMonth = key,
            selectedCalendarDate = null,
            derivedIndex = derivedFor(current, selectedYearMonth = key),
        )
    }

    /** 选中日历日期；仅接受所选月份内的合法 YYYY-MM-DD，纯 UI 字段不触发估值重算。 */
    fun selectCalendarDate(date: String?) {
        if (date == null) {
            _state.value = _state.value.copy(selectedCalendarDate = null)
            return
        }
        val normalized = date.trim()
        if (!isValidDate(normalized) || !normalized.startsWith("${_state.value.selectedYearMonth}-")) {
            reportError("日期不在当前月份：$date")
            return
        }
        _state.value = _state.value.copy(selectedCalendarDate = normalized)
    }

    // ---- 通用写操作：后台落库 + 重读快照 + 预计算派生索引，再回主线程通知 ----

    private fun <T> submit(
        successMessage: ((T) -> String)? = null,
        onDone: ((Result<T>) -> Unit)? = null,
        block: (LedgerStore) -> T,
    ) {
        if (closed) {
            onDone?.invoke(Result.failure(IllegalStateException("应用已关闭")))
            return
        }
        val current = _state.value
        val prefs = DerivedPreferences.from(current)
        val previous = current.derivedIndex
        executor.execute {
            val outcome = runCatching {
                val value = block(repository)
                val snapshot = loadSnapshotWithDailyNav()
                val derived = SnapshotDerivedIndex.derive(
                    snapshot = snapshot,
                    displayCurrency = prefs.displayCurrency,
                    selectedYearMonth = prefs.selectedYearMonth,
                    homePeriod = prefs.homePeriod,
                    homeAnchorDate = prefs.homeAnchorDate,
                    previous = previous,
                )
                value to (snapshot to derived)
            }
            post {
                outcome.onSuccess { pair ->
                    val value = pair.first
                    val snapshot = pair.second.first
                    val derived = pair.second.second
                    val latest = _state.value
                    val message = successMessage?.invoke(value)
                    _state.value = latest.copy(
                        snapshot = snapshot,
                        loading = false,
                        errorMessage = null,
                        snackbarMessage = message ?: latest.snackbarMessage,
                        derivedIndex = alignedDerived(snapshot, derived, latest),
                    )
                    onDone?.invoke(Result.success(value))
                }.onFailure { error ->
                    val latest = _state.value
                    _state.value = latest.copy(errorMessage = error.userFacingMessage(), loading = false)
                    onDone?.invoke(Result.failure(error))
                }
            }
        }
    }
    // ---- 账户 ----

    fun saveAccount(account: Account, onDone: ((Result<Long>) -> Unit)? = null) {
        val name = account.name.trim()
        if (name.isEmpty()) { rejected("账户名称不能为空", onDone); return }
        if (!account.initialBalance.isFinite()) { rejected("初始余额必须是有效数字", onDone); return }
        val currency = account.currency.trim().uppercase(Locale.ROOT)
        if (!CURRENCY_REGEX.matches(currency)) { rejected("币种应为 3 位字母代码", onDone); return }
        val creditLimit = if (account.type == AccountType.CREDIT) account.creditLimit else null
        if (creditLimit != null && (!creditLimit.isFinite() || creditLimit <= 0.0)) {
            rejected("信用额度必须大于 0", onDone); return
        }
        val prepared = account.copy(
            name = name,
            currency = currency,
            creditLimit = creditLimit,
            uuid = account.uuid.ifBlank { UUID.randomUUID().toString() },
            updatedAt = now(),
        )
        submit(successMessage = { "已保存账户「$name」" }, onDone = onDone) { repo ->
            repo.upsertAccount(prepared)
        }
    }

    fun deleteAccount(accountId: Long) {
        if (accountId <= 0L) { reportError("账户不存在"); return }
        submit(successMessage = { "已删除账户" }) { repo -> repo.softDeleteAccount(accountId, now()) }
    }

    // ---- 流水 ----

    fun saveTransaction(transaction: LedgerTransaction, onDone: ((Result<Long>) -> Unit)? = null) {
        val amount = transaction.amount
        if (!amount.isFinite() || amount == 0.0) { rejected("金额不能为 0", onDone); return }
        val currency = transaction.currency.trim().uppercase(Locale.ROOT)
        if (!CURRENCY_REGEX.matches(currency)) { rejected("币种应为 3 位字母代码", onDone); return }
        val date = transaction.date.trim()
        if (!isValidDate(date)) { rejected("日期格式应为 YYYY-MM-DD", onDone); return }
        if (transaction.accountId <= 0L) { rejected("请选择账户", onDone); return }
        val isTransfer = transaction.txType == TxType.TRANSFER
        if (isTransfer) {
            val toId = transaction.toAccountId
            if (toId == null && transaction.id == 0L) { rejected("请选择转入账户", onDone); return }
            if (toId != null && toId <= 0L) { rejected("请选择转入账户", onDone); return }
            if (toId != null && toId == transaction.accountId) { rejected("转入账户不能与转出账户相同", onDone); return }
            val toAmount = transaction.toAmount
            if (toAmount != null && (!toAmount.isFinite() || toAmount <= 0.0)) {
                rejected("转入金额必须大于 0", onDone); return
            }
            val toCurrency = transaction.toCurrency?.trim()?.uppercase(Locale.ROOT)
            if (toCurrency != null && toCurrency.isNotEmpty() && !CURRENCY_REGEX.matches(toCurrency)) {
                rejected("转入币种应为 3 位字母代码", onDone); return
            }
        }
        val currentBook = _state.value.activeBook
        val lockedCurrency = if (isTransfer) currency else currentBook.currency
        val accountAmount = if (isTransfer) null else transaction.accountAmount
        if (accountAmount != null && (!accountAmount.isFinite() || accountAmount <= 0.0)) {
            rejected("账户实扣/实入金额必须大于 0", onDone); return
        }
        val prepared = transaction.copy(
            amount = amount,
            currency = lockedCurrency,
            date = date,
            note = transaction.note.trim(),
            subcategory = if (isTransfer) null else transaction.subcategory?.trim()?.ifEmpty { null },
            toAccountId = if (isTransfer) transaction.toAccountId else null,
            toAmount = if (isTransfer) transaction.toAmount else null,
            toCurrency = if (isTransfer) transaction.toCurrency?.trim()?.uppercase(Locale.ROOT)?.ifEmpty { null } else null,
            categoryId = if (isTransfer) null else transaction.categoryId,
            bookId = if (isTransfer) null else currentBook.id,
            accountAmount = accountAmount,
            uuid = transaction.uuid.ifBlank { UUID.randomUUID().toString() },
            timestampMillis = if (transaction.timestampMillis > 0L) transaction.timestampMillis else timestampForDate(date, now()),
            updatedAt = now(),
            deletedAt = null,
        )
        submit(successMessage = { "已保存流水" }, onDone = onDone) { repo ->
            repo.addOrUpdateTransaction(prepared)
        }
    }

    fun deleteTransaction(transactionId: Long) {
        if (transactionId <= 0L) { reportError("流水不存在"); return }
        submit(successMessage = { "已删除流水" }) { repo -> repo.softDeleteTransaction(transactionId, now()) }
    }

    // ---- 证券持仓与行情 ----

    fun saveSecurityHolding(
        asset: Asset,
        holding: Holding,
        quote: Quote? = null,
        autoFetchQuote: Boolean = false,
        onDone: ((Result<Long>) -> Unit)? = null,
    ) {
        val rawTicker = (asset.ticker ?: "").trim().ifEmpty { asset.key.trim() }
        val baseKey = asset.key.trim().ifEmpty { rawTicker }
        val key = AssetTicker.canonical(baseKey).ifEmpty { AssetTicker.canonical(rawTicker) }
        if (key.isEmpty()) { rejected("请填写证券代码", onDone); return }
        if (!holding.quantity.isFinite() || holding.quantity <= 0.0) { rejected("持仓份额必须大于 0", onDone); return }
        if (!holding.costBasis.isFinite() || holding.costBasis < 0.0) { rejected("总成本不能为负数", onDone); return }
        val currency = holding.currency.trim().uppercase(Locale.ROOT).ifEmpty {
            asset.currency.trim().uppercase(Locale.ROOT)
        }
        if (!CURRENCY_REGEX.matches(currency)) { rejected("币种应为 3 位字母代码", onDone); return }
        val asOfDate = holding.asOfDate.trim().ifEmpty { today() }
        if (!isValidDate(asOfDate)) { rejected("持仓日期格式应为 YYYY-MM-DD", onDone); return }
        val ticker = rawTicker.ifEmpty { key }
        val identity = AssetIdentity(
            key = key,
            ticker = ticker,
            marketRaw = asset.market?.name,
            currency = currency,
        )
        val preparedQuote: Quote?
        if (quote == null) {
            preparedQuote = null
        } else {
            if (!quote.price.isFinite() || quote.price <= 0.0) { rejected("最新价必须大于 0", onDone); return }
            val quoteDate = quote.date.trim().ifEmpty { asOfDate }
            if (!isValidDate(quoteDate)) { rejected("报价日期格式应为 YYYY-MM-DD", onDone); return }
            preparedQuote = quote.copy(
                symbol = key,
                currency = currency,
                date = quoteDate,
                source = quote.source.ifBlank { "manual" },
            )
        }
        val normalizedAsset = asset.copy(
            key = key,
            ticker = ticker,
            name = asset.name.trim().ifEmpty { key },
            market = identity.market,
            pool = identity.pool,
            currency = currency,
        )
        val normalizedHolding = holding.copy(
            assetKey = key,
            quantity = holding.quantity,
            costBasis = holding.costBasis,
            currency = currency,
            asOfDate = asOfDate,
        )
        val shouldAutoFetch = autoFetchQuote && preparedQuote == null
        submit(
            successMessage = {
                if (shouldAutoFetch) "已保存持仓 $key，正在联网更新最新价…" else "已保存持仓 $key"
            },
            onDone = { result ->
                onDone?.invoke(result)
                if (result.isSuccess && shouldAutoFetch) {
                    refreshSingleAssetOnline(normalizedAsset)
                }
            },
        ) { repo ->
            repo.upsertSecurityHolding(normalizedAsset, normalizedHolding, preparedQuote)
        }
    }

    /** 联网查询单个证券代码（复用 Mac 端 Yahoo / 天天基金数据源），供新增/编辑持仓弹窗回填名称与现价。 */
    fun lookupAssetOnline(rawCode: String, onResult: (Result<AssetLookupResult>) -> Unit) {
        val code = rawCode.trim()
        if (code.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("请先填写证券代码")))
            return
        }
        if (closed) {
            onResult(Result.failure(IllegalStateException("应用已关闭")))
            return
        }
        networkExecutor.execute {
            val outcome = runCatching { marketClient.lookupAsset(code) }
            post { onResult(outcome) }
        }
    }

    /** 保存新持仓后自动补拉该标的最新价（以及对应外币汇率），并写回本地 SQLite。 */
    fun refreshSingleAssetOnline(asset: Asset) {
        if (closed) return
        val current = _state.value
        val prefs = DerivedPreferences.from(current)
        val previous = current.derivedIndex
        _state.value = current.copy(syncingMarket = true)
        networkExecutor.execute {
            val outcome = runCatching {
                val fetched = marketClient.fetchMarketQuote(
                    assetKey = asset.key,
                    ticker = asset.ticker,
                    fallbackCurrency = asset.currency,
                )
                val quote = fetched.quote
                val fxList = buildList {
                    val code = (quote.currency ?: asset.currency).trim().uppercase(Locale.ROOT)
                    if (code.isNotEmpty() && code != "CNY") {
                        runCatching { marketClient.fetchFxRate(code) }.getOrNull()?.let { add(it) }
                    }
                }
                val names = fetched.name?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { mapOf(asset.key to it) }
                    ?: emptyMap()
                SingleQuoteSync(quote, fxList, names, fetched.prices)
            }
            outcome.onSuccess { sync ->
                val quote = sync.quote
                executor.execute {
                    val persisted = runCatching {
                        repository.applyMarketSyncWithPrices(
                            listOf(quote), sync.fxRates, sync.names, sync.prices,
                        )
                        val snapshot = loadSnapshotWithDailyNav()
                        val derived = SnapshotDerivedIndex.derive(
                            snapshot = snapshot,
                            displayCurrency = prefs.displayCurrency,
                            selectedYearMonth = prefs.selectedYearMonth,
                            homePeriod = prefs.homePeriod,
                            homeAnchorDate = prefs.homeAnchorDate,
                            previous = previous,
                        )
                        snapshot to derived
                    }
                    post {
                        persisted.onSuccess { (snapshot, derived) ->
                            val latest = _state.value
                            _state.value = latest.copy(
                                snapshot = snapshot,
                                syncingMarket = false,
                                snackbarMessage = "已更新 ${asset.key} 最新价 ${formatTrimMoney(quote.price, quote.currency ?: asset.currency)}",
                                derivedIndex = alignedDerived(snapshot, derived, latest),
                            )
                        }.onFailure { err ->
                            _state.value = _state.value.copy(
                                syncingMarket = false,
                                errorMessage = "保存行情失败：${err.userFacingMessage()}",
                            )
                        }
                    }
                }
            }.onFailure { err ->
                post {
                    _state.value = _state.value.copy(
                        syncingMarket = false,
                        errorMessage = "联网获取 ${asset.key} 行情失败：${err.userFacingMessage()}",
                    )
                }
            }
        }
    }

    /** 一键刷新全部持仓最新价与所需外币汇率（复用 Mac 端 Yahoo Finance / 天天基金数据源）。 */
    fun refreshAllMarketData() {
        if (closed || _state.value.syncingMarket) return
        val current = _state.value
        val prefs = DerivedPreferences.from(current)
        val previous = current.derivedIndex
        val assetsMap = current.assetsByKey
        val holdings = current.snapshot.holdings
        val currencies = LinkedHashSet<String>().apply {
            current.activeAccounts.forEach { add(it.currency) }
            holdings.forEach { add(it.currency) }
            current.snapshot.assets.forEach { add(it.currency) }
            add(current.displayCurrency)
        }
        _state.value = current.copy(syncingMarket = true, errorMessage = null)
        networkExecutor.execute {
            val syncOutcome = runCatching { marketClient.syncAll(assetsMap, holdings, currencies) }
            syncOutcome.onSuccess { result ->
                if (result.quotes.isEmpty() && result.fxRates.isEmpty()) {
                    post {
                        val failedCount = result.failedSymbols.size + result.failedCurrencies.size
                        val msg = if (failedCount > 0) {
                            "行情刷新失败（共 $failedCount 项未能获取），请检查网络连接或证券代码"
                        } else {
                            "当前暂无需要刷新的持仓或外币汇率"
                        }
                        _state.value = _state.value.copy(
                            syncingMarket = false,
                            errorMessage = if (failedCount > 0) msg else null,
                            snackbarMessage = if (failedCount == 0) msg else null,
                        )
                    }
                    return@onSuccess
                }
                executor.execute {
                    val persisted = runCatching {
                        repository.applyMarketSyncWithPrices(
                            result.quotes, result.fxRates, result.assetNames, result.prices,
                        )
                        val snapshot = loadSnapshotWithDailyNav()
                        val derived = SnapshotDerivedIndex.derive(
                            snapshot = snapshot,
                            displayCurrency = prefs.displayCurrency,
                            selectedYearMonth = prefs.selectedYearMonth,
                            homePeriod = prefs.homePeriod,
                            homeAnchorDate = prefs.homeAnchorDate,
                            previous = previous,
                        )
                        snapshot to derived
                    }
                    post {
                        persisted.onSuccess { (snapshot, derived) ->
                            val latest = _state.value
                            val failedTotal = result.failedSymbols.size + result.failedCurrencies.size
                            val summary = buildString {
                                append("已更新行情 ${result.quotes.size} 只、汇率 ${result.fxRates.size} 项")
                                if (failedTotal > 0) append("（$failedTotal 项失败）")
                            }
                            _state.value = latest.copy(
                                snapshot = snapshot,
                                syncingMarket = false,
                                errorMessage = null,
                                snackbarMessage = summary,
                                derivedIndex = alignedDerived(snapshot, derived, latest),
                            )
                        }.onFailure { err ->
                            _state.value = _state.value.copy(
                                syncingMarket = false,
                                errorMessage = "写入行情数据失败：${err.userFacingMessage()}",
                            )
                        }
                    }
                }
            }.onFailure { err ->
                post {
                    _state.value = _state.value.copy(
                        syncingMarket = false,
                        errorMessage = "刷新行情失败：${err.userFacingMessage()}",
                    )
                }
            }
        }
    }

    /** 联网刷新全部常用及使用中的外币汇率（Yahoo <CCY>CNY=X）。 */
    fun refreshFxRatesOnline() {
        if (closed || _state.value.syncingMarket) return
        val current = _state.value
        val prefs = DerivedPreferences.from(current)
        val previous = current.derivedIndex
        val currencies = LinkedHashSet<String>().apply {
            DefaultCatalog.currencies.forEach { add(it.code) }
            current.activeAccounts.forEach { add(it.currency) }
            current.snapshot.holdings.forEach { add(it.currency) }
            current.snapshot.assets.forEach { add(it.currency) }
            add(current.displayCurrency)
        }
        _state.value = current.copy(syncingMarket = true, errorMessage = null)
        networkExecutor.execute {
            val syncOutcome = runCatching { marketClient.syncAll(emptyMap(), emptyList(), currencies) }
            syncOutcome.onSuccess { result ->
                if (result.fxRates.isEmpty()) {
                    post {
                        _state.value = _state.value.copy(
                            syncingMarket = false,
                            errorMessage = "联网获取汇率失败，请检查网络连接",
                        )
                    }
                    return@onSuccess
                }
                executor.execute {
                    val persisted = runCatching {
                        repository.applyMarketSync(emptyList(), result.fxRates, emptyMap())
                        val snapshot = loadSnapshotWithDailyNav()
                        val derived = SnapshotDerivedIndex.derive(
                            snapshot = snapshot,
                            displayCurrency = prefs.displayCurrency,
                            selectedYearMonth = prefs.selectedYearMonth,
                            homePeriod = prefs.homePeriod,
                            homeAnchorDate = prefs.homeAnchorDate,
                            previous = previous,
                        )
                        snapshot to derived
                    }
                    post {
                        persisted.onSuccess { (snapshot, derived) ->
                            val latest = _state.value
                            val failed = result.failedCurrencies.size
                            val summary = buildString {
                                append("已联网更新 ${result.fxRates.size} 项汇率")
                                if (failed > 0) append("（$failed 项失败）")
                            }
                            _state.value = latest.copy(
                                snapshot = snapshot,
                                syncingMarket = false,
                                errorMessage = null,
                                snackbarMessage = summary,
                                derivedIndex = alignedDerived(snapshot, derived, latest),
                            )
                        }.onFailure { err ->
                            _state.value = _state.value.copy(
                                syncingMarket = false,
                                errorMessage = "写入汇率失败：${err.userFacingMessage()}",
                            )
                        }
                    }
                }
            }.onFailure { err ->
                post {
                    _state.value = _state.value.copy(
                        syncingMarket = false,
                        errorMessage = "联网更新汇率失败：${err.userFacingMessage()}",
                    )
                }
            }
        }
    }

    fun deleteSecurityHolding(assetKey: String) {
        val key = assetKey.trim()
        if (key.isEmpty()) { reportError("缺少证券代码"); return }
        submit(successMessage = { "已删除持仓 $key" }) { repo -> repo.deleteSecurityHolding(key) }
    }

    fun updateQuote(
        assetKey: String,
        price: Double,
        date: String = today(),
        onDone: ((Result<Long>) -> Unit)? = null,
    ) {
        val key = assetKey.trim()
        if (key.isEmpty()) { rejected("缺少证券代码", onDone); return }
        if (!price.isFinite() || price <= 0.0) { rejected("最新价必须大于 0", onDone); return }
        val quoteDate = date.trim().ifEmpty { today() }
        if (!isValidDate(quoteDate)) { rejected("报价日期格式应为 YYYY-MM-DD", onDone); return }
        val currency = _state.value.assetsByKey[key]?.currency
        val quote = Quote(symbol = key, price = price, currency = currency, date = quoteDate, source = "manual")
        submit(successMessage = { "已更新 $key 最新价" }, onDone = onDone) { repo -> repo.upsertQuote(quote) }
    }

    fun saveFxRate(
        currency: String,
        rateToCny: Double,
        asOfDate: String = today(),
        onDone: ((Result<Long>) -> Unit)? = null,
    ) {
        val code = currency.trim().uppercase(Locale.ROOT)
        if (!CURRENCY_REGEX.matches(code)) { rejected("币种代码应为 3 位字母，例如 USD", onDone); return }
        if (!rateToCny.isFinite() || rateToCny <= 0.0) { rejected("汇率必须大于 0", onDone); return }
        val date = asOfDate.trim().ifEmpty { today() }
        if (!isValidDate(date)) { rejected("日期格式应为 YYYY-MM-DD", onDone); return }
        val rate = FxRate(currency = code, rateToCny = rateToCny, asOfDate = date, source = "manual")
        submit(successMessage = { "已保存汇率 1 $code = ¥${formatRate(rateToCny)}" }, onDone = onDone) { repo ->
            repo.upsertFxRate(rate)
        }
    }

    // ---- 导出（内容生成在后台线程，结果回主线程交给 SAF） ----

    private fun exportTask(block: (LedgerStore) -> String, onReady: (Result<String>) -> Unit) {
        if (closed) {
            onReady(Result.failure(IllegalStateException("应用已关闭")))
            return
        }
        executor.execute {
            val outcome = runCatching { block(repository) }
            post {
                outcome.onFailure { error -> reportError("导出失败：${error.userFacingMessage()}") }
                onReady(outcome)
            }
        }
    }

    fun exportBackupJson(onReady: (Result<String>) -> Unit) {
        exportTask({ it.exportBackupJson() }, onReady)
    }

    fun exportTransactionsCsv(onReady: (Result<String>) -> Unit) {
        exportTask({ it.exportTransactionsCsv() }, onReady)
    }

    fun exportHoldingsCsv(onReady: (Result<String>) -> Unit) {
        exportTask({ it.exportHoldingsCsv() }, onReady)
    }

    // ---- 导入（完整文档先解析校验，再事务写入，随后重读快照） ----

    fun importBackupJson(
        jsonText: String,
        clearPortfolio: Boolean = false,
        clearLedger: Boolean = false,
        onDone: ((Result<JsonImportReport>) -> Unit)? = null,
    ) {
        val text = jsonText.removePrefix("\uFEFF")
        if (text.isBlank()) { rejected("所选 JSON 文件为空", onDone); return }
        submit(
            successMessage = { report ->
                "JSON 导入完成：资产 ${report.assetsImported}、持仓 ${report.holdingsImported}、" +
                    "账户 ${report.accountsImported}、流水 ${report.transactionsImported}"
            },
            onDone = onDone,
        ) { repo ->
            repo.importBackupJson(text, clearPortfolio = clearPortfolio, clearLedger = clearLedger)
        }
    }

    fun importCsvBytes(
        bytes: ByteArray,
        defaultAccountId: Long,
        onDone: ((Result<CsvImportReport>) -> Unit)? = null,
    ) {
        if (bytes.isEmpty()) { rejected("所选 CSV 文件为空", onDone); return }
        val accountExists = _state.value.snapshot.accounts.any { it.id == defaultAccountId && it.deletedAt == null }
        if (!accountExists) { rejected("请先选择有效的入账账户", onDone); return }
        submit(
            successMessage = { report ->
                "CSV 导入完成：成功 ${report.importedCount} 条，去重跳过 ${report.duplicateSkipped} 条"
            },
            onDone = onDone,
        ) { repo ->
            repo.importCsvBytes(bytes, defaultAccountId)
        }
    }

    fun importBudgetXlsxBytes(
        bytes: ByteArray,
        clearLedger: Boolean = false,
        onDone: ((Result<XlsxImportReport>) -> Unit)? = null,
    ) {
        if (bytes.isEmpty()) { rejected("所选 Budget.xlsx 文件为空", onDone); return }
        submit(
            successMessage = { report ->
                "Budget.xlsx 导入完成：账户 ${report.accountsImported}、分类 ${report.categoriesImported}、" +
                    "流水 ${report.recordsImported + report.transfersImported + report.adjustmentsImported + report.feesImported}"
            },
            onDone = onDone,
        ) { repo ->
            repo.importBudgetXlsxBytes(bytes, clearLedger = clearLedger)
        }
    }

    // ---- 多币种独立账本 ----

    fun selectBook(bookId: Long) {
        if (_state.value.books.none { it.id == bookId }) {
            reportError("账本不存在")
            return
        }
        submit(successMessage = { "已切换账本" }) { repo -> repo.setActiveBookId(bookId) }
    }

    fun createBook(
        name: String,
        currency: String,
        copyCategoriesFromBookId: Long? = null,
        onDone: ((Result<Long>) -> Unit)? = null,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) { rejected("账本名称不能为空", onDone); return }
        val code = currency.trim().uppercase(Locale.ROOT)
        if (!CURRENCY_REGEX.matches(code)) { rejected("币种应为 3 位字母代码", onDone); return }
        submit(
            successMessage = { "已新建账本「$trimmed」" },
            onDone = onDone,
        ) { repo ->
            val created = repo.createBook(trimmed, code, copyCategoriesFromBookId)
            repo.setActiveBookId(created.id)
            created.id
        }
    }

    fun renameBook(bookId: Long, newName: String, onDone: ((Result<Unit>) -> Unit)? = null) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) { rejected("账本名称不能为空", onDone); return }
        submit(successMessage = { "已重命名账本" }, onDone = onDone) { repo ->
            repo.renameBook(bookId, trimmed)
        }
    }

    fun reorderBooks(orderedIds: List<Long>, onDone: ((Result<Unit>) -> Unit)? = null) {
        if (orderedIds.isEmpty()) { rejected("账本顺序不能为空", onDone); return }
        submit(successMessage = { "账本顺序已保存" }, onDone = onDone) { repo ->
            repo.reorderBooks(orderedIds)
        }
    }

    fun deleteBook(bookId: Long, onDone: ((Result<Unit>) -> Unit)? = null) {
        val activeBooks = _state.value.books
        if (activeBooks.size <= 1) { rejected("至少保留一个账本", onDone); return }
        submit(successMessage = { "已删除账本" }, onDone = onDone) { repo ->
            repo.deleteBook(bookId)
        }
    }

    // ---- 收支分类与二级分类 ----

    fun saveCategory(
        category: Category,
        pendingSubcategories: List<Subcategory> = emptyList(),
        onDone: ((Result<Long>) -> Unit)? = null,
    ) {
        val name = category.name.trim()
        if (name.isEmpty()) { rejected("分类名称不能为空", onDone); return }
        val current = _state.value
        val bookId = current.activeBook.id
        val prepared = category.copy(
            name = name,
            bookId = bookId,
            uuid = category.uuid.ifBlank { UUID.randomUUID().toString() },
            updatedAt = now(),
            deletedAt = null,
        )
        submit(successMessage = { "已保存分类「$name」" }, onDone = onDone) { repo ->
            val categoryId = repo.upsertCategory(prepared)
            pendingSubcategories.forEachIndexed { index, sub ->
                val subName = sub.name.trim()
                if (subName.isNotEmpty()) {
                    repo.upsertSubcategory(
                        sub.copy(
                            id = if (sub.id > 0L) sub.id else 0L,
                            uuid = sub.uuid.ifBlank { UUID.randomUUID().toString() },
                            categoryId = categoryId,
                            name = subName,
                            sortOrder = index,
                            updatedAt = now(),
                            deletedAt = null,
                        ),
                    )
                }
            }
            categoryId
        }
    }

    fun reorderCategories(txType: TxType, orderedIds: List<Long>, onDone: ((Result<Unit>) -> Unit)? = null) {
        if (orderedIds.isEmpty()) { rejected("分类顺序不能为空", onDone); return }
        val bookId = _state.value.activeBook.id
        submit(successMessage = { "分类排序已保存" }, onDone = onDone) { repo ->
            repo.reorderCategories(bookId, txType, orderedIds)
        }
    }

    fun deleteCategory(categoryId: Long, onDone: ((Result<Unit>) -> Unit)? = null) {
        val state = _state.value
        val target = state.allCategoriesById[categoryId]
        if (target != null) {
            val activeCount = state.activeBookCategories.count { it.txType == target.txType }
            if (activeCount <= 1) {
                rejected("每种类型至少保留一个分类", onDone)
                return
            }
        }
        submit(successMessage = { "已删除分类" }, onDone = onDone) { repo ->
            repo.softDeleteCategory(categoryId)
        }
    }

    fun restoreDefaultCategories(txType: TxType? = null, onDone: ((Result<Unit>) -> Unit)? = null) {
        val bookId = _state.value.activeBook.id
        submit(successMessage = { "已恢复默认分类" }, onDone = onDone) { repo ->
            repo.restoreDefaultCategories(bookId, txType)
        }
    }

    fun saveSubcategory(
        categoryId: Long,
        name: String,
        existingId: Long? = null,
        onDone: ((Result<Long>) -> Unit)? = null,
    ) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) { rejected("二级分类名称不能为空", onDone); return }
        val state = _state.value
        val existing = existingId?.let { id ->
            state.subcategoriesByCategoryId.values.flatten().firstOrNull { it.id == id }
        }
        val nextSort = (state.subcategoriesByCategoryId[categoryId]?.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val prepared = Subcategory(
            id = existingId ?: 0L,
            uuid = existing?.uuid?.ifBlank { UUID.randomUUID().toString() } ?: UUID.randomUUID().toString(),
            categoryId = categoryId,
            name = trimmed,
            sortOrder = existing?.sortOrder ?: nextSort,
            updatedAt = now(),
            deletedAt = null,
        )
        submit(successMessage = { "已保存二级分类「$trimmed」" }, onDone = onDone) { repo ->
            repo.upsertSubcategory(prepared)
        }
    }

    fun reorderSubcategories(categoryId: Long, orderedIds: List<Long>, onDone: ((Result<Unit>) -> Unit)? = null) {
        if (orderedIds.isEmpty()) { rejected("二级分类顺序不能为空", onDone); return }
        submit(successMessage = { "二级分类排序已保存" }, onDone = onDone) { repo ->
            repo.reorderSubcategories(categoryId, orderedIds)
        }
    }

    fun deleteSubcategory(subcategoryId: Long, onDone: ((Result<Unit>) -> Unit)? = null) {
        submit(successMessage = { "已删除二级分类" }, onDone = onDone) { repo ->
            repo.softDeleteSubcategory(subcategoryId)
        }
    }

    // ---- 策略分组与手动排序 ----

    fun saveStrategyGroup(group: StrategyGroup, onDone: ((Result<Unit>) -> Unit)? = null) {
        val id = group.id.trim()
        if (id.isEmpty()) { rejected("策略分组 id 不能为空", onDone); return }
        val name = group.name.trim()
        if (name.isEmpty()) { rejected("策略分组名称不能为空", onDone); return }
        val prepared = group.copy(id = id, name = name)
        submit(
            successMessage = { "已保存策略分组「$name」" },
            onDone = onDone,
        ) { repo -> repo.saveStrategyGroup(prepared) }
    }

    fun deleteStrategyGroup(id: String, onDone: ((Result<Unit>) -> Unit)? = null) {
        val target = id.trim()
        if (target.isEmpty() || target == StrategyGroup.DEFAULT_ID) {
            rejected("默认策略分组不可删除", onDone)
            return
        }
        submit(successMessage = { "已删除策略分组" }, onDone = onDone) { repo ->
            repo.deleteStrategyGroup(target)
        }
    }

    fun reorderStrategyGroups(orderedIds: List<String>, onDone: ((Result<Unit>) -> Unit)? = null) {
        submit(successMessage = { "策略分组顺序已保存" }, onDone = onDone) { repo ->
            repo.reorderStrategyGroups(orderedIds)
        }
    }

    fun assignAssetsToStrategyGroup(
        assetKeys: List<String>,
        groupId: String,
        onDone: ((Result<Unit>) -> Unit)? = null,
    ) {
        if (groupId.trim().isEmpty()) { rejected("请选择策略分组", onDone); return }
        submit(successMessage = { "已更新资产策略分组" }, onDone = onDone) { repo ->
            repo.assignAssetsToStrategyGroup(assetKeys, groupId.trim())
        }
    }

    fun moveAssetToStrategyGroup(
        assetKey: String,
        targetGroupId: String,
        orderedAssetKeys: List<String>,
        onDone: ((Result<Unit>) -> Unit)? = null,
    ) {
        val key = assetKey.trim()
        val target = targetGroupId.trim()
        if (key.isEmpty()) { rejected("缺少证券代码", onDone); return }
        if (target.isEmpty()) { rejected("请选择策略分组", onDone); return }
        submit(successMessage = { "已更新资产策略分组" }, onDone = onDone) { repo ->
            repo.moveAssetToStrategyGroup(key, target, orderedAssetKeys)
        }
    }

    fun reorderAccounts(orderedIds: List<Long>, onDone: ((Result<Unit>) -> Unit)? = null) {
        submit(successMessage = { "账户排序已保存" }, onDone = onDone) { repo ->
            repo.reorderAccounts(orderedIds)
        }
    }

    fun reorderAssets(orderedAssetKeys: List<String>, onDone: ((Result<Unit>) -> Unit)? = null) {
        submit(successMessage = { "资产排序已保存" }, onDone = onDone) { repo ->
            repo.reorderAssets(orderedAssetKeys)
        }
    }

    // ---- 局域网扫码同步 (ADR 0015) ----

    /** 解析二维码文本为局域网同步载荷；失败时返回带中文原因的 Result.failure。 */
    fun parseLanSyncQr(text: String): Result<LanSyncQrPayload> {
        if (text.isBlank()) {
            val error = IllegalArgumentException("二维码内容为空")
            reportError("同步二维码解析失败：${error.message}")
            return Result.failure(error)
        }
        return try {
            Result.success(LanSyncClient.parseQrPayload(text))
        } catch (error: IllegalArgumentException) {
            reportError("同步二维码解析失败：${error.message ?: "格式无效"}")
            Result.failure(error)
        }
    }

    /** 从 Mac 拉取资产 JSON 并校验摘要；原始字节仅在用户确认后用于覆盖。 */
    fun fetchLanSyncPreview(
        payload: LanSyncQrPayload,
        onDone: ((Result<AssetSyncPreview>) -> Unit)? = null,
    ) {
        if (closed) {
            onDone?.invoke(Result.failure(IllegalStateException("应用已关闭")))
            return
        }
        if (payload.dir != LanSyncQrPayload.DIRECTION_MAC_TO_ANDROID) {
            rejected("同步二维码方向不匹配，请扫描 Mac 端「发送到 Android」二维码", onDone)
            return
        }
        _state.value = _state.value.copy(lanSyncBusy = true, errorMessage = null, lanSyncPreview = null)
        networkExecutor.execute {
            val outcome = runCatching {
                val bytes = LanSyncClient.fetchAssetsFromMac(payload)
                val preview = PortfolioBackupCodec.inspectAssetOnlyJson(bytes)
                bytes to preview
            }
            post {
                outcome.onSuccess { pair ->
                    pendingLanSyncBytes = pair.first
                    pendingLanSyncPayload = payload
                    if (!closed) {
                        _state.value = _state.value.copy(
                            lanSyncBusy = false,
                            lanSyncPreview = pair.second,
                            errorMessage = null,
                            snackbarMessage = "已读取 ${pair.second.deviceName.ifBlank { "Mac" }} 的资产，请确认覆盖本地投资资产",
                        )
                    }
                    onDone?.invoke(Result.success(pair.second))
                }
                outcome.onFailure { error ->
                    if (!closed) {
                        _state.value = _state.value.copy(
                            lanSyncBusy = false,
                            errorMessage = "拉取资产失败：${error.userFacingMessage()}",
                        )
                    }
                    onDone?.invoke(Result.failure(error))
                }
            }
        }
    }

    /** 确认用最近拉取的 Mac 资产覆盖本地 7 张投资资产表（自动先备份完整 JSON）。 */
    fun confirmLanSyncOverwriteFromMac(onDone: ((Result<AssetSyncPreview>) -> Unit)? = null) {
        val bytes = pendingLanSyncBytes
        if (bytes == null) {
            rejected("请先读取 Mac 资产预览", onDone)
            return
        }
        confirmLanSyncOverwriteFromMac(bytes, onDone)
    }

    fun confirmLanSyncOverwriteFromMac(
        bytes: ByteArray,
        onDone: ((Result<AssetSyncPreview>) -> Unit)? = null,
    ) {
        if (bytes.isEmpty()) { rejected("资产同步数据为空", onDone); return }
        submit(
            successMessage = { preview -> "已覆盖本地投资资产（${preview.assetCount} 项）" },
            onDone = { result ->
                if (result.isSuccess) {
                    pendingLanSyncBytes = null
                    pendingLanSyncPayload = null
                    if (!closed) _state.value = _state.value.copy(lanSyncPreview = null, lanSyncBusy = false)
                }
                onDone?.invoke(result)
            },
        ) { repo -> repo.overwriteAssetsFromSyncJson(bytes, true) }
    }

    /** 导出当前 Android 投资资产并推送到 Mac，由 Mac 端确认覆盖。 */
    fun pushLanSyncToMac(
        payload: LanSyncQrPayload,
        onDone: ((Result<Unit>) -> Unit)? = null,
    ) {
        if (closed) {
            onDone?.invoke(Result.failure(IllegalStateException("应用已关闭")))
            return
        }
        if (payload.dir != LanSyncQrPayload.DIRECTION_ANDROID_TO_MAC) {
            rejected("同步二维码方向不匹配，请扫描 Mac 端「从 Android 接收」二维码", onDone)
            return
        }
        executor.execute {
            val exported = runCatching { repository.exportAssetOnlyJson() }
            exported.onFailure { error ->
                post {
                    reportError("导出资产失败：${error.userFacingMessage()}")
                    onDone?.invoke(Result.failure(error))
                }
            }
            exported.onSuccess { json ->
                if (closed) return@onSuccess
                networkExecutor.execute {
                    val outcome = runCatching { LanSyncClient.pushAssetsToMac(payload, json) }
                    post {
                        outcome.onSuccess {
                            if (!closed) {
                                _state.value = _state.value.copy(
                                    errorMessage = null,
                                    snackbarMessage = "已推送资产到「${payload.device.ifBlank { "Mac" }}」，请在 Mac 端确认覆盖",
                                )
                            }
                        }
                        outcome.onFailure { error ->
                            reportError("推送失败：${error.userFacingMessage()}")
                        }
                        onDone?.invoke(outcome)
                    }
                }
            }
        }
    }

    fun pushLanSyncToMac(
        payload: LanSyncQrPayload,
        jsonBytes: ByteArray,
        onDone: ((Result<Unit>) -> Unit)? = null,
    ) {
        if (closed) {
            onDone?.invoke(Result.failure(IllegalStateException("应用已关闭")))
            return
        }
        networkExecutor.execute {
            val outcome = runCatching { LanSyncClient.pushAssetsToMac(payload, jsonBytes) }
            post {
                outcome.onSuccess {
                    if (!closed) {
                        _state.value = _state.value.copy(
                            errorMessage = null,
                            snackbarMessage = "已推送资产到「${payload.device.ifBlank { "Mac" }}」，请在 Mac 端确认覆盖",
                        )
                    }
                }
                outcome.onFailure { error -> reportError("推送失败：${error.userFacingMessage()}") }
                onDone?.invoke(outcome)
            }
        }
    }

    companion object {
        private val CURRENCY_REGEX = Regex("^[A-Z]{3}$")
        private const val CLOSE_WAIT_MILLIS = 200L
    }

    /** 检查应用更新：manual=true 供设置页调用并反馈提示；启动时以 manual=false 后台静默查一次。 */
    fun checkForUpdates(manual: Boolean = true) {
        if (closed) return
        val checker = updateChecker
        if (checker == null) {
            if (manual) {
                val current = _state.value.updateState
                _state.value = _state.value.copy(
                    updateState = current.copy(checking = false, errorMessage = "当前环境未配置更新检查"),
                )
            }
            return
        }
        val current = _state.value.updateState
        if (current.checking) return
        _state.value = _state.value.copy(
            updateState = current.copy(checking = true, errorMessage = null, message = null),
        )
        networkExecutor.execute {
            val outcome = runCatching { checker.check(currentVersion) }
            post {
                if (closed) return@post
                val base = _state.value.updateState
                val next = outcome.fold(
                    onSuccess = { result ->
                        when (result) {
                            is UpdateCheckOutcome.UpdateAvailable -> {
                                updateCache?.save(result.release)
                                UpdateUiState(
                                    checking = false,
                                    available = true,
                                    latestTag = result.release.tag,
                                    latestSource = result.release.source,
                                    releaseUrl = result.release.releaseUrl,
                                    releaseName = result.release.name,
                                    message = if (manual) "发现新版本 ${result.release.tag}" else null,
                                )
                            }
                            is UpdateCheckOutcome.UpToDate -> {
                                updateCache?.save(result.latestTag, result.source)
                                UpdateUiState(
                                    checking = false,
                                    available = false,
                                    latestTag = result.latestTag,
                                    latestSource = result.source,
                                    message = if (manual) "已是最新版本" else null,
                                )
                            }
                            is UpdateCheckOutcome.Failed -> if (manual) {
                                base.copy(
                                    checking = false,
                                    message = null,
                                    errorMessage = "检查更新失败：${result.message}",
                                )
                            } else {
                                base.copy(checking = false)
                            }
                        }
                    },
                    onFailure = { error ->
                        if (manual) {
                            base.copy(
                                checking = false,
                                message = null,
                                errorMessage = "检查更新失败：${error.userFacingMessage()}",
                            )
                        } else {
                            base.copy(checking = false)
                        }
                    },
                )
                _state.value = _state.value.copy(updateState = next)
            }
        }
    }
}

private data class SingleQuoteSync(
    val quote: Quote,
    val fxRates: List<FxRate>,
    val names: Map<String, String>,
    val prices: List<PricePoint>,
)

private fun Throwable.userFacingMessage(): String {
    val raw = message?.trim().orEmpty()
    return raw.ifEmpty { this::class.java.simpleName.ifEmpty { "未知错误" } }
}
