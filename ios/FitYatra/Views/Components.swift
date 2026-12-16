import SwiftUI
import Charts
import FitYatraCore

struct SectionCard<Content: View, Action: View>: View {
    var title: String?
    @ViewBuilder var action: () -> Action
    @ViewBuilder var content: () -> Content

    init(_ title: String? = nil, @ViewBuilder action: @escaping () -> Action = { EmptyView() }, @ViewBuilder content: @escaping () -> Content) {
        self.title = title; self.action = action; self.content = content
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if title != nil || Action.self != EmptyView.self {
                HStack {
                    if let title { Text(title).font(.headline) }
                    Spacer()
                    action()
                }
            }
            content()
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).stroke(Color.primary.opacity(0.06), lineWidth: 1))
        .shadow(color: .black.opacity(0.04), radius: 8, y: 2)
    }
}

struct StatTile: View {
    var label: String
    var value: String
    var body: some View {
        VStack(spacing: 2) {
            Text(value).font(.title3.bold()).fontDesign(.rounded).lineLimit(1).minimumScaleFactor(0.6)
            Text(label).font(.caption).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 14)
        .background(
            LinearGradient(colors: [Color.teal.opacity(0.16), Color.indigo.opacity(0.10)], startPoint: .topLeading, endPoint: .bottomTrailing),
            in: RoundedRectangle(cornerRadius: 18, style: .continuous)
        )
    }
}

/** Colour for a 0-100 score. */
func scoreColor(_ score: Int) -> Color {
    switch score {
    case 75...: return .green
    case 55...: return .yellow
    case 35...: return .orange
    default: return .red
    }
}

/** Colour for a 1-10 readiness score. */
func readinessColor(_ score: Int) -> Color {
    switch score {
    case 8...: return .green
    case 6...7: return .yellow
    case 4...5: return .orange
    default: return .red
    }
}

struct ScoreBadge: View {
    var text: String
    var color: Color
    var caption: String?
    var size: CGFloat = 56
    var body: some View {
        VStack(spacing: 2) {
            Text(text)
                .font(.system(size: size * 0.38, weight: .bold, design: .rounded))
                .frame(width: size, height: size)
                .background(RadialGradient(colors: [color.opacity(0.08), color.opacity(0.28)], center: .center, startRadius: 0, endRadius: size / 2), in: Circle())
                .overlay(Circle().stroke(AngularGradient(colors: [color.opacity(0.6), color, color.opacity(0.6)], center: .center), lineWidth: max(3, size / 14)))
            if let caption { Text(caption).font(.caption2).foregroundStyle(.secondary) }
        }
    }
}

struct Pill: View {
    var text: String
    var color: Color = .secondary
    var body: some View {
        Text(text).font(.caption.weight(.semibold))
            .padding(.horizontal, 10).padding(.vertical, 4)
            .background(color.opacity(0.16), in: Capsule())
    }
}

struct EmptyState: View {
    var text: String
    var body: some View {
        Text(text).foregroundStyle(.secondary).multilineTextAlignment(.center)
            .frame(maxWidth: .infinity).padding(24)
    }
}

/** 1-5 picker with labels at each end. */
struct ScaleRow: View {
    var label: String
    @Binding var value: Int
    var low: String
    var high: String
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.subheadline)
            Picker(label, selection: $value) { ForEach(1...5, id: \.self) { Text("\($0)").tag($0) } }
                .pickerStyle(.segmented)
            HStack { Text(low); Spacer(); Text(high) }.font(.caption2).foregroundStyle(.secondary)
        }
    }
}

struct ValueStepper: View {
    var label: String
    var value: String
    var minus: () -> Void
    var plus: () -> Void
    var body: some View {
        VStack(spacing: 4) {
            Text(label).font(.caption).foregroundStyle(.secondary)
            HStack(spacing: 14) {
                Button(action: minus) { Image(systemName: "minus.circle.fill").font(.title2) }
                Text(value).font(.title3.monospacedDigit().bold()).frame(minWidth: 56)
                Button(action: plus) { Image(systemName: "plus.circle.fill").font(.title2) }
            }
            .buttonStyle(.borderless)
        }
    }
}

/** Coach replies are plain text with short heading lines and '-' bullets. */
struct CoachText: View {
    var text: String
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            ForEach(Array(text.components(separatedBy: "\n").enumerated()), id: \.offset) { _, line in
                let t = line.trimmingCharacters(in: .whitespaces)
                if t.isEmpty {
                    Spacer().frame(height: 4)
                } else if !t.hasPrefix("-") && !t.first!.isNumber && t.count < 40 && !t.hasSuffix(".") {
                    Text(t).font(.subheadline.bold()).padding(.top, 2)
                } else {
                    Text(line).font(.subheadline)
                }
            }
        }
        .textSelection(.enabled)
    }
}

struct ChartPoint: Identifiable {
    var label: String
    var date: Date
    var value: Double
    var id: Date { date }
}

struct LineChartView: View {
    var points: [ChartPoint]
    var suffix = ""
    var body: some View {
        if points.count < 2 {
            Text(points.isEmpty ? "No data yet." : "One entry so far: \(Progression.fmt(points[0].value))\(suffix)")
                .font(.caption).foregroundStyle(.secondary)
        } else {
            Chart(points) { p in
                LineMark(x: .value("Date", p.date), y: .value("Value", p.value))
                PointMark(x: .value("Date", p.date), y: .value("Value", p.value))
            }
            .chartYScale(domain: .automatic(includesZero: false))
            .frame(height: 180)
        }
    }
}

struct ChoiceRow: View {
    var title: String
    var subtitle: String?
    var selected: Bool
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack {
                Image(systemName: selected ? "largecircle.fill.circle" : "circle").foregroundStyle(selected ? Color.accentColor : .secondary)
                VStack(alignment: .leading) {
                    Text(title).foregroundStyle(.primary)
                    if let subtitle { Text(subtitle).font(.caption).foregroundStyle(.secondary) }
                }
                Spacer()
            }
            .padding(12)
            .background(selected ? Color.accentColor.opacity(0.12) : Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
    }
}

/** Chip-style multiple choice in a wrapping row. */
struct ChipPicker<T: Hashable>: View {
    var options: [T]
    @Binding var selection: T
    var label: (T) -> String
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                ForEach(options, id: \.self) { o in
                    Button(label(o)) { selection = o }
                        .buttonStyle(.bordered)
                        .tint(selection == o ? .accentColor : .gray)
                }
            }
        }
    }
}

func shortDate(_ d: Date) -> String { d.formatted(.dateTime.day().month(.abbreviated)) }
