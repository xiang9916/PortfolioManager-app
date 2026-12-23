import SwiftUI

/// 顶部状态提示浮层（资产总览、特别关注等页面共用）：毛玻璃胶囊 + 3 秒自动淡出。
struct StatusOverlayView: View {
    @Bindable var store: AppStore

    var body: some View {
        Group {
            if let msg = store.statusMessage {
                HStack(spacing: 6) {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Text(msg)
                        .font(.caption.weight(.medium))
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 7)
                .background(.ultraThinMaterial, in: Capsule())
                .overlay(Capsule().strokeBorder(.primary.opacity(0.08), lineWidth: 0.75))
                .shadow(color: .black.opacity(0.08), radius: 8, y: 3)
                .padding(.top, 10)
                .transition(.move(edge: .top).combined(with: .opacity))
                .task(id: msg) {
                    try? await Task.sleep(for: .seconds(3))
                    if store.statusMessage == msg { store.statusMessage = nil }
                }
            }
        }
        .animation(.easeInOut(duration: 0.2), value: store.statusMessage)
    }
}
