import SwiftUI
import PortfolioCore

/// 策略分组图标与配色（Mac 与 Android 共用同一组 icon key）。
public enum StrategyGroupStyle {
    public struct IconOption: Identifiable, Hashable, Sendable {
        public let key: String
        public let symbol: String
        public let label: String
        public let color: Color
        public var id: String { key }
    }

    public static let options: [IconOption] = [
        IconOption(key: "folder", symbol: "folder.fill", label: "默认", color: .indigo),
        IconOption(key: "shield", symbol: "checkmark.shield.fill", label: "稳健", color: .blue),
        IconOption(key: "chart", symbol: "chart.line.uptrend.xyaxis", label: "成长", color: .purple),
        IconOption(key: "dividend", symbol: "banknote.fill", label: "红利", color: .teal),
        IconOption(key: "globe", symbol: "globe.asia.australia.fill", label: "全球", color: .cyan),
        IconOption(key: "star", symbol: "star.fill", label: "核心", color: .orange),
        IconOption(key: "flame", symbol: "flame.fill", label: "进取", color: .red),
        IconOption(key: "leaf", symbol: "leaf.fill", label: "防守", color: .green),
    ]

    public static func symbol(for key: String) -> String {
        options.first(where: { $0.key == key })?.symbol ?? "folder.fill"
    }

    public static func color(for key: String) -> Color {
        options.first(where: { $0.key == key })?.color ?? .indigo
    }
}

/// 分组管理弹窗：新建、重命名、选图标、拖动排序、删除（删除后组内标的自动移回默认分组）。
public struct StrategyGroupManagementSheet: View {
    @Bindable var store: AppStore
    @Environment(\.dismiss) private var dismiss

    @State private var newName = ""
    @State private var newIcon = "shield"
    @State private var editingGroup: StrategyGroup?
    @State private var editName = ""
    @State private var editIcon = "folder"

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Label("策略分组管理", systemImage: "slider.horizontal.3")
                    .font(.title3).fontWeight(.semibold)
                Spacer()
                Button("完成") { dismiss() }
                    .keyboardShortcut(.defaultAction)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 14)

            Divider()

            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    TextField("新建策略分组名称（如：稳健套利策略）", text: $newName)
                        .textFieldStyle(.roundedBorder)
                    Picker("", selection: $newIcon) {
                        ForEach(StrategyGroupStyle.options) { opt in
                            Label(opt.label, systemImage: opt.symbol).tag(opt.key)
                        }
                    }
                    .labelsHidden()
                    .frame(width: 96)
                    Button("新建") {
                        store.createStrategyGroup(name: newName, icon: newIcon)
                        newName = ""
                    }
                    .disabled(newName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }

                Text("拖动自定义分组可调整展示顺序；删除分组时，组内持仓自动移回「默认分组」，不会删除标的。")
                    .font(.caption)
                    .foregroundStyle(.secondary)

                List {
                    let customGroups = store.strategyGroups.filter { !$0.isDefault }
                    ForEach(customGroups) { group in
                        groupRow(group)
                    }
                    .onMove { source, destination in
                        var ids = customGroups.map(\.id)
                        ids.move(fromOffsets: source, toOffset: destination)
                        store.reorderStrategyGroups(ids: ids)
                    }

                    if let def = store.strategyGroups.first(where: \.isDefault) {
                        HStack(spacing: 10) {
                            Image(systemName: StrategyGroupStyle.symbol(for: def.icon))
                                .foregroundStyle(StrategyGroupStyle.color(for: def.icon))
                                .frame(width: 20)
                            Text(def.name)
                            Text("系统内置 · 空态自动隐藏")
                                .font(.caption)
                                .foregroundStyle(.tertiary)
                            Spacer()
                            let cnt = store.strategyGroupSummaries.first(where: { $0.id == def.id })?.assetCount ?? 0
                            Text("\(cnt) 个标的")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                        }
                        .padding(.vertical, 2)
                    }
                }
                .listStyle(.inset(alternatesRowBackgrounds: true))
            }
            .padding(20)
        }
        .frame(width: 500, height: 500)
        .sheet(item: $editingGroup) { grp in
            VStack(alignment: .leading, spacing: 14) {
                Text("编辑策略分组").font(.headline)
                TextField("分组名称", text: $editName).textFieldStyle(.roundedBorder)
                Picker("图标", selection: $editIcon) {
                    ForEach(StrategyGroupStyle.options) { opt in
                        Label(opt.label, systemImage: opt.symbol).tag(opt.key)
                    }
                }
                HStack {
                    Spacer()
                    Button("取消") { editingGroup = nil }
                    Button("保存") {
                        var updated = grp
                        updated.name = editName.trimmingCharacters(in: .whitespacesAndNewlines)
                        updated.icon = editIcon
                        if !updated.name.isEmpty {
                            store.upsertStrategyGroup(updated)
                        }
                        editingGroup = nil
                    }
                    .keyboardShortcut(.defaultAction)
                }
            }
            .padding(20)
            .frame(width: 340)
        }
    }

    @ViewBuilder
    private func groupRow(_ group: StrategyGroup) -> some View {
        let cnt = store.strategyGroupSummaries.first(where: { $0.id == group.id })?.assetCount ?? 0
        HStack(spacing: 10) {
            Image(systemName: StrategyGroupStyle.symbol(for: group.icon))
                .foregroundStyle(StrategyGroupStyle.color(for: group.icon))
                .frame(width: 20)
            Text(group.name).fontWeight(.medium)
            Spacer()
            Text("\(cnt) 个标的")
                .font(.caption)
                .foregroundStyle(.secondary)
            Button {
                editName = group.name
                editIcon = group.icon
                editingGroup = group
            } label: {
                Image(systemName: "pencil")
            }
            .buttonStyle(.borderless)
            .help("重命名或更换图标")

            Button(role: .destructive) {
                store.deleteStrategyGroup(id: group.id)
            } label: {
                Image(systemName: "trash")
            }
            .buttonStyle(.borderless)
            .help("删除分组（组内标的移回默认分组）")
        }
        .padding(.vertical, 2)
    }
}

/// 策略配置弹窗：批量将投资标的分配到对应策略分组。
public struct StrategyAssignSheet: View {
    @Bindable var store: AppStore
    @Environment(\.dismiss) private var dismiss
    @State private var drafts: [String: String] = [:]

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Label("策略配置（批量归组）", systemImage: "gearshape")
                    .font(.title3).fontWeight(.semibold)
                Spacer()
                Button("取消") { dismiss() }
                Button("保存配置") { saveAll() }
                    .buttonStyle(.borderedProminent)
                    .keyboardShortcut(.defaultAction)
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 14)

            Divider()

            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    Text("为每只持仓选择所属策略分组；未指定的存量标的默认归入「默认分组」。")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .padding(.bottom, 4)

                    ForEach(store.perspectives) { row in
                        HStack(spacing: 12) {
                            Circle().fill(AssetClassStyle.color(row.assetClass)).frame(width: 8, height: 8)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(row.name).font(.subheadline).lineLimit(1)
                                Text(row.assetKey).font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            Picker("", selection: Binding(
                                get: { drafts[row.assetKey] ?? row.strategyGroupId },
                                set: { drafts[row.assetKey] = $0 }
                            )) {
                                ForEach(store.strategyGroups) { grp in
                                    Text(grp.name).tag(grp.id)
                                }
                            }
                            .labelsHidden()
                            .frame(width: 190)
                        }
                        .padding(.vertical, 4)
                        Divider()
                    }
                }
                .padding(20)
            }
        }
        .frame(width: 540, height: 540)
        .onAppear {
            var initMap: [String: String] = [:]
            for row in store.perspectives {
                initMap[row.assetKey] = row.strategyGroupId
            }
            drafts = initMap
        }
    }

    private func saveAll() {
        // 按目标分组批量提交
        var byGroup: [String: [String]] = [:]
        for row in store.perspectives {
            let target = drafts[row.assetKey] ?? row.strategyGroupId
            if target != row.strategyGroupId {
                byGroup[target, default: []].append(row.assetKey)
            }
        }
        for (groupId, keys) in byGroup {
            store.assignAssetsToStrategyGroup(assetKeys: keys, groupId: groupId)
        }
        dismiss()
    }
}
