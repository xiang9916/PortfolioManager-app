package io.portfoliomanager.android.ui

import android.os.Handler
import android.os.Looper
import io.portfoliomanager.android.data.AppSnapshot
import io.portfoliomanager.android.data.CsvImportReport
import io.portfoliomanager.android.data.JsonImportReport
import io.portfoliomanager.android.data.LedgerRepository
import io.portfoliomanager.android.data.XlsxImportReport
import io.portfoliomanager.android.domain.Account
import io.portfoliomanager.android.domain.AccountBalances
import io.portfoliomanager.android.domain.AccountType
import io.portfoliomanager.android.domain.Asset
import io.portfoliomanager.android.domain.AssetIdentity
import io.portfoliomanager.android.domain.AssetTicker
import io.portfoliomanager.android.domain.Category
import io.portfoliomanager.android.domain.CategoryPeriodTotal
import io.portfoliomanager.android.domain.DaySummary
import io.portfoliomanager.android.domain.DefaultCatalog
import io.portfoliomanager.android.domain.FxRate
import io.portfoliomanager.android.domain.Holding
import io.portfoliomanager.android.domain.HomePeriod
import io.portfoliomanager.android.domain.LedgerTransaction
import io.portfoliomanager.android.domain.MonthlySummary
import io.portfoliomanager.android.domain.NetWorthSummary
import io.portfoliomanager.android.domain.Quote
import io.portfoliomanager.android.domain.SecuritiesValuation
import io.portfoliomanager.android.domain.SyncMeta
import io.portfoliomanager.android.domain.TxType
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

/** 由快照与展示偏好唯一派生全部 UI 状态；派生估值惰性计算并随实例缓存。 */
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
    val snackbarMessage: String? = null,
    val errorMessage: String? = null,
) {
    val fxRates: Map<String, Double> by lazy { DefaultCatalog.fxRatesWithOverrides(snapshot.fxRates) }
    val activeAccounts: List<Account> get() = snapshot.accounts.filter { it.deletedAt == null && !it.archived }
    val archivedAccounts: List<Account> get() = snapshot.accounts.filter { it.deletedAt == null && it.archived }
    val allActiveAccounts: List<Account> get() = snapshot.accounts.filter { it.deletedAt == null }
    val activeCategories: List<Category> get() = snapshot.categories.filter { it.deletedAt == null }
    val activeTransactions: List<LedgerTransaction> get() = snapshot.transactions.filter { it.deletedAt == null }
    val accountsById: Map<Long, Account> by lazy { snapshot.accounts.associateBy { it.id } }
    val categoriesById: Map<Long, Category> by lazy { snapshot.categories.associateBy { it.id } }
    val assetsByKey: Map<String, Asset> by lazy { snapshot.assets.associateBy { it.key } }
    val holdingsByKey: Map<String, Holding> by lazy { snapshot.holdings.associateBy { it.assetKey } }
    val quotesByKey: Map<String, Quote> by lazy { snapshot.quotes.associateBy { it.symbol } }

    /** 总净资产汇总（展示币种净资产 + 证券持仓估值 + 账户余额）。 */
    val netWorthSummary: NetWorthSummary by lazy {
        ValuationEngine.netWorth(
            accounts = snapshot.accounts,
            transactions = snapshot.transactions,
            holdings = snapshot.holdings,
            assets = snapshot.assets,
            quotes = quotesByKey,
            fxRates = fxRates,
            displayCurrency = displayCurrency,
        )
    }
    val accountBalances: AccountBalances get() = netWorthSummary.accountBalances
    val portfolioValuation: SecuritiesValuation get() = netWorthSummary.securities
    val monthlyStats: MonthlySummary by lazy {
        val yearMonth = runCatching { YearMonth.parse(selectedYearMonth) }.getOrDefault(YearMonth.now())
        ValuationEngine.monthlySummary(
            transactions = snapshot.transactions,
            categories = snapshot.categories,
            year = yearMonth.year,
            month = yearMonth.monthValue,
            fxRates = fxRates,
        )
    }
    val calendarDayMap: Map<String, DaySummary> get() = monthlyStats.daily

    /** 主页 3 列分类卡片数据：按 homePeriod + homeAnchorDate 汇总。 */
    val homeCategoryTotals: List<CategoryPeriodTotal> by lazy {
        ValuationEngine.computeCategoryTotalsForPeriod(
            period = homePeriod,
            anchorDate = homeAnchorDate,
            categories = snapshot.categories,
            transactions = snapshot.transactions,
            fxRates = fxRates,
        )
    }

    /** 主页当前周期支出合计（CNY）。 */
    val homeExpenseTotalCny: Double by lazy {
        homeCategoryTotals.filter { it.category.txType == TxType.EXPENSE }.sumOf { it.amountCny }
    }

    /** 主页当前周期收入合计（CNY）。 */
    val homeIncomeTotalCny: Double by lazy {
        homeCategoryTotals.filter { it.category.txType == TxType.INCOME }.sumOf { it.amountCny }
    }

    /** 现金 + 储蓄 + 电子钱包 + 证券账户现金，全部折 CNY。 */
    val totalCashCny: Double get() =
        netWorthSummary.cashCny + netWorthSummary.savingsCny +
            netWorthSummary.eWalletCny + netWorthSummary.brokerageCashCny

    /** 总负债（信用卡欠款，折 CNY）。 */
    val totalDebtCny: Double get() = netWorthSummary.creditCardDebtCny

    /** 任意涉及的币种缺汇率时提示，按 1:1 估算。 */
    val missingFxCurrencies: Set<String> by lazy {
        (netWorthSummary.missingFxCurrencies + monthlyStats.missingFxCurrencies).toSet()
    }

    /** 当前选中日期（仅当属于所选月份）。 */
    val selectedDate: String?
        get() = selectedCalendarDate?.takeIf { it.startsWith("$selectedYearMonth-") }

    val displayCurrencySymbol: String get() = currencyPrefix(displayCurrency).trim()

    /** 把 CNY 金额折成当前展示币种。 */
    fun convertFromCny(amountCny: Double): Double =
        ValuationEngine.convert(amountCny, "CNY", displayCurrency, fxRates).amount

    /** 展示币种金额文案（去多余尾零）。 */
    fun displayMoney(amountCny: Double, signed: Boolean = false): String =
        formatTrimMoney(convertFromCny(amountCny), displayCurrency, signed)

    /** 展示币种紧凑金额文案。 */
    fun displayPlainMoney(amountCny: Double): String =
        formatPlainTrimMoney(convertFromCny(amountCny), displayCurrency)
}

/**
 * 轻量状态管理：持有 LedgerRepository，全部 DB 读写都在单线程执行器上串行执行，
 * 结果回主线程写入 [state]。不依赖 ViewModel/Hilt 等外部库。
 */
class MainViewModel(
    private val repository: LedgerRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val today: () -> String = { LocalDate.now().toString() },
) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "portfolio-ledger-db").apply { isDaemon = true }
    }
    private val mainHandler: Handler? = runCatching { Handler(Looper.getMainLooper()) }.getOrNull()
    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<MainUiState> = _state.asStateFlow()
    val uiState: StateFlow<MainUiState> get() = state
    @Volatile
    private var closed: Boolean = false

    private fun initialState(): MainUiState {
        val todayKey = today()
        val monthKey = runCatching { YearMonth.from(LocalDate.parse(todayKey)) }.getOrDefault(YearMonth.now()).toString()
        return MainUiState(
            selectedYearMonth = monthKey,
            selectedCalendarDate = todayKey,
            homeAnchorDate = todayKey,
            todayDate = todayKey,
        )
    }

    init {
        refresh()
    }

    /** 释放后台线程与数据库连接。 */
    fun close() {
        if (closed) return
        closed = true
        runCatching { mainHandler?.removeCallbacksAndMessages(null) }
        runCatching { executor.shutdownNow() }
        runCatching { repository.close() }
    }

    // ---- 状态派生与提示 ----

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

    /** 重新从本地 SQLite 加载全部快照。 */
    fun refresh() {
        if (closed) return
        _state.value = _state.value.copy(loading = true, errorMessage = null)
        executor.execute {
            val outcome = runCatching { repository.loadSnapshot() }
            post {
                outcome.onSuccess { snapshot ->
                    _state.value = _state.value.copy(snapshot = snapshot, loading = false, errorMessage = null)
                }.onFailure { error ->
                    _state.value = _state.value.copy(loading = false, errorMessage = "读取本地数据失败：${error.userFacingMessage()}")
                }
            }
        }
    }

    /** 切换展示币种（仅限内置七种常用币种）。 */
    fun setDisplayCurrency(code: String) {
        val normalized = code.trim().uppercase(Locale.ROOT)
        if (DefaultCatalog.currencies.none { it.code == normalized }) {
            reportError("暂不支持展示币种：$code")
            return
        }
        _state.value = _state.value.copy(displayCurrency = normalized)
    }

    // ---- 主页周期与隐私遮罩 ----

    fun setHomePeriod(period: HomePeriod) {
        _state.value = _state.value.copy(homePeriod = period)
    }

    /** 点击主页中央文案：今天 → 本月 → 今年 循环。 */
    fun cycleHomePeriod() {
        val next = when (_state.value.homePeriod) {
            HomePeriod.DAY -> HomePeriod.MONTH
            HomePeriod.MONTH -> HomePeriod.YEAR
            HomePeriod.YEAR -> HomePeriod.DAY
        }
        _state.value = _state.value.copy(homePeriod = next)
    }

    /** 按当前周期平移主页锚定日期：日 +N 天、月 +N 月、年 +N 年。 */
    fun shiftHomeAnchor(delta: Long) {
        val current = runCatching { LocalDate.parse(_state.value.homeAnchorDate) }.getOrNull()
            ?: runCatching { LocalDate.parse(today()) }.getOrNull()
            ?: return
        val target = when (_state.value.homePeriod) {
            HomePeriod.DAY -> current.plusDays(delta)
            HomePeriod.MONTH -> current.plusMonths(delta)
            HomePeriod.YEAR -> current.plusYears(delta)
        }
        _state.value = _state.value.copy(homeAnchorDate = target.toString())
    }

    fun setHomeAnchorToday() {
        _state.value = _state.value.copy(homeAnchorDate = today())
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

    /** 切换并持久化外观主题；未知 id 拒绝写入并提示。 */
    fun setThemePreset(themeId: String) {
        val preset = LedgerThemePreset.entries.firstOrNull { it.id == themeId.trim() }
        if (preset == null) {
            reportError("未知外观主题：$themeId")
            return
        }
        submit(block = { repository -> repository.setThemeId(preset.id) })
    }

    /** 按月切换；回到本月时自动选中今天，其余月份清空选中日期。 */
    fun shiftMonth(delta: Long) {
        val current = runCatching { YearMonth.parse(_state.value.selectedYearMonth) }.getOrDefault(YearMonth.now())
        val target = current.plusMonths(delta)
        val key = target.toString()
        val selected = if (target == YearMonth.now()) today() else null
        _state.value = _state.value.copy(selectedYearMonth = key, selectedCalendarDate = selected)
    }

    /** 选中日历日期；仅接受所选月份内的合法 YYYY-MM-DD。 */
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

    // ---- 通用写操作：先落库，再重读快照并回主线程通知 ----

    private fun <T> submit(
        successMessage: ((T) -> String)? = null,
        onDone: ((Result<T>) -> Unit)? = null,
        block: (LedgerRepository) -> T,
    ) {
        if (closed) {
            onDone?.invoke(Result.failure(IllegalStateException("应用已关闭")))
            return
        }
        executor.execute {
            val outcome = runCatching {
                val value = block(repository)
                value to repository.loadSnapshot()
            }
            post {
                outcome.onSuccess { pair ->
                    val value = pair.first
                    val snapshot = pair.second
                    val message = successMessage?.invoke(value)
                    _state.value = _state.value.copy(
                        snapshot = snapshot,
                        loading = false,
                        errorMessage = null,
                        snackbarMessage = message ?: _state.value.snackbarMessage,
                    )
                    onDone?.invoke(Result.success(value))
                }.onFailure { error ->
                    _state.value = _state.value.copy(errorMessage = error.userFacingMessage(), loading = false)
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
        val prepared = transaction.copy(
            amount = amount,
            currency = currency,
            date = date,
            note = transaction.note.trim(),
            subcategory = if (isTransfer) null else transaction.subcategory?.trim()?.ifEmpty { null },
            toAccountId = if (isTransfer) transaction.toAccountId else null,
            toAmount = if (isTransfer) transaction.toAmount else null,
            toCurrency = if (isTransfer) transaction.toCurrency?.trim()?.uppercase(Locale.ROOT)?.ifEmpty { null } else null,
            categoryId = if (isTransfer) null else transaction.categoryId,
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
        submit(successMessage = { "已保存持仓 $key" }, onDone = onDone) { repo ->
            repo.upsertSecurityHolding(normalizedAsset, normalizedHolding, preparedQuote)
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
        val currency = _state.value.snapshot.assets.firstOrNull { it.key == key }?.currency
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

    private fun exportTask(block: (LedgerRepository) -> String, onReady: (Result<String>) -> Unit) {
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

    companion object {
        private val CURRENCY_REGEX = Regex("^[A-Z]{3}$")
    }
}

private fun Throwable.userFacingMessage(): String {
    val raw = message?.trim().orEmpty()
    return raw.ifEmpty { this::class.java.simpleName.ifEmpty { "未知错误" } }
}
