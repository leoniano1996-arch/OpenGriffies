import UIKit

/// A turn or a flip the editor asked for.
enum EditStep {
    case flip
    case rotate
}

/// The crop window as fractions of the photo frame (0...1).
struct CropBox: Equatable {
    var x: CGFloat = 0
    var y: CGFloat = 0
    var w: CGFloat = 1
    var h: CGFloat = 1

    var untouched: Bool { x < 0.005 && y < 0.005 && w > 0.995 && h > 0.995 }

    static let full = CropBox()
}

/// Photos from the library can be HEIC and huge. Both networks take JPEG.
enum ImagePrep {
    private static func image(_ data: Data) throws -> UIImage {
        guard let image = UIImage(data: data), image.size.width > 0, image.size.height > 0 else {
            throw ApiError(status: 400, message: "That photo couldn't be read.")
        }
        return image
    }

    /// A JPEG no larger than `maxSide` on its long edge, upright.
    static func jpeg(_ data: Data, maxSide: CGFloat = 2048, quality: CGFloat = 0.85) throws -> Data {
        let source = try image(data)
        let scale = min(1, maxSide / max(source.size.width, source.size.height))
        let size = CGSize(width: (source.size.width * scale).rounded(), height: (source.size.height * scale).rounded())
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let rendered = UIGraphicsImageRenderer(size: size, format: format).image { _ in
            source.draw(in: CGRect(origin: .zero, size: size))
        }
        guard let out = rendered.jpegData(compressionQuality: quality) else {
            throw ApiError(status: 400, message: "That photo couldn't be prepared.")
        }
        return out
    }

    static func isJPEG(_ data: Data) -> Bool {
        data.count >= 3 && data.prefix(3).elementsEqual([0xFF, 0xD8, 0xFF])
    }

    /// Sniffies uploads are announced as image/jpeg; make sure the bytes really are JPEG.
    static func ensureJPEG(_ data: Data) throws -> Data {
        isJPEG(data) ? data : try jpeg(data)
    }

    /// Grindr chat photos as the official client sends them: JPEG, at most 1024 px, under 1 MB.
    static func grindrChatJPEG(_ data: Data) throws -> Data {
        if isJPEG(data), let src = UIImage(data: data),
           max(src.size.width * src.scale, src.size.height * src.scale) <= 1024,
           src.imageOrientation == .up, data.count <= 1024 * 1024 {
            return data
        }
        var out = data
        for quality: CGFloat in [0.85, 0.75, 0.65] {
            out = try jpeg(data, maxSide: 1024, quality: quality)
            if out.count <= 1024 * 1024 { break }
        }
        return out
    }

    /// The photo turned upright at its pixel size, with no orientation tag left.
    static func upright(_ image: UIImage) -> UIImage? {
        let size = CGSize(width: image.size.width * image.scale, height: image.size.height * image.scale)
        guard size.width > 0, size.height > 0 else { return nil }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: size))
        }
    }

    /// The photo upright and scaled down for the editor, at most `maxEdge` on its long edge.
    static func preview(_ data: Data, maxEdge: CGFloat = 1024) throws -> UIImage {
        let source = try image(data)
        guard let up = upright(source) else {
            throw ApiError(status: 400, message: "That photo couldn't be read.")
        }
        let longest = max(up.size.width, up.size.height)
        guard longest > maxEdge else { return up }
        let scale = maxEdge / longest
        let size = CGSize(
            width: max(1, (up.size.width * scale).rounded()),
            height: max(1, (up.size.height * scale).rounded())
        )
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).image { _ in
            up.draw(in: CGRect(origin: .zero, size: size))
        }
    }

    /// Flip or rotate the photo as asked, in order.
    static func apply(_ steps: [EditStep], to source: UIImage) -> UIImage {
        var current = source
        for step in steps {
            let w = current.size.width
            let h = current.size.height
            let size = step == .rotate ? CGSize(width: h, height: w) : CGSize(width: w, height: h)
            let format = UIGraphicsImageRendererFormat()
            format.scale = 1
            format.opaque = true
            let draw = current
            current = UIGraphicsImageRenderer(size: size, format: format).image { ctx in
                let cg = ctx.cgContext
                cg.translateBy(x: size.width / 2, y: size.height / 2)
                if step == .rotate { cg.rotate(by: .pi / 2) } else { cg.scaleBy(x: -1, y: 1) }
                draw.draw(in: CGRect(x: -w / 2, y: -h / 2, width: w, height: h))
            }
        }
        return current
    }

    /// The edited photo: steps first, then the crop box, at most `maxEdge` on its long edge.
    static func render(_ data: Data, steps: [EditStep], crop: CropBox, maxEdge: CGFloat = 1024, quality: CGFloat = 0.92) throws -> Data {
        let source = try image(data)
        guard let up = upright(source) else {
            throw ApiError(status: 400, message: "That photo couldn't be read.")
        }
        let edited = apply(steps, to: up)
        guard let cg = edited.cgImage, cg.width > 0, cg.height > 0 else {
            throw ApiError(status: 400, message: "That photo couldn't be read.")
        }
        let w = CGFloat(cg.width)
        let h = CGFloat(cg.height)
        let x = floor(min(max(crop.x, 0), 1) * w)
        let y = floor(min(max(crop.y, 0), 1) * h)
        let cw = max(1, floor(min(max(crop.w, 0), 1) * w))
        let ch = max(1, floor(min(max(crop.h, 0), 1) * h))
        let rect = CGRect(x: x, y: y, width: min(cw, w - x), height: min(ch, h - y))
        guard let cropped = cg.cropping(to: rect) else {
            throw ApiError(status: 400, message: "That photo couldn't be prepared.")
        }
        let scale = min(1, maxEdge / max(rect.width, rect.height))
        let target = CGSize(
            width: max(1, (rect.width * scale).rounded()),
            height: max(1, (rect.height * scale).rounded())
        )
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let out = UIGraphicsImageRenderer(size: target, format: format).image { _ in
            UIImage(cgImage: cropped).draw(in: CGRect(origin: .zero, size: target))
        }
        guard let jpeg = out.jpegData(compressionQuality: quality) else {
            throw ApiError(status: 400, message: "That photo couldn't be prepared.")
        }
        return jpeg
    }

    /// Centre-cropped square thumbnail (Sniffies wants 120×120 beside each profile photo).
    static func thumbnail(_ data: Data, side: CGFloat = 120) throws -> Data {
        let source = try image(data)
        let crop = min(source.size.width, source.size.height)
        let scale = side / crop
        let drawn = CGSize(width: source.size.width * scale, height: source.size.height * scale)
        let origin = CGPoint(x: (side - drawn.width) / 2, y: (side - drawn.height) / 2)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let rendered = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
            source.draw(in: CGRect(origin: origin, size: drawn))
        }
        guard let out = rendered.jpegData(compressionQuality: 0.75) else {
            throw ApiError(status: 400, message: "That photo couldn't be prepared.")
        }
        return out
    }
}
