import SwiftUI

struct ChatsView: View {
    @EnvironmentObject private var model: AppModel
    @StateObject private var router = Router()
    @State private var filter: InboxFilter = .all
    @State private var accountFilter: String? = nil
    @FocusState private var focusedAction: InboxAction?

    private enum InboxAction: Hashable {
        case profile(String), chat(String), options(String)
    }

    private enum InboxFilter: CaseIterable {
        case all, unread, online

        var label: LocalizedStringKey {
            switch self {
            case .all: return "All chats"
            case .unread: return "Unread"
            case .online: return "Online"
            }
        }

        var emptyMessage: LocalizedStringKey {
            self == .unread ? "No unread chats" : "No online chats"
        }

        func includes(_ conversation: Conversation) -> Bool {
            switch self {
            case .all: return true
            case .unread: return conversation.unread > 0
            case .online: return conversation.online
            }
        }
    }

    private var filteredConversations: [Conversation] {
        let matching = model.conversations.filter { convo in
            guard filter.includes(convo) else { return false }
            guard let accountFilter else { return true }
            return convo.accountKey == accountFilter
        }
        return matching.filter(isPinned) + matching.filter { !isPinned($0) }
    }

    private func accountLabel(for convo: Conversation) -> String? {
        guard convo.source == .sniffies, model.sendableSniffiesAccounts().count > 1 else { return nil }
        return model.sendableSniffiesAccounts().first { $0.key == convo.accountKey }?.shortName
    }

    private func isPinned(_ conversation: Conversation) -> Bool {
        model.inboxPinKey(for: conversation).map { model.inboxPins.contains($0) } ?? false
    }

    var body: some View {
        NavigationStack(path: $router.path) {
            ScrollViewReader { proxy in
                List {
                    if !model.chatWarnings.isEmpty {
                        WarningBanner(lines: model.chatWarnings)
                            .listRowBackground(Color.clear)
                    }
                    ForEach(filteredConversations, id: \.inboxID) { convo in
                        HStack(spacing: 12) {
                            // Tap the photo to open that person's profile.
                            Button {
                                router.openProfile(model.card(for: convo))
                            } label: {
                                RemoteImage(urls: convo.photo, eyeSize: 22, seed: convo.userId)
                                    .frame(width: 52, height: 52)
                                    .clipShape(Circle())
                                    .contentShape(Circle())
                                    .overlay(Circle().stroke(model.accountColor(convo.source == .sniffies ? (convo.accountKey.isEmpty ? nil : convo.accountKey) : "grindr"), lineWidth: 2))
                            }
                            .buttonStyle(.borderless)
                            .focused($focusedAction, equals: .profile(convo.inboxID))
                            .overlay {
                                if focusedAction == .profile(convo.inboxID) {
                                    Circle().strokeBorder(Color.cbBlue, lineWidth: 3)
                                        .allowsHitTesting(false)
                                        .accessibilityHidden(true)
                                }
                            }
                            .accessibilityLabel("Open profile for \(target(for: convo).title)")
                            NavigationLink(value: Route.chat(target(for: convo))) {
                                ConversationRow(
                                    convo: convo,
                                    pinned: isPinned(convo),
                                    tint: model.accountColor(convo.source == .sniffies ? (convo.accountKey.isEmpty ? nil : convo.accountKey) : "grindr"),
                                    accountLabel: accountLabel(for: convo)
                                )
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .focused($focusedAction, equals: .chat(convo.inboxID))
                            .overlay {
                                if focusedAction == .chat(convo.inboxID) {
                                    RoundedRectangle(cornerRadius: 8).strokeBorder(Color.cbBlue, lineWidth: 2)
                                        .allowsHitTesting(false)
                                        .accessibilityHidden(true)
                                }
                            }
                            if let key = model.inboxPinKey(for: convo) {
                                let pinned = model.inboxPins.contains(key)
                                Menu {
                                    Button(pinned ? LocalizedStringKey("Unpin chat") : LocalizedStringKey("Pin chat"), systemImage: pinned ? "pin.slash" : "pin") {
                                        model.setInboxPinned(!pinned, conversation: convo, expectedKey: key)
                                    }
                                } label: {
                                    Image(systemName: "ellipsis.circle")
                                        .frame(width: 44, height: 44)
                                        .contentShape(Rectangle())
                                }
                                .buttonStyle(.borderless)
                                .focused($focusedAction, equals: .options(convo.inboxID))
                                .overlay {
                                    if focusedAction == .options(convo.inboxID) {
                                        Circle().strokeBorder(Color.cbBlue, lineWidth: 2)
                                            .allowsHitTesting(false)
                                            .accessibilityHidden(true)
                                    }
                                }
                                .accessibilityLabel("Chat options for \(target(for: convo).title)")
                            }
                        }
                        .id(convo.inboxID)
                        .listRowBackground(Color.cbBackground)
                    }
                }
                .listStyle(.plain)
                .scrollContentBackground(.hidden)
                .focusSection()
                .background(Color.cbBackground)
                .overlay {
                    if model.conversations.isEmpty {
                        if model.loadingChats {
                            ProgressView()
                        } else {
                            ContentUnavailableView("No chats yet", systemImage: "bubble.left.and.bubble.right",
                                                   description: Text("Messages from Sniffies and Grindr show up here."))
                        }
                    } else if filteredConversations.isEmpty {
                        VStack(spacing: 12) {
                            Label(filter == .all && accountFilter != nil ? LocalizedStringKey("No chats in this account") : filter.emptyMessage,
                                  systemImage: "line.3.horizontal.decrease.circle")
                                .foregroundStyle(Color.cbMuted)
                            Button("Show all chats") { filter = .all; accountFilter = nil }
                        }
                    }
                }
                .refreshable { await model.refreshChats() }
                .navigationTitle("Chats")
                .inlineTitle()
                .toolbar {
                    ToolbarItemGroup(placement: .primaryAction) {
                        if filteredConversations.count > 12, let first = filteredConversations.first {
                            Button("Scroll to top of chats", systemImage: "arrow.up.to.line") {
                                proxy.scrollTo(first.inboxID, anchor: .top)
                            }
                            .keyboardShortcut(.upArrow, modifiers: [.command, .shift])
                        }
                        Button("Refresh chats", systemImage: "arrow.clockwise") {
                            Task { await model.refreshChats() }
                        }
                        .keyboardShortcut("r", modifiers: .command)
                        .disabled(model.loadingChats)
                        Menu {
                            Picker("Chat filter", selection: $filter) {
                                ForEach(InboxFilter.allCases, id: \.self) { filter in
                                    Text(filter.label).tag(filter)
                                }
                            }
                            Divider()
                            Button {
                                accountFilter = nil
                            } label: {
                                HStack {
                                    Text("All accounts")
                                    if accountFilter == nil { Image(systemName: "checkmark") }
                                }
                            }
                            ForEach(model.sendableSniffiesAccounts()) { account in
                                Button {
                                    accountFilter = account.key
                                } label: {
                                    HStack(spacing: 6) {
                                        Circle().fill(model.accountColor(account.key)).frame(width: 10, height: 10)
                                        Text(account.shortName)
                                        if accountFilter == account.key { Image(systemName: "checkmark") }
                                    }
                                }
                            }
                        } label: {
                            Image(systemName: (filter == .all && accountFilter == nil) ? "line.3.horizontal.decrease.circle" : "line.3.horizontal.decrease.circle.fill")
                        }
                        .accessibilityLabel("Filter chats")
                        .accessibilityValue(Text(filter.label))
                    }
                }
            }
            .routeDestinations()
            .onChange(of: model.pendingChat) { _, target in
                openPending(target)
            }
            .task {
                openPending(model.pendingChat)
                // Keep the list fresh while it is on screen.
                while !Task.isCancelled {
                    await model.refreshChats()
                    try? await Task.sleep(for: .seconds(20))
                }
            }
        }
        .environmentObject(router)
    }

    /// Open a chat that a widget link asked for.
    private func openPending(_ target: ChatTarget?) {
        guard let target else { return }
        router.openChat(target)
        model.pendingChat = nil
    }

    private func target(for convo: Conversation) -> ChatTarget {
        model.chatTarget(for: convo)
    }
}

private extension Conversation {
    var inboxID: String { "\(source):\(conversationId):\(accountKey)" }
}

struct ConversationRow: View {
    let convo: Conversation
    let pinned: Bool
    var tint: Color? = nil
    var accountLabel: String? = nil

    private var chatState: Text {
        switch (pinned, convo.online) {
        case (true, true): Text("Pinned, online")
        case (true, false): Text("Pinned")
        case (false, true): Text("Online")
        case (false, false): Text(verbatim: "")
        }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 6) {
                SourceTag(source: convo.source, tint: tint)
                if let accountLabel {
                    Text(accountLabel)
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(tint ?? Color.cbMuted)
                        .lineLimit(1)
                }
                if pinned {
                    Image(systemName: "pin.fill")
                        .font(.caption)
                        .foregroundStyle(Color.cbBlue)
                        .accessibilityHidden(true)
                }
                Text(title).font(.headline).lineLimit(1).onlineGlow(convo.online)
                Spacer()
                if let at = convo.lastAt {
                    Text(at, format: .relative(presentation: .numeric, unitsStyle: .abbreviated))
                        .font(.caption)
                        .foregroundStyle(Color.cbMuted)
                }
            }
            HStack {
                let snippet = convo.preview.ifEmpty("…")
                (convo.mine ? Text("You: \(snippet)") : Text(verbatim: snippet))
                    .font(.subheadline)
                    .foregroundStyle(convo.unread > 0 ? Color.cbText : Color.cbMuted)
                    .lineLimit(1)
                Spacer()
                if convo.unread > 0 {
                    Text("\(convo.unread)")
                        .font(.caption.bold())
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(Color.cbBlue, in: Capsule())
                        .foregroundStyle(Color.cbInk)
                        .accessibilityLabel("\(convo.unread) unread messages")
                }
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
        .accessibilityValue(chatState)
    }

    private var title: String {
        var parts: [String] = []
        if !convo.name.isEmpty { parts.append(convo.name) }
        if let age = convo.age { parts.append("\(age)") }
        return parts.joined(separator: ", ").ifEmpty(convo.source.label)
    }
}
