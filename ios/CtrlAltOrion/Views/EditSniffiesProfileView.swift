import PhotosUI
import SwiftUI

/// Edit your own Sniffies profile: photos, About me, and every extended field.
struct EditSniffiesProfileView: View {
    @EnvironmentObject private var model: AppModel
    /// Sniffies account slot to edit ("s1"..."s7" or "anon").
    var accountKey: String = "s1"

    private var client: SniffiesClient {
        model.sniffiesClient(forKey: accountKey) ?? model.activeSniffies
    }

    @State private var original: SniffiesMyProfile?
    @State private var aboutMe = ""
    @State private var values: [String: FieldValue] = [:]
    @State private var visible: [String: Bool] = [:]
    @State private var photos: [OwnPhoto] = []
    @State private var loading = true
    @State private var saving = false
    @State private var photoBusy = false
    @State private var error: String?
    @State private var savedNote: String?
    @State private var pickedPhotos: [PhotosPickerItem] = []
    @State private var photoUpload: Task<Void, Never>?
    @State private var deleting: OwnPhoto?

    private var changedKeys: [String] {
        guard let original else { return [] }
        return SniffiesField.all.map(\.key).filter { key in
            values[key] != original.values[key]
                || ((values[key]?.isSet ?? false) && (visible[key] ?? true) != (original.visible[key] ?? true))
        }
    }

    private var aboutChanged: Bool {
        aboutMe.trimmingCharacters(in: .whitespacesAndNewlines) != (original?.aboutMe ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var dirty: Bool { aboutChanged || !changedKeys.isEmpty }

    var body: some View {
        Form {
            if let error {
                Section { Text(error).foregroundStyle(Color.cbDanger) }
            }
            if loading {
                Section { ProgressView().frame(maxWidth: .infinity) }
            } else if original != nil {
                photosSection
                Section {
                    TextField("Say something about yourself", text: $aboutMe, axis: .vertical)
                        .lineLimit(3...10)
                } header: {
                    Text("About me")
                } footer: {
                    Text("\(aboutMe.count) / \(SniffiesClient.blurbMax)")
                        .foregroundStyle(aboutMe.count > SniffiesClient.blurbMax ? Color.cbDanger : Color.cbMuted)
                }
                ForEach(SniffiesField.sections, id: \.self) { section in
                    Section {
                        ForEach(SniffiesField.all.filter { $0.section == section }) { field in
                            FieldRow(field: field, value: binding(for: field), visible: visibleBinding(for: field))
                        }
                    } header: {
                        Text(section)
                    } footer: {
                        if section == "Health" {
                            Text("Tap the eye to keep a filled-in field off your public profile. It stays saved privately.")
                        }
                    }
                }
            }
        }
        .scrollContentBackground(.hidden)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if !pickedPhotos.isEmpty {
                HStack(spacing: 8) {
                    Button {
                        pickedPhotos = []
                    } label: {
                        Image(systemName: "xmark")
                            .frame(width: 48, height: 48)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Clear selected photos")
                    Text("Selected: \(pickedPhotos.count)")
                        .font(.footnote)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                    Button("Add to profile") {
                        guard photoUpload == nil else { return }
                        let items = pickedPhotos
                        let generation = model.sniffiesInboxGeneration
                        photoUpload = Task { await addPhotos(items, generation: generation) }
                    }
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
                    .buttonStyle(.borderedProminent)
                    .frame(minHeight: 48)
                }
                .disabled(photoBusy || photoUpload != nil)
                .padding(.horizontal, 8)
                .padding(.vertical, 6)
                .background(Color.cbCard)
            }
        }
        .background(Color.cbBackground)
        .navigationTitle("Sniffies profile")
        .inlineTitle()
        .hideKeyboardButton()
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button(saving ? "Saving…" : "Save") { Task { await save() } }
                    .bold()
                    .disabled(!dirty || saving || aboutMe.count > SniffiesClient.blurbMax)
            }
        }
        .alert("Saved", isPresented: Binding(get: { savedNote != nil }, set: { if !$0 { savedNote = nil } })) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(savedNote ?? "")
        }
        .confirmationDialog("Remove this photo from your profile?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
            Button("Remove", role: .destructive) {
                if let photo = deleting { Task { await photoAction { try await client.deletePhoto(photo.path) } } }
            }
        }
        .onChange(of: model.sniffiesInboxGeneration) { _, _ in
            photoUpload?.cancel()
            pickedPhotos = []
        }
        .onDisappear { photoUpload?.cancel() }
        .task { await load() }
    }

    // MARK: Photos

    private var photosSection: some View {
        Section {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(photos) { photo in
                        Menu {
                            if !photo.isPrimary {
                                Button("Make main photo", systemImage: "star") {
                                    Task { await photoAction { try await client.setPrimaryPhoto(photo.path) } }
                                }
                            }
                            Button("Remove", systemImage: "trash", role: .destructive) { deleting = photo }
                        } label: {
                            RemoteImage(urls: photo.urls, seed: photo.path)
                                .frame(width: 96, height: 96)
                                .clipShape(RoundedRectangle(cornerRadius: 12))
                                .overlay(alignment: .topLeading) {
                                    if photo.isPrimary {
                                        Image(systemName: "star.fill")
                                            .font(.caption)
                                            .padding(5)
                                            .background(Color.cbBlue, in: Circle())
                                            .foregroundStyle(Color.cbInk)
                                            .padding(4)
                                    }
                                }
                                .overlay(alignment: .bottom) {
                                    if photo.pending {
                                        Text("In review")
                                            .font(.caption2.bold())
                                            .padding(.horizontal, 6)
                                            .padding(.vertical, 2)
                                            .background(.black.opacity(0.7), in: Capsule())
                                            .padding(4)
                                    }
                                }
                        }
                    }
                    PhotosPicker(selection: $pickedPhotos, maxSelectionCount: 6, selectionBehavior: .ordered, matching: .images) {
                        ZStack {
                            RoundedRectangle(cornerRadius: 12).fill(Color.cbBackground)
                            RoundedRectangle(cornerRadius: 12).stroke(Color.cbLine, style: StrokeStyle(lineWidth: 1, dash: [5]))
                            if photoBusy { ProgressView() } else { Image(systemName: "plus").font(.title2) }
                        }
                        .frame(width: 96, height: 96)
                    }
                    .buttonStyle(.plain)
                    .disabled(photoBusy)
                    .accessibilityLabel("Choose profile photos")
                }
                .padding(.vertical, 4)
            }
        } header: {
            Text("Photos")
        } footer: {
            Text("Tap a photo to make it your main one or remove it. New photos may show \"In review\" until Sniffies approves them.")
        }
    }

    private func addPhotos(_ items: [PhotosPickerItem], generation: UInt64) async {
        defer { photoUpload = nil }
        guard !Task.isCancelled, !photoBusy, !items.isEmpty,
              model.sniffiesInboxGeneration == generation,
              model.sendableSniffiesAccounts().contains(where: { $0.key == accountKey }),
              let selectedClient = model.sniffiesClient(forKey: accountKey) else { return }
        photoBusy = true
        error = nil
        pickedPhotos = []
        defer { photoBusy = false }
        var added = 0
        var failure: String?
        for item in items {
            do {
                guard let data = try await item.loadTransferable(type: Data.self), !data.isEmpty else {
                    throw ApiError(status: 400, message: "That photo couldn't be read.")
                }
                try Task.checkCancellation()
                let prepared = try await Task.detached(priority: .userInitiated) {
                    (try ImagePrep.jpeg(data), try ImagePrep.thumbnail(data))
                }.value
                guard !Task.isCancelled, model.sniffiesInboxGeneration == generation else { return }
                try await selectedClient.addProfilePhoto(jpeg: prepared.0, thumbnail: prepared.1)
                added += 1
            } catch is CancellationError {
                return
            } catch {
                failure = error.localizedDescription
                break
            }
        }
        guard !Task.isCancelled, model.sniffiesInboxGeneration == generation else { return }
        do {
            let fresh = try await selectedClient.myProfile()
            guard !Task.isCancelled, model.sniffiesInboxGeneration == generation else { return }
            photos = fresh.photos
            original?.photos = fresh.photos
            if let failure { error = "Added \(added) of \(items.count). Check your profile before retrying. \(failure)" }
        } catch is CancellationError {
            return
        } catch {
            self.error = "Confirmed \(added) of \(items.count) uploads. Could not refresh your profile."
        }
    }

    /// Run a photo change, then reload the photo list from Sniffies.
    private func photoAction(_ work: () async throws -> Void) async {
        photoBusy = true
        defer { photoBusy = false }
        do {
            try await work()
            let fresh = try await client.myProfile()
            photos = fresh.photos
            original?.photos = fresh.photos
            error = nil
        } catch {
            self.error = error.localizedDescription
        }
    }

    // MARK: Load and save

    private func load() async {
        loading = true
        defer { loading = false }
        do {
            let profile = try await client.myProfile()
            original = profile
            aboutMe = profile.aboutMe
            values = profile.values
            visible = profile.visible
            photos = profile.photos
            error = nil
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func save() async {
        saving = true
        defer { saving = false }
        let keys = changedKeys
        var changes: [String: FieldValue] = [:]
        for key in keys { changes[key] = values[key] }
        do {
            try await client.saveProfile(aboutMe: aboutChanged ? aboutMe : nil, changes: changes, visible: visible)
            await load()
            savedNote = "Your Sniffies profile is updated."
        } catch {
            self.error = error.localizedDescription
        }
    }

    private func binding(for field: SniffiesField) -> Binding<FieldValue> {
        Binding(get: { values[field.key] ?? .empty(field.kind) }, set: { values[field.key] = $0 })
    }

    private func visibleBinding(for field: SniffiesField) -> Binding<Bool> {
        Binding(get: { visible[field.key] ?? true }, set: { visible[field.key] = $0 })
    }
}

/// One editable field.
private struct FieldRow: View {
    let field: SniffiesField
    @Binding var value: FieldValue
    @Binding var visible: Bool

    var body: some View {
        HStack {
            editor
            if value.isSet {
                Button {
                    visible.toggle()
                } label: {
                    Image(systemName: visible ? "eye" : "eye.slash")
                        .foregroundStyle(visible ? Color.cbMuted : Color.cbBlue)
                }
                .buttonStyle(.borderless)
                .accessibilityLabel(visible ? "Shown on profile" : "Hidden from profile")
            }
        }
    }

    @ViewBuilder private var editor: some View {
        switch (field.kind, value) {
        case (.number(let lo, let hi), .number(let n)):
            numberEditor(lo: lo, hi: hi, current: n)
        case (.one(let options), .one(let current)):
            Picker(field.label, selection: Binding(get: { current }, set: { value = .one($0) })) {
                Text("Not set").tag(String?.none)
                ForEach(options, id: \.self) { Text(SniffiesField.optionLabel($0)).tag(String?.some($0)) }
            }
        case (.many(let options, let max), .many(let current)):
            NavigationLink {
                ManyPicker(title: field.label, options: options, max: max,
                           selection: Binding(get: { current }, set: { value = .many($0) }))
            } label: {
                LabeledContent(field.label) {
                    Text(current.isEmpty ? "Not set" : current.map(SniffiesField.optionLabel).joined(separator: ", "))
                        .lineLimit(1)
                }
            }
        case (.date, .date(let current)):
            if let current {
                DatePicker(field.label, selection: Binding(get: { current }, set: { value = .date($0) }), in: ...Date(), displayedComponents: .date)
                    .contextMenu { Button("Clear", role: .destructive) { value = .date(nil) } }
            } else {
                LabeledContent(field.label) {
                    Button("Add date") { value = .date(Calendar.current.startOfDay(for: Date())) }
                }
            }
        case (.endowment(let lo, let hi), .endowment(let length, let cut)):
            VStack(alignment: .leading) {
                Picker(field.label, selection: Binding(get: { length }, set: { value = .endowment(lengthCm: $0, isCut: $0 == nil ? nil : cut) })) {
                    Text("Not set").tag(Int?.none)
                    ForEach(lo...hi, id: \.self) { cm in
                        Text(String(format: "%.1f in (%d cm)", Double(cm) / 2.54, cm)).tag(Int?.some(cm))
                    }
                }
                if length != nil {
                    Picker("Cut", selection: Binding(get: { cut }, set: { value = .endowment(lengthCm: length, isCut: $0) })) {
                        Text("Not set").tag(Bool?.none)
                        Text("Cut").tag(Bool?.some(true))
                        Text("Uncut").tag(Bool?.some(false))
                    }
                    .pickerStyle(.segmented)
                }
            }
        default:
            Text(field.label)
        }
    }

    /// Age as a number; height and weight in feet/inches and pounds, stored as cm and kg.
    @ViewBuilder private func numberEditor(lo: Int, hi: Int, current: Int?) -> some View {
        let selection = Binding<Int?>(get: { current }, set: { value = .number($0) })
        Picker(field.label, selection: selection) {
            Text("Not set").tag(Int?.none)
            ForEach(lo...hi, id: \.self) { n in
                Text(label(n)).tag(Int?.some(n))
            }
        }
    }

    private func label(_ n: Int) -> String {
        switch field.key {
        case "stats.heightInCm": return "\(Units.height(cm: Double(n))) (\(n) cm)"
        case "stats.weightInKg": return "\(Units.weight(kg: Double(n))) (\(n) kg)"
        default: return "\(n)"
        }
    }
}

/// Multi-choice list with an optional limit.
private struct ManyPicker: View {
    let title: String
    let options: [String]
    let max: Int?
    @Binding var selection: [String]

    var body: some View {
        List {
            if let max {
                Section { Text("Pick up to \(max).").foregroundStyle(Color.cbMuted) }
            }
            ForEach(options, id: \.self) { option in
                let on = selection.contains(option)
                Button {
                    if on {
                        selection.removeAll { $0 == option }
                    } else if max == nil || selection.count < max! {
                        selection.append(option)
                    }
                } label: {
                    HStack {
                        Text(SniffiesField.optionLabel(option)).foregroundStyle(Color.cbText)
                        Spacer()
                        if on { Image(systemName: "checkmark").foregroundStyle(Color.cbBlue) }
                    }
                }
                .disabled(!on && max != nil && selection.count >= max!)
            }
        }
        .navigationTitle(title)
        .inlineTitle()
        .toolbar {
            if !selection.isEmpty {
                Button("Clear") { selection = [] }
            }
        }
    }
}
