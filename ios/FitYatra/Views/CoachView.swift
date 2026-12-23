import SwiftUI
import FitYatraCore

struct CoachView: View {
    @Environment(Store.self) private var store
    var autoRun: InsightType?
    @State private var question = ""
    @State private var didAutoRun = false
    @State private var opened: CoachInsight?

    var body: some View {
        let d = store.data
        List {
            Section {
                Text(store.aiOn ? "Using FitMonk AI coach. Your training summary is sent to FitMonk for each request. Videos never leave the phone."
                                : "Offline coach. Sign in to FitMonk in Settings for AI analysis.")
                    .font(.caption).foregroundStyle(.secondary)
                ForEach([InsightType.analysis, .recommendation, .recovery], id: \.self) { t in
                    Button { Task { await run(t) } } label: {
                        HStack {
                            Label(t.title, systemImage: icon(t))
                            Spacer()
                            if store.runningInsight == t { ProgressView() }
                        }
                    }
                    .disabled(store.runningInsight != nil)
                }
            }
            Section("Ask the coach") {
                TextField("e.g. Why has my bench press stalled?", text: $question, axis: .vertical)
                Button {
                    let q = question.trimmingCharacters(in: .whitespacesAndNewlines)
                    question = ""
                    Task { await run(.question, question: q) }
                } label: {
                    HStack { Text("Ask"); Spacer(); if store.runningInsight == .question { ProgressView() } }
                }
                .disabled(question.trimmingCharacters(in: .whitespaces).isEmpty || store.runningInsight != nil)
            }
            let insights = d.insightsNewestFirst
            if !insights.isEmpty {
                Section("History") {
                    ForEach(insights) { i in
                        Button { opened = i } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(i.title).foregroundStyle(.primary)
                                Text("\(i.createdAt.formatted(date: .abbreviated, time: .shortened)) · \(i.source == "rules" ? "offline coach" : i.source)")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        }
                    }
                    .onDelete { idx in idx.map { insights[$0] }.forEach { store.data.deleteInsight($0) } }
                }
            }
        }
        .navigationTitle("Coach")
        .sheet(item: $opened) { InsightSheet(insight: $0) }
        .task {
            if let t = autoRun, !didAutoRun { didAutoRun = true; await run(t) }
        }
    }

    private func run(_ t: InsightType, question: String? = nil) async {
        if let i = await store.runCoach(t, question: question) { opened = i }
    }

    private func icon(_ t: InsightType) -> String {
        switch t {
        case .analysis: return "chart.bar.doc.horizontal"
        case .recommendation: return "list.bullet.clipboard"
        case .recovery: return "bed.double"
        case .form: return "figure.strengthtraining.traditional"
        case .question: return "questionmark.bubble"
        }
    }
}

struct InsightSheet: View {
    @Environment(\.dismiss) private var dismiss
    let insight: CoachInsight
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    Text(insight.createdAt.formatted(date: .abbreviated, time: .shortened) + " · " + (insight.source == "rules" ? "offline coach" : insight.source))
                        .font(.caption).foregroundStyle(.secondary)
                    CoachText(text: insight.content)
                }
                .padding()
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .navigationTitle(insight.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
                ToolbarItem(placement: .primaryAction) { ShareLink(item: insight.content) }
            }
        }
    }
}
