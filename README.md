# PortfolioManager

原生 macOS（SwiftUI）个人投资组合管理应用，把 Finance 工作软件化。

## 模块与能力
- 模块1 资产总览：总市值 / 总成本（境内·境外各一套）、大类资产分布、历史财务、图表
- 模块2 资产明细：每个标的状态（含市场 / 池 / 成本 / 股息明细）
- 能力1 自动抓数 / 能力2 优化集成 / 能力3 数据安全 / 能力4 财务分析

> 领域术语表见 [CONTEXT.md](CONTEXT.md)，架构决策见 [docs/adr/](docs/adr/)。

## 结构
- Sources/PortfolioCore —— 纯逻辑库（模型 / SQLite / 数据源 / 备份 / 优化器 sidecar）
- Sources/PortfolioManager —— SwiftUI UI 层
- Sources/pm-cli —— 无 UI 的 CLI（可 headless 验证核心逻辑）
- Optimizer/scripts —— vendored 的 portfolio-optimizer Python 脚本链（入口与数据装配）
- Optimizer/portfolio_system —— 纯计算内核 + 调用器 + services（ADR 0003）
- Optimizer/data —— 离线校准数据（calibrated_params.json）
- scripts/ —— Info.plist、图标生成、打包脚本

## 构建
```bash
swift build                    # 编译核心库 + CLI + SwiftUI 可执行
swift run pm-cli --self-test   # 自测
swift build -c release         # release 构建
bash scripts/build_dev.sh      # 预览用：debug + 真实 SDK 版本戳（见下）
```

> **预览一定要用 `scripts/build_dev.sh`，不要直接 `swift build`。** SwiftPM 会把
> deployment target 当成 SDK 版本写进 `LC_BUILD_VERSION`（实测 `minos 14.0 / sdk 14.0`），
> macOS 据此判定「用旧 SDK 构建」并启用兼容外观（TabView 标签栏落到标题下方、窗口标题常显），
> 于是本地看到的界面和用户装到的不是一回事，截图核对也就失去意义。该脚本与
> `scripts/build_app.sh` 用**一字不差**的 `-platform_version macos 14.0 <当前 SDK>`，
> 并在构建后打印实际写进二进制的 `minos / sdk` 供核对。

## 打包 .app（Phase 8）
```bash
bash scripts/build_app.sh              # 组装 dist/PortfolioManager.app + ad-hoc 签名
bash scripts/build_app.sh --with-venv  # 额外打包 Python venv（优化器 sidecar）
```

产物 `dist/PortfolioManager.app`（arm64，最低 macOS 14）。首次运行数据落在
`~/Library/Application Support/PortfolioManager/`。正式分发需 Developer ID 签名 + 公证
（`notarytool`），见 docs/specs/。

## CLI 命令（pm-cli）
```
pm-cli extract <表格文件路径>                        # 从外部表格提取
pm-cli import [db] [extract.json]                     # 导入持仓到 SQLite
pm-cli refresh [db] [keys...]                         # 抓行情落库
pm-cli optimize [extract.json] [--total-assets N]     # 运行优化器
pm-cli optimize [extract.json] --test-tickers NFLX,0700.HK --test-class active
                                                      # 新标的测试: 临时加入标的重跑优化
                                                      # --test-class broad|strategy|active 决定 μ 的构造:
                                                      #   broad=宽基/大类(50%历史+50%先验, 截断 0~20%, 全历史窗口)
                                                      #   strategy=策略指数(67%历史+33%先验, 截断 -5~30%, 20 年窗口)
                                                      #   active=个股/主动(100%历史, 截断 -10~40%, 10 年窗口, 单标的上限 10%)
                                                      # 缺省 active; 测试标的没有登记先验/下限, 选前两类会退化为纯历史并给出提示
pm-cli overview [db]                                  # 总市值/总成本 + 资产分布/历史表现
pm-cli financials [db]                                # 财务分析
pm-cli backup|list|restore|export|import-json|export-csv|daily-backup  # 数据安全
```

## License（MITNC-1.0）

Copyright (c) 2025-2026 xiang9916

本程序采用 **MIT + No Claude License（MITNC-1.0）**，SPDX 标识 `LicenseRef-MITNC-1.0`。除许可证第 2 节所列排除方外，任何人可按 MIT 式条款使用、复制、修改和分发；本程序不附带任何担保。

许可证全文见仓库根目录 [LICENSE](LICENSE)（上游：<https://github.com/the-shop/mitnc>）。此前已按 GPL-3.0 分发的版本，其接收者仍可依 GPL-3.0 使用。

打包产物中随附的第三方组件（例如 `Optimizer/.venv` 内的 Python 库）
归其原作者所有，仍适用各自的原始开源许可证。
