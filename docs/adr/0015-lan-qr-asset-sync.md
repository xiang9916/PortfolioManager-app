# 局域网扫码覆盖仅同步投资资产数据且由 Mac 展示二维码

Mac 端与 Android 端需要在同一局域网下快速同步资产状态，但两端各有独有数据（Mac 独有财务分析季报与优化历史，Android 独有资金/信用/应收/应付账本与交易流水）。我们约定扫码覆盖只传输并全量覆盖双端共有的投资资产数据（`assets`、`holdings`、`strategy_groups`、`quotes`、`fx_rates`、`dividends`、`dividend_fetch_meta`），各自保留平台独有数据；交互上统一由 Mac 端启动临时局域网 HTTP 服务并展示带一次性令牌与方向标识（发送到 Android / 从 Android 接收）的二维码、Android 端扫码发起，且接收端在摘要确认并自动创建本地快照备份后才执行覆盖，避免 Mac 摄像头扫码困难与误扫覆写风险。
