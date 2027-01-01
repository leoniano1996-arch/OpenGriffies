import SwiftUI

struct GridView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOverEnabled
    @StateObject private var router = Router()
    @State private var showFilters = false
    @State private var showViews = false

    private enum ScrollAnchor: Hashable { case top }

    private let columns = [GridItem(.adaptive(minimum: 110), spacing: 2)]

    private var shown: [Card] { model.visibleCards }

    var body: some View {
        NavigationStack(path: $router.path) {
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(spacing: 8) {
                        WarningBanner(lines: model.gridWarnings)
                            .padding(.horizontal, 8)
                        if model.filters.isActive && !model.cards.isEmpty {
                            HStack {
                                Text("Showing \(shown.count) of \(model.cards.count)")
                                    .foregroundStyle(Color.cbMuted)
                                Spacer()
                                Button("Clear filters") { model.filters = GridFilters() }
                            }
                            .font(.footnote)
                            .padding(.horizontal, 10)
                        }
                        if shown.isEmpty && model.gridLoadedOnce && !model.loadingGrid {
                            ContentUnavailableView(
                                "No one here yet",
                                systemImage: "person.2.slash",
                                description: Text(model.filters.isActive ? "No one matches these filters." : "Pull down to refresh, or turn on Live location.")
                            )
                            .padding(.top, 60)
                        }
                        LazyVGrid(columns: columns, spacing: 2) {
                            ForEach(shown) { card in
                                CardCell(card: card) { router.openProfile(card) }
                            }
                        }
                        .focusSection()
                    }
                    .id(ScrollAnchor.top)
                }
                .background(Color.cbBackground)
                .refreshable { await model.refreshGrid() }
                .overlay {
                    if model.loadingGrid && model.cards.isEmpty { ProgressView() }
                }
                .navigationTitle("Nearby")
                .inlineTitle()
                .routeDestinations()
                .toolbar {
                    if !showFilters && !showViews && router.path.isEmpty && shown.count > 12 {
                        ToolbarItem(placement: .primaryAction) {
                            Button("Scroll to top of Nearby", systemImage: "arrow.up.to.line") {
                                proxy.scrollTo(ScrollAnchor.top, anchor: .top)
                            }
                            .keyboardShortcut(.upArrow, modifiers: [.command, .shift])
                        }
                    }
                    if voiceOverEnabled && router.path.isEmpty && !showFilters && !showViews {
                        ToolbarItem(placement: .primaryAction) {
                            Button("Refresh Nearby", systemImage: "arrow.clockwise") {
                                Task { await model.refreshGrid() }
                            }
                            .disabled(model.loadingGrid || !model.signedInAnywhere)
                        }
                    }
                    ToolbarItem(placement: .navigation) {
                        LocationMenu()
                    }
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            showViews = true
                        } label: {
                            Image(systemName: "flame")
                                .overlay(alignment: .topTrailing) {
                                    if let total = model.grindrViews?.total, total > 0 {
                                        Text("\(min(total, 99))")
                                            .font(.system(size: 10, weight: .bold))
                                            .foregroundStyle(Color.cbInk)
                                            .padding(3)
                                            .background(Color.cbGrindr, in: Circle())
                                            .offset(x: 9, y: -8)
                                    }
                                }
                        }
                        .accessibilityLabel("Grindr recent views")
                    }
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            router.openHarem()
                        } label: {
                            Image(systemName: "heart")
                                .overlay(alignment: .topTrailing) {
                                    if !model.harem.isEmpty {
                                        Text("\(model.harem.count)")
                                            .font(.system(size: 10, weight: .bold))
                                            .foregroundStyle(Color.cbInk)
                                            .padding(3)
                                            .background(Color.cbDanger, in: Circle())
                                            .offset(x: 9, y: -8)
                                    }
                                }
                        }
                        .accessibilityLabel("Harem")
                    }
                    ToolbarItem(placement: .primaryAction) {
                        Button {
                            showFilters = true
                        } label: {
                            Image(systemName: model.filters.isActive
                                  ? "line.3.horizontal.decrease.circle.fill"
                                  : "line.3.horizontal.decrease.circle")
                                .overlay(alignment: .topTrailing) {
                                    if model.filters.count > 0 {
                                        Text("\(model.filters.count)")
                                            .font(.system(size: 10, weight: .bold))
                                            .foregroundStyle(Color.cbInk)
                                            .padding(3)
                                            .background(Color.cbBlue, in: Circle())
                                            .offset(x: 8, y: -8)
                                    }
                                }
                        }
                        .accessibilityLabel("Filters")
                    }
                }
                .sheet(isPresented: $showFilters) {
                    FiltersView()
                        .presentationDetents([.large])
                }
                .sheet(isPresented: $showViews) {
                    ViewsView()
                }
                .task {
                    if !model.gridLoadedOnce { await model.refreshAll() }
                }
                .task {
                    await model.refreshGrindrViews()
                }
            }
        }
        .environmentObject(router)
    }
}

struct CardCell: View {
    @EnvironmentObject private var model: AppModel
    let card: Card
    var onOpen: () -> Void = {}

    var body: some View {
        Color.cbCard
            .aspectRatio(1, contentMode: .fit)
            .overlay {
                RemoteImage(urls: card.photo, onTap: onOpen, eyeSize: 28,
                            openActionLabel: Text("Open profile for \(profileName)"),
                            seed: card.id)
            }
            .clipped()
            .overlay(alignment: .bottomLeading) {
                Text(caption)
                    .font(.caption.weight(.semibold))
                    .lineLimit(1)
                    .onlineGlow(card.online)
                .foregroundStyle(.white)
                .padding(6)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(LinearGradient(colors: [.clear, .black.opacity(0.75)], startPoint: .top, endPoint: .bottom))
                .allowsHitTesting(false)
            }
            .overlay(alignment: .topLeading) {
                SourceTag(source: card.source, tint: model.accountColor(card.source == .grindr ? "grindr" : (card.accountKey.isEmpty ? nil : card.accountKey)))
                    .padding(5)
                    .allowsHitTesting(false)
            }
            .overlay(alignment: .topTrailing) {
                if card.unread > 0 {
                    Text("\(card.unread)")
                        .font(.caption2.bold())
                        .padding(.horizontal, 6)
                        .padding(.vertical, 2)
                        .background(Color.cbBlue, in: Capsule())
                        .foregroundStyle(Color.cbInk)
                        .padding(4)
                        .allowsHitTesting(false)
                }
            }
            .contentShape(Rectangle())
    }

    private var profileName: String {
        let identity = card.name.isEmpty ? card.source.label : "\(card.name), \(card.source.label)"
        return card.age.map { "\(identity), \($0)" } ?? identity
    }

    private var caption: String {
        var parts: [String] = []
        if !card.name.isEmpty { parts.append(card.name) }
        if let age = card.age { parts.append("\(age)") }
        if let miles = Units.miles(card.distanceMiles) { parts.append(miles) }
        return parts.joined(separator: " · ")
    }
}

struct LocationMenu: View {
    @EnvironmentObject private var model: AppModel
    @State private var showMap = false

    var body: some View {
        Menu {
            Button {
                Task { await model.useLiveLocation() }
            } label: {
                Label(model.locationMode == .live ? "Update live location" : "Use live location", systemImage: "location.fill")
            }
            Button {
                showMap = true
            } label: {
                Label("Choose on map…", systemImage: "map")
            }
            Button {
                Task { await model.useHomeLocation() }
            } label: {
                Label("Use Sniffies account location", systemImage: "house.fill")
            }
            .disabled(model.sniffiesEmail == nil)
        } label: {
            if model.updatingLocation {
                ProgressView()
            } else {
                Image(systemName: model.locationMode == .home ? "location" : (model.locationMode == .pin ? "mappin.circle.fill" : "location.fill"))
            }
        }
        .sheet(isPresented: $showMap) { MapPickerView() }
    }
}
