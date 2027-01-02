import SwiftUI

/// Identifiable wrapper so a chat photo can open the full-screen viewer.
struct PhotoView: Identifiable, Hashable {
    let id = UUID()
    let urls: [URL]
}

/// Full-screen photo viewer with pinch zoom, double-tap zoom, pan, and Close.
struct PhotoViewer: View {
    let photo: PhotoView
    var respectsPrivacy = false
    @Environment(\.dismiss) private var dismiss
    @State private var scale: CGFloat = 1
    @State private var offset: CGSize = .zero
    @State private var baseScale: CGFloat = 1
    @State private var baseOffset: CGSize = .zero

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()

            RemoteImage(urls: photo.urls, fill: false, privacy: respectsPrivacy)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .scaleEffect(scale)
                .offset(offset)
                .gesture(zoom)
                .simultaneousGesture(pan)
                .onTapGesture(count: 2) { toggleZoom() }

            VStack {
                HStack {
                    Spacer()
                    Button {
                        dismiss()
                    } label: {
                        Image(systemName: "xmark")
                            .font(.headline)
                            .foregroundStyle(.white)
                            .frame(width: 40, height: 40)
                            .background(.black.opacity(0.55), in: Circle())
                    }
                    .accessibilityLabel("Close photo")
                }
                Spacer()
            }
            .padding()
        }
        .background(Color.black)
    }

    private var zoom: some Gesture {
        MagnifyGesture()
            .onChanged { value in
                scale = min(max(baseScale * value.magnification, 1), 6)
            }
            .onEnded { _ in
                if scale <= 1.01 {
                    withAnimation(.easeOut(duration: 0.15)) {
                        scale = 1
                        offset = .zero
                        baseScale = 1
                        baseOffset = .zero
                    }
                } else {
                    baseScale = scale
                    baseOffset = offset
                }
            }
    }

    private var pan: some Gesture {
        DragGesture()
            .onChanged { value in
                guard scale > 1 else { return }
                offset = CGSize(
                    width: baseOffset.width + value.translation.width,
                    height: baseOffset.height + value.translation.height
                )
            }
            .onEnded { _ in
                guard scale > 1 else { return }
                baseOffset = offset
            }
    }

    private func toggleZoom() {
        withAnimation(.easeInOut(duration: 0.2)) {
            if scale > 1.01 {
                scale = 1
                offset = .zero
                baseScale = 1
                baseOffset = .zero
            } else {
                scale = 2.5
                baseScale = 2.5
                baseOffset = .zero
            }
        }
    }
}

/// An in-memory gallery of regular photos from the currently loaded chat.
struct ChatPhotoGallery: View {
    let photos: [Message]
    @Environment(\.dismiss) private var dismiss
    @State private var selected: Message.ID?
    @State private var showingPhoto = false

    var body: some View {
        NavigationStack {
            ScrollView {
                if photos.isEmpty {
                    Text("No chat photos available.").foregroundStyle(Color.cbMuted).padding()
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 96), spacing: 4)], spacing: 4) {
                    ForEach(Array(photos.enumerated()), id: \.element.id) { index, photo in
                        Color.cbCard.aspectRatio(1, contentMode: .fit)
                            .overlay {
                                RemoteImage(urls: photo.image, onTap: {
                                    selected = photo.id
                                    showingPhoto = true
                                }, openActionLabel: Text("Chat photo \(index + 1)"))
                            }
                            .clipped()
                    }
                }
                .padding(8)
            }
            .background(Color.cbBackground)
            .navigationTitle("Chat photos")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } } }
            .fullScreenCover(isPresented: $showingPhoto, onDismiss: { selected = nil }) {
                if let selected, let photo = photos.first(where: { $0.id == selected }) {
                    PhotoViewer(photo: PhotoView(urls: photo.image), respectsPrivacy: true)
                        .id(photo.id)
                }
            }
            .onChange(of: photos) { _, updated in
                if let selected, !updated.contains(where: { $0.id == selected }) { showingPhoto = false }
            }
        }
    }
}

/// The Photo drawer: your saved chat photos from Sniffies and the Grindr
/// drawer, plus a New photo button. Tap a saved photo to send it again.
struct PhotoDrawerView: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dismiss) private var dismiss

    let hint: String
    let takenOnGrindrAvailable: Bool
    let onSaved: (DrawerPhoto) async throws -> Void
    let onNew: (Data, Bool) async throws -> Void

    @State private var photos: [DrawerPhoto] = []
    @State private var loading = true
    @State private var busy = false
    @State private var error: String?
    @State private var showPicker = false
    @State private var pendingCrop: Data?
    @State private var cropInput: CropInput?
    @State private var sentFromCrop = false

    private let columns = [GridItem(.adaptive(minimum: 88), spacing: 8)]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if !hint.isEmpty {
                        Text(hint)
                            .font(.footnote)
                            .foregroundStyle(Color.cbMuted)
                    }
                    if let error {
                        Text(error)
                            .font(.footnote)
                            .foregroundStyle(Color.cbDanger)
                    }
                    if loading {
                        ProgressView()
                            .frame(maxWidth: .infinity)
                            .padding(.top, 40)
                    } else if photos.isEmpty {
                        Text("No saved photos yet. Tap New photo to send one.")
                            .foregroundStyle(Color.cbMuted)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.vertical, 20)
                    } else {
                        LazyVGrid(columns: columns, spacing: 8) {
                            ForEach(Array(photos.enumerated()), id: \.element.id) { index, photo in
                                Button {
                                    Task { await sendSaved(photo) }
                                } label: {
                                    Color.cbCard
                                        .aspectRatio(1, contentMode: .fit)
                                        .overlay { RemoteImage(urls: photo.urls, privacy: false) }
                                        .clipShape(RoundedRectangle(cornerRadius: 10))
                                        .overlay(alignment: .topLeading) {
                                            SourceTag(source: photo.source)
                                                .padding(4)
                                        }
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("Saved photo \(index + 1), \(photo.source.label)")
                                .accessibilityHint("Sends this photo")
                                .disabled(busy)
                            }
                        }
                    }
                    Button {
                        error = nil
                        showPicker = true
                    } label: {
                        Label("New photo", systemImage: "photo.badge.plus")
                            .font(.headline)
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 10)
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(busy)
                    .padding(.top, 4)
                }
                .padding()
            }
            .background(Color.cbBackground)
            .navigationTitle("Photos")
            .inlineTitle()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close") { dismiss() }
                }
            }
            .task { await load() }
            .sheet(isPresented: $showPicker, onDismiss: {
                if let data = pendingCrop {
                    pendingCrop = nil
                    cropInput = CropInput(data: data)
                }
            }) {
                PhotoPicker { data in
                    pendingCrop = data
                    showPicker = false
                }
                .ignoresSafeArea()
            }
            .fullScreenCover(item: $cropInput, onDismiss: {
                if sentFromCrop {
                    sentFromCrop = false
                    dismiss()
                }
            }) { input in
                PhotoCropView(
                    data: input.data,
                    takenOnGrindrAvailable: takenOnGrindrAvailable,
                    onSend: { data, stamp in
                        try await onNew(data, stamp)
                        sentFromCrop = true
                    }
                )
            }
        }
    }

    private func load() async {
        loading = true
        defer { loading = false }
        photos = await model.drawerPhotos()
        if photos.isEmpty && !model.signedInAnywhere {
            error = "Sign in to Sniffies or Grindr first."
        }
    }

    private func sendSaved(_ photo: DrawerPhoto) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            try await onSaved(photo)
            dismiss()
        } catch {
            self.error = error.localizedDescription
        }
    }

}

/// Identifiable wrapper so a picked photo opens the crop screen.
struct CropInput: Identifiable {
    let id = UUID()
    let data: Data
}

/// Editor for a new photo: crop, flip, rotate and the Taken on Grindr switch.
struct PhotoCropView: View {
    let data: Data
    let takenOnGrindrAvailable: Bool
    let onSend: (Data, Bool) async throws -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var source: UIImage?
    @State private var shown: UIImage?
    @State private var steps: [EditStep] = []
    @State private var crop = CropBox.full
    @State private var stamp = false
    @State private var sending = false
    @State private var error: String?
    @State private var dragStart: CropBox?

    /// Name of the coordinate space fixed to the photo frame.
    static let frameSpace = "photoCropFrame"

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Text("Add photo")
                    .font(.headline)
                    .lineLimit(1)
                Spacer(minLength: 0)
                if takenOnGrindrAvailable {
                    Button {
                        stamp.toggle()
                    } label: {
                        Image(systemName: stamp ? "camera.fill" : "camera")
                            .font(.system(size: 20))
                            .foregroundStyle(stamp ? Color.cbBlue : Color.cbText)
                            .frame(width: 48, height: 48)
                            .contentShape(Rectangle())
                    }
                    .disabled(sending)
                    .accessibilityLabel("Taken on Grindr watermark")
                    .accessibilityValue(stamp ? "On" : "Off")
                }
            }
            if let error {
                Text(error)
                    .font(.footnote)
                    .foregroundStyle(Color.cbDanger)
                    .lineLimit(2)
                    .truncationMode(.tail)
            }
            GeometryReader { geo in
                let size = fitted(in: geo.size)
                ZStack {
                    if let shown {
                        ZStack(alignment: .topLeading) {
                            Image(uiImage: shown)
                                .resizable()
                                .aspectRatio(contentMode: .fit)
                                .frame(width: size.width, height: size.height)
                            cropOverlay(width: size.width, height: size.height)
                        }
                        .frame(width: size.width, height: size.height)
                        // Stationary space for the crop drags: the crop window and its
                        // handles move under the finger.
                        .coordinateSpace(name: PhotoCropView.frameSpace)
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    } else if error == nil {
                        ProgressView()
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                }
                .frame(width: geo.size.width, height: geo.size.height)
                .clipped()
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .layoutPriority(-1)

            VStack(spacing: 6) {
                HStack(spacing: 0) {
                    tool("Cancel", systemName: "xmark", enabled: !sending) { dismiss() }
                    Spacer(minLength: 0)
                    tool("Crop", systemName: "crop", enabled: !sending && source != nil) { nextCrop() }
                    Spacer(minLength: 0)
                    tool("Flip", systemName: "arrow.left.and.right", enabled: !sending && source != nil) { addStep(.flip) }
                    Spacer(minLength: 0)
                    tool("Rotate", systemName: "arrow.clockwise", enabled: !sending && source != nil) { addStep(.rotate) }
                    Spacer(minLength: 0)
                    tool("Reset edits", systemName: "arrow.uturn.backward",
                         enabled: !sending && !(steps.isEmpty && crop.untouched)) {
                        steps.removeAll()
                        crop = .full
                        dragStart = nil
                        shown = source
                    }
                }
                .frame(height: 48)

                Button {
                    Task { await send() }
                } label: {
                    Text(sending ? "Sending…" : "Send")
                        .font(.headline)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .frame(maxWidth: .infinity)
                        .frame(height: 34)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.regular)
                .frame(height: 48)
                .disabled(sending || source == nil)
            }
            .fixedSize(horizontal: false, vertical: true)
            .layoutPriority(1)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 6)
        .background(Color.cbBackground.ignoresSafeArea())
        .task {
            guard source == nil else { return }
            let raw = data
            let loaded = await Task.detached(priority: .userInitiated) {
                try? ImagePrep.preview(raw)
            }.value
            if let loaded {
                source = loaded
                shown = loaded
            } else {
                error = "That photo couldn't be read."
            }
        }
    }

    private func tool(_ label: String, systemName: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.system(size: 20))
                .frame(width: 48, height: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .foregroundStyle(enabled ? Color.cbText : Color.cbMuted.opacity(0.4))
        .disabled(!enabled)
        .accessibilityLabel(label)
    }

    /// Centred crop presets: square, then 4:5 portrait, then the whole photo again.
    private func nextCrop() {
        guard let shown, shown.size.width > 0, shown.size.height > 0 else { return }
        func centred(_ ratio: CGFloat) -> CropBox {
            let image = shown.size.width / shown.size.height
            var w: CGFloat = 1
            var h: CGFloat = 1
            if image > ratio { w = ratio / image } else { h = image / ratio }
            if w > 0.99 && h > 0.99 {
                w = 0.8
                h = 0.8
            }
            w = min(max(w, 0.15), 1)
            h = min(max(h, 0.15), 1)
            return CropBox(x: (1 - w) / 2, y: (1 - h) / 2, w: w, h: h)
        }
        let square = centred(1)
        let portrait = centred(0.8)
        dragStart = nil
        if crop.untouched {
            crop = square
        } else if crop == square && portrait != square {
            crop = portrait
        } else if crop == square || crop == portrait {
            crop = .full
        } else {
            crop = square
        }
    }

    /// The photo size that fits the free area, keeping its shape.
    private func fitted(in area: CGSize) -> CGSize {
        guard let shown, shown.size.width > 0, shown.size.height > 0, area.width > 0, area.height > 0 else {
            return .zero
        }
        let ratio = shown.size.width / shown.size.height
        let w = min(area.width, area.height * ratio)
        return CGSize(width: w, height: w / ratio)
    }

    @ViewBuilder
    private func cropOverlay(width: CGFloat, height: CGFloat) -> some View {
        let x = crop.x * width
        let y = crop.y * height
        let w = crop.w * width
        let h = crop.h * height
        let shade = Color.black.opacity(0.5)
        // Dark panes outside the crop window.
        shade.frame(width: width, height: y).offset(x: 0, y: 0)
        shade.frame(width: width, height: height - y - h).offset(x: 0, y: y + h)
        shade.frame(width: x, height: h).offset(x: 0, y: y)
        shade.frame(width: width - x - w, height: h).offset(x: x + w, y: y)
        // Drag the window itself to move it.
        RoundedRectangle(cornerRadius: 12)
            .strokeBorder(Color.white.opacity(0.6), lineWidth: 3)
            .frame(width: w, height: h)
            .overlay(alignment: .bottomLeading) {
                if stamp {
                    Text("just now")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(Color.white)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(Color.black.opacity(0.65), in: Capsule())
                        .padding(8)
                }
            }
            .contentShape(Rectangle())
            .gesture(dragGesture(mode: "move", width: width, height: height))
            .offset(x: x, y: y)
        // Four corner handles to resize it.
        handle("nw", x: x, y: y, width: width, height: height)
        handle("ne", x: x + w, y: y, width: width, height: height)
        handle("sw", x: x, y: y + h, width: width, height: height)
        handle("se", x: x + w, y: y + h, width: width, height: height)
    }

    private func handle(_ mode: String, x: CGFloat, y: CGFloat, width: CGFloat, height: CGFloat) -> some View {
        let west = mode == "nw" || mode == "sw"
        let north = mode == "nw" || mode == "ne"
        return ZStack {
            Color.clear
            CornerBracket(west: west, north: north)
        }
        .frame(width: 36, height: 36)
        .contentShape(Rectangle())
        .gesture(dragGesture(mode: mode, width: width, height: height))
        .offset(x: x - 18, y: y - 18)
    }

    private func dragGesture(mode: String, width: CGFloat, height: CGFloat) -> some Gesture {
        DragGesture(minimumDistance: 0, coordinateSpace: .named(Self.frameSpace))
            .onChanged { value in
                let start = dragStart ?? crop
                if dragStart == nil { dragStart = start }
                guard width > 0, height > 0 else { return }
                crop = moved(
                    mode,
                    from: start,
                    dx: value.translation.width / width * 100,
                    dy: value.translation.height / height * 100
                )
            }
            .onEnded { _ in
                dragStart = nil
            }
    }

    private func addStep(_ step: EditStep) {
        guard let source else { return }
        steps.append(step)
        // A turned photo is a different frame; the crop opens up again.
        crop = .full
        dragStart = nil
        shown = ImagePrep.apply([step], to: shown ?? source)
    }

    private func clampPct(_ value: CGFloat, _ low: CGFloat, _ high: CGFloat) -> CGFloat {
        min(max(value, low), high)
    }

    /// The crop window after a move (mode "move") or a corner drag ("nw", "ne", "sw", "se").
    private func moved(_ mode: String, from: CropBox, dx: CGFloat, dy: CGFloat) -> CropBox {
        let minPct: CGFloat = 15
        let x = from.x * 100
        let y = from.y * 100
        let w = from.w * 100
        let h = from.h * 100
        if mode == "move" {
            return CropBox(
                x: clampPct(x + dx, 0, 100 - w) / 100,
                y: clampPct(y + dy, 0, 100 - h) / 100,
                w: from.w,
                h: from.h
            )
        }
        let west = mode == "nw" || mode == "sw"
        let north = mode == "nw" || mode == "ne"
        let right = x + w
        let bottom = y + h
        let nx = west ? clampPct(x + dx, 0, right - minPct) : x
        let ny = north ? clampPct(y + dy, 0, bottom - minPct) : y
        let nw = west ? right - nx : clampPct(w + dx, minPct, 100 - nx)
        let nh = north ? bottom - ny : clampPct(h + dy, minPct, 100 - ny)
        return CropBox(x: nx / 100, y: ny / 100, w: nw / 100, h: nh / 100)
    }

    private func send() async {
        guard !sending, source != nil else { return }
        sending = true
        error = nil
        defer { sending = false }
        do {
            let raw = data
            let s = steps
            let c = crop
            let out: Data
            if s.isEmpty && c.untouched {
                out = try await Task.detached(priority: .userInitiated) {
                    try ImagePrep.jpeg(raw)
                }.value
            } else {
                out = try await Task.detached(priority: .userInitiated) {
                    try ImagePrep.render(raw, steps: s, crop: c)
                }.value
            }
            try await onSend(out, stamp)
            dismiss()
        } catch {
            self.error = error.localizedDescription
        }
    }
}

/// The corner mark that shows where the crop edge is.
struct CornerBracket: View {
    let west: Bool
    let north: Bool

    var body: some View {
        Path { path in
            let c = CGPoint(x: 18, y: 18)
            let arm: CGFloat = 8
            path.move(to: c)
            path.addLine(to: CGPoint(x: c.x + (west ? arm : -arm), y: c.y))
            path.move(to: c)
            path.addLine(to: CGPoint(x: c.x, y: c.y + (north ? arm : -arm)))
        }
        .stroke(Color.white, style: StrokeStyle(lineWidth: 2, lineCap: .round))
        .frame(width: 36, height: 36)
    }
}
