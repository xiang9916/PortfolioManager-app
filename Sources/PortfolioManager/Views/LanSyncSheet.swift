import SwiftUI
import AppKit
import CoreImage.CIFilterBuiltins
import PortfolioCore

/// 局域网扫码双向覆盖同步弹窗（ADR 0015）。
/// 固定尺寸 + 内部滚动，避免内容撑破窗口。
public struct LanSyncSheet: View {
    @Bindable var store: AppStore
    @Environment(\.dismiss) private var dismiss
    @State private var copiedHint = false

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // 顶部固定栏
            HStack {
                Label("局域网扫码同步", systemImage: "qrcode")
                    .font(.title3).fontWeight(.semibold)
                Spacer()
                Button("关闭") {
                    store.stopLanSync()
                    dismiss()
                }
                .keyboardShortcut(.cancelAction)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 14)

            Divider()

            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Picker("同步方向", selection: Binding(
                        get: { store.lanSyncDirection },
                        set: { store.startLanSync(direction: $0) }
                    )) {
                        Text("Mac → Android（发送到手机）").tag(LanSyncDirection.macToAndroid)
                        Text("Android → Mac（从手机接收）").tag(LanSyncDirection.androidToMac)
                    }
                    .pickerStyle(.segmented)

                    Text(store.lanSyncDirection == .macToAndroid
                         ? "用 Android 端「设置 → 局域网扫码同步」扫描下方二维码，手机确认后将以本机投资资产覆盖手机端（保留手机记账流水与账户）。"
                         : "用 Android 端「设置 → 局域网扫码同步」扫描下方二维码推送手机端资产；本机收到后将弹出摘要确认，并先自动创建本地快照备份再覆盖（保留财务分析季报）。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)

                    if let err = store.lanSyncError {
                        Label(err, systemImage: "exclamationmark.triangle.fill")
                            .font(.callout)
                            .foregroundStyle(.red)
                            .padding(10)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(Color.red.opacity(0.08), in: RoundedRectangle(cornerRadius: 8))
                    }

                    if let preview = store.pendingLanSyncPreview {
                        receiveConfirmCard(preview)
                    } else if let session = store.lanSyncSession {
                        qrCard(session)
                    } else {
                        ProgressView("正在启动局域网同步服务…")
                            .frame(maxWidth: .infinity, minHeight: 220)
                    }
                }
                .padding(20)
            }

            Divider()

            HStack {
                if let status = store.lanSyncStatus {
                    Text(status)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(1)
                }
                Spacer()
                Button {
                    store.startLanSync(direction: store.lanSyncDirection)
                } label: {
                    Label("刷新令牌", systemImage: "arrow.clockwise")
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 12)
        }
        .frame(width: 480, height: 560)
        .onAppear {
            if store.lanSyncSession == nil {
                store.startLanSync(direction: store.lanSyncDirection)
            }
        }
        .onDisappear {
            store.stopLanSync()
        }
    }

    @ViewBuilder
    private func qrCard(_ session: LanSyncSessionInfo) -> some View {
        VStack(spacing: 12) {
            if let img = makeQRImage(from: session.qrPayloadJSON) {
                Image(nsImage: img)
                    .interpolation(.none)
                    .resizable()
                    .scaledToFit()
                    .frame(width: 210, height: 210)
                    .padding(12)
                    .background(Color.white, in: RoundedRectangle(cornerRadius: 12))
                    .shadow(color: .black.opacity(0.08), radius: 6, y: 2)
            }
            HStack(spacing: 8) {
                Text("\(session.localIP):\(session.port)")
                    .font(.caption).monospaced()
                    .foregroundStyle(.secondary)
                Button(copiedHint ? "已复制配对码" : "复制配对码") {
                    NSPasteboard.general.clearContents()
                    NSPasteboard.general.setString(session.qrPayloadJSON, forType: .string)
                    copiedHint = true
                    Task {
                        try? await Task.sleep(for: .seconds(2))
                        copiedHint = false
                    }
                }
                .buttonStyle(.link)
                .font(.caption)
            }
            Text("请确保 Mac 与 Android 连接同一 Wi-Fi / 局域网")
                .font(.caption2)
                .foregroundStyle(.tertiary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 12))
    }

    @ViewBuilder
    private func receiveConfirmCard(_ preview: AssetSyncPreview) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("收到手机端资产数据，等待确认覆盖", systemImage: "arrow.down.doc.fill")
                .font(.headline)
                .foregroundStyle(.orange)
            Divider()
            summaryLine("来源设备", preview.deviceName)
            summaryLine("导出时间", preview.exportedAt)
            summaryLine("标的数量", "\(preview.assetCount) 只")
            summaryLine("持仓记录", "\(preview.holdingCount) 条")
            summaryLine("策略分组", "\(preview.strategyGroupCount) 个")
            Text("确认后将先自动保存一份本机数据库快照，再全量覆盖本机投资资产数据；财务分析季报与收益期间将完整保留。")
                .font(.caption)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            HStack {
                Spacer()
                Button("忽略") { store.rejectLanSyncImport() }
                Button("自动备份并确认覆盖") { store.confirmLanSyncImport() }
                    .buttonStyle(.borderedProminent)
            }
        }
        .padding(16)
        .background(Color.orange.opacity(0.08), in: RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color.orange.opacity(0.3), lineWidth: 1))
    }

    private func summaryLine(_ title: String, _ value: String) -> some View {
        HStack {
            Text(title).foregroundStyle(.secondary)
            Spacer()
            Text(value).monospacedDigit()
        }
        .font(.subheadline)
    }

    private func makeQRImage(from text: String) -> NSImage? {
        let context = CIContext()
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }
        let transform = CGAffineTransform(scaleX: 8, y: 8)
        let scaled = output.transformed(by: transform)
        guard let cgImage = context.createCGImage(scaled, from: scaled.extent) else { return nil }
        return NSImage(cgImage: cgImage, size: NSSize(width: scaled.extent.width, height: scaled.extent.height))
    }
}
