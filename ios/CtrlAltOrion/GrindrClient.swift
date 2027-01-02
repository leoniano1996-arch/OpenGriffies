import CryptoKit
import Foundation
import UIKit

struct GrindrSession: Codable {
    var email: String
    var profileId: String
    var sessionId: String
    var authToken: String
    var device: String
    var exp: Int
    var geohash: String
    /// Private key for signed Grindr uploads, as base64 raw P-256 key bytes.
    var deviceKey: String?
    var deviceKeyId: String?

    var signedIn: Bool { sessionId.count >= 20 && authToken.count >= 8 && device.contains(";") }
}

/// Grindr wants the account's phone number checked by text message before it
/// will give out a session. The sign-in card catches this and asks for the number.
struct GrindrVerificationNeeded: LocalizedError, Equatable {
    let profileId: String

    var errorDescription: String? {
        "Grindr needs to verify this account by text message. Enter the phone number for the account."
    }
}

/// Port of the Grindr half of CtrlAltOrion's server.py.
actor GrindrClient {
    static let origin = "https://grindr.mobi"
    static let userAgent = "grindr3/26.25.0.197500;197500;Free;Android 14;Pixel 8;Google"

    // Body, position and tribe ids, as server.py names them.
    static let bodies = [1: "Toned", 2: "Average", 3: "Large", 4: "Muscular", 5: "Slim", 6: "Stocky"]
    static let positions = [1: "Top", 2: "Bottom", 3: "Versatile", 4: "Vers bottom", 5: "Vers top", 6: "Side"]
    static let tribes = [
        1: "Bear", 2: "Clean-cut", 3: "Daddy", 4: "Discreet", 5: "Geek", 6: "Jock",
        7: "Leather", 8: "Otter", 9: "Poz", 10: "Rugged", 11: "Trans", 12: "Twink", 13: "Sober",
    ]
    static let ethnicities = [
        1: "Asian", 2: "Black", 3: "Latino", 4: "Middle Eastern", 5: "Mixed",
        6: "Native American", 7: "White", 8: "Other", 9: "South Asian",
    ]
    static let hivStatuses = [1: "Negative", 2: "Negative, on PrEP", 3: "Positive", 4: "Positive, undetectable"]

    private struct PendingVerification {
        let email: String
        let password: String
        let device: String
        let profileId: String
    }

    private(set) var session: GrindrSession?
    private let persist: @Sendable (GrindrSession?) -> Void
    private var removed: Set<String> = []
    /// The sign-in that asked for phone verification, kept until the code is checked.
    private var pendingVerification: PendingVerification?

    init(session: GrindrSession?, persist: @escaping @Sendable (GrindrSession?) -> Void) {
        self.session = session?.signedIn == true ? session : nil
        self.persist = persist
    }

    var signedIn: Bool { session?.signedIn == true }
    var email: String? { session?.email }
    var inboxAccountID: String? {
        guard let session, session.signedIn, !session.profileId.isEmpty else { return nil }
        return session.profileId
    }
    var savedGeohash: String? {
        guard let hash = session?.geohash, Geohash.isValid(hash) else { return nil }
        return hash
    }

    // MARK: Requests

    private static func newDevice() -> String {
        var bytes = [UInt8](repeating: 0, count: 8)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        let hex = bytes.map { String(format: "%02x", $0) }.joined()
        return "\(hex);GLOBAL;2;8026152960;2400x1080;\(UUID().uuidString.lowercased())"
    }

    private func headers(device: String, sessionId: String?, realDevice: Bool, contentType: String?) -> [(String, String)] {
        var list: [(String, String)] = []
        if realDevice { list.append(("requirerealdeviceinfo", "true")) }
        if let sessionId { list.append(("authorization", "Grindr3 " + sessionId)) }
        list.append(("l-time-zone", TimeZone.current.identifier))
        if sessionId != nil { list.append(("l-grindr-roles", "[FREE]")) }
        list.append(("l-device-info", device))
        list.append(("accept", "application/json"))
        list.append(("user-agent", Self.userAgent))
        list.append(("l-locale", "en_US"))
        list.append(("accept-language", "en-US"))
        if let contentType { list.append(("content-type", contentType)) }
        return list
    }

    /// A body is JSON, or raw bytes such as a JPEG when `bytes` is given.
    private func raw(_ method: String, _ path: String, body: Any?, bytes: (Data, String)? = nil, device: String, sessionId: String?, realDevice: Bool = false, extraHeaders: [(String, String)] = []) async throws -> HTTPResult {
        let url = try HTTP.url(Self.origin, path)
        var payload = body.flatMap { JSON.encode($0) }
        var contentType: String? = payload == nil ? nil : "application/json; charset=utf-8"
        if let (data, type) = bytes {
            payload = data
            contentType = type
        }
        return try await HTTP.send(
            method, url,
            headers: headers(device: device, sessionId: sessionId, realDevice: realDevice, contentType: contentType) + extraHeaders,
            body: payload, service: "Grindr"
        )
    }

    /// Signed-in call. Renews the session first when it is about to expire, and once on a 401.
    private func call(_ method: String, _ path: String, body: Any? = nil, bytes: (Data, String)? = nil) async throws -> HTTPResult {
        try await refreshIfNeeded()
        guard let current = session else { throw ApiError.signIn(.grindr) }
        var result = try await raw(method, path, body: body, bytes: bytes, device: current.device, sessionId: current.sessionId)
        if result.status == 401 {
            try await refreshIfNeeded(force: true)
            guard let renewed = session else { throw ApiError.signIn(.grindr) }
            result = try await raw(method, path, body: body, bytes: bytes, device: renewed.device, sessionId: renewed.sessionId)
        }
        return result
    }

    private static func errorMessage(_ result: HTTPResult) -> String {
        if result.looksBlocked { return "Grindr's network check refused the request from this phone." }
        if let data = JSON.object(result.data) {
            let message = data.str("message") ?? data.str("title") ?? ""
            if Self.verificationRequired(data) {
                return "Grindr needs to verify this account by text message."
            }
            if message.uppercased().replacingOccurrences(of: " ", with: "_") == "INVALID_INPUT_PARAMETERS" {
                return "That Grindr email or password was not accepted."
            }
            if message == "ACCOUNT_BANNED" {
                return "Grindr blocked the sign-in. Open the official app once, then try again."
            }
            if data.str("type") == "urn:gr:err:geo_hash_decode" {
                return "Grindr needs a location. Turn on Live location."
            }
        }
        if result.status == 401 || result.status == 403 { return "Grindr asked you to sign in again." }
        return "Grindr did not accept the request (\(result.status))."
    }

    /// True when Grindr says the account must pass a phone check first. Code 30 is
    /// the documented error; the message check covers older shapes of the same reply.
    private static func verificationRequired(_ data: JSONObject) -> Bool {
        let code = JSONValue.number(data["code"]).map(Int.init) ?? -1
        let message = (data.str("message") ?? data.str("title") ?? data.str("type") ?? "").lowercased()
        return code == 30 || message.contains("verification_required") || message.contains("verification required")
    }

    private func requireOK(_ result: HTTPResult, _ ok: Set<Int> = [200]) throws -> HTTPResult {
        guard ok.contains(result.status) else {
            throw ApiError(status: result.status == 0 ? 502 : result.status, message: Self.errorMessage(result))
        }
        return result
    }

    private static func jwtExp(_ token: String) -> Int {
        let parts = token.split(separator: ".")
        guard parts.count > 1 else { return 0 }
        var part = String(parts[1]).replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        part += String(repeating: "=", count: (4 - part.count % 4) % 4)
        guard let data = Data(base64Encoded: part), let claims = JSON.object(data) else { return 0 }
        return Int(JSONValue.number(claims["exp"]) ?? 0)
    }

    private func store(email: String, data: JSONObject, device: String) throws {
        guard let sessionId = data.str("sessionId"), let authToken = data.str("authToken") else {
            throw ApiError(status: 502, message: "Grindr did not return a session.")
        }
        let fresh = GrindrSession(
            email: email,
            profileId: data.digits("profileId") ?? session?.profileId ?? "",
            sessionId: sessionId,
            authToken: authToken,
            device: device,
            exp: Self.jwtExp(sessionId),
            geohash: session?.email.lowercased() == email.lowercased() ? (session?.geohash ?? "") : "",
            deviceKey: session?.email.lowercased() == email.lowercased() ? session?.deviceKey : nil,
            deviceKeyId: session?.email.lowercased() == email.lowercased() ? session?.deviceKeyId : nil
        )
        session = fresh
        persist(fresh)
    }

    // MARK: Sign-in

    func login(email: String, password: String) async throws {
        let email = email.trimmingCharacters(in: .whitespaces)
        guard email.contains("@"), email.count <= 200, !email.contains(where: \.isWhitespace) else {
            throw ApiError(status: 400, message: "Enter the email on the Grindr account.")
        }
        guard !password.isEmpty, password.count <= 200 else {
            throw ApiError(status: 400, message: "Enter the password.")
        }
        pendingVerification = nil
        // Same account again keeps its device. A new account gets its own.
        let device = session?.email.lowercased() == email.lowercased() ? (session?.device ?? Self.newDevice()) : Self.newDevice()
        let result = try await raw(
            "POST", "/v8/sessions",
            body: ["email": email, "password": password, "token": NSNull(), "geohash": NSNull()],
            device: device, sessionId: nil, realDevice: true
        )
        if result.status == 403, let data = JSON.object(result.data), Self.verificationRequired(data) {
            guard let profileId = data.digits("profileId") else {
                throw ApiError(status: 403, message: "Grindr needs to verify this account by text message. Open the official app once to verify it, then try again.")
            }
            pendingVerification = PendingVerification(email: email, password: password, device: device, profileId: profileId)
            throw GrindrVerificationNeeded(profileId: profileId)
        }
        guard result.status == 200, !result.looksBlocked, let data = JSON.object(result.data) else {
            throw ApiError(status: result.status == 401 || result.status == 403 ? 401 : 502, message: Self.errorMessage(result))
        }
        removed = []
        try store(email: email, data: data, device: device)
    }

    // MARK: Phone verification

    private static func digitsOnly(_ text: String) -> String {
        text.filter(\.isASCIIDigit)
    }

    private static func smsMessage(_ result: HTTPResult) -> String {
        if result.looksBlocked { return "Grindr's network check refused the request from this phone." }
        if let data = JSON.object(result.data), let message = data.str("message"), !message.isEmpty {
            return message
        }
        if result.status == 401 || result.status == 403 { return "Grindr did not accept that phone number or code." }
        return "Grindr did not accept the request (\(result.status))."
    }

    /// Ask Grindr to text a code to the phone number on the account.
    func sendVerificationCode(countryCode: String, phoneNumber: String) async throws -> String {
        guard let pending = pendingVerification else {
            throw ApiError(status: 400, message: "Sign in with the Grindr email and password first.")
        }
        let country = Self.digitsOnly(countryCode)
        let number = Self.digitsOnly(phoneNumber)
        guard (1...4).contains(country.count) else {
            throw ApiError(status: 400, message: "Enter the phone country code, for example 1.")
        }
        guard (6...15).contains(number.count) else {
            throw ApiError(status: 400, message: "Enter the phone number for the Grindr account.")
        }
        let result = try await raw(
            "POST", "/v4/sms/verification/\(pending.profileId)/sendcode",
            body: ["country_code": country, "phone_number": number],
            device: pending.device, sessionId: nil, realDevice: true
        )
        guard result.status == 200, let data = JSON.object(result.data) else {
            throw ApiError(status: result.status == 0 ? 502 : result.status, message: Self.smsMessage(result))
        }
        let message = data.str("message") ?? ""
        return message.isEmpty ? "Code sent. Check the text messages on that phone." : message
    }

    /// Check the code Grindr texted, then finish the sign-in with the saved email and password.
    func verifyCode(countryCode: String, phoneNumber: String, code entered: String) async throws {
        guard let pending = pendingVerification else {
            throw ApiError(status: 400, message: "Sign in with the Grindr email and password first.")
        }
        let country = Self.digitsOnly(countryCode)
        let number = Self.digitsOnly(phoneNumber)
        let code = entered.trimmingCharacters(in: .whitespacesAndNewlines)
        guard (1...4).contains(country.count), (6...15).contains(number.count) else {
            throw ApiError(status: 400, message: "Enter the phone country code and number again.")
        }
        guard !code.isEmpty, code.count <= 10 else {
            throw ApiError(status: 400, message: "Enter the code from the text message.")
        }
        let result = try await raw(
            "POST", "/v4/sms/verification/\(pending.profileId)/verifycode",
            body: ["country_code": country, "phone_number": number, "code": code],
            device: pending.device, sessionId: nil, realDevice: true
        )
        guard result.status == 200 else {
            throw ApiError(status: result.status == 0 ? 502 : result.status, message: Self.smsMessage(result))
        }
        // The code is checked. Sign in again with the same device for a session.
        let signIn = try await raw(
            "POST", "/v8/sessions",
            body: ["email": pending.email, "password": pending.password, "token": NSNull(), "geohash": NSNull()],
            device: pending.device, sessionId: nil, realDevice: true
        )
        guard signIn.status == 200, !signIn.looksBlocked, let data = JSON.object(signIn.data), data.str("sessionId") != nil else {
            if let data = JSON.object(signIn.data), Self.verificationRequired(data) {
                throw ApiError(status: 403, message: "Grindr still needs a phone check on this account. Open the official app once to finish it, then try again.")
            }
            throw ApiError(status: signIn.status == 401 || signIn.status == 403 ? 401 : 502, message: Self.errorMessage(signIn))
        }
        removed = []
        pendingVerification = nil
        try store(email: pending.email, data: data, device: pending.device)
    }

    func clearVerification() {
        pendingVerification = nil
    }

    func logout() {
        session = nil
        removed = []
        persist(nil)
    }

    private func refreshIfNeeded(force: Bool = false) async throws {
        guard let current = session, current.signedIn else { throw ApiError.signIn(.grindr) }
        if !force, current.exp > Int(Date().timeIntervalSince1970) + 90 { return }
        let result = try await raw(
            "POST", "/v8/sessions",
            body: ["email": current.email, "authToken": current.authToken, "token": NSNull(), "geohash": NSNull()],
            device: current.device, sessionId: nil, realDevice: true
        )
        guard result.status == 200, let data = JSON.object(result.data), data.str("sessionId") != nil else {
            throw ApiError(status: 401, message: "Grindr asked you to sign in again.")
        }
        // Do not restore a session after sign-out or overwrite one that was renewed in parallel.
        guard let active = session, active.email == current.email, active.profileId == current.profileId else {
            throw ApiError.signIn(.grindr)
        }
        guard active.sessionId == current.sessionId else { return }
        try store(email: current.email, data: data, device: current.device)
    }

    // MARK: Location

    func moveAccount(geohash: String) async throws {
        _ = try requireOK(try await call("PUT", "/v4/location", body: ["geohash": geohash]), [200, 201, 204])
        rememberGeohash(geohash)
    }

    private func rememberGeohash(_ geohash: String) {
        guard var current = session, Geohash.isValid(geohash), current.geohash != geohash else { return }
        current.geohash = geohash
        session = current
        persist(current)
    }

    // MARK: Grid

    static func photoURLs(_ hash: String, large: Bool = false) -> [URL] {
        let thumb = URL(string: "https://cdns.grindr.com/images/thumb/320x320/\(hash)")
        let full = URL(string: "https://cdns.grindr.com/images/profile/1024x1024/\(hash)")
        return (large ? [full, thumb] : [thumb, full]).compactMap { $0 }
    }

    private static func primaryHash(_ person: JSONObject) -> String? {
        for key in ["profileImageMediaHash", "mediaHash", "primaryMediaHash"] {
            if let value = person.str(key), IDs.isGrindrHash(value) { return value }
        }
        if let url = person.str("primaryImageUrl"), let name = URL(string: url)?.lastPathComponent, IDs.isGrindrHash(name) {
            return name
        }
        return person.arr("photoMediaHashes").compactMap { $0 as? String }.first(where: IDs.isGrindrHash)
    }

    private static func allHashes(_ person: JSONObject) -> [String] {
        var out: [String] = []
        if let primary = primaryHash(person) { out.append(primary) }
        for key in ["photoMediaHashes", "mediaHashes"] {
            for value in person.arr(key) {
                let hash = (value as? String) ?? (value as? JSONObject)?.str("mediaHash")
                if let hash, IDs.isGrindrHash(hash), !out.contains(hash) { out.append(hash) }
            }
        }
        for media in person.objs("medias") {
            if let hash = media.str("mediaHash"), IDs.isGrindrHash(hash), !out.contains(hash) { out.append(hash) }
        }
        return Array(out.prefix(12))
    }

    private static func miles(_ person: JSONObject) -> Double? {
        guard let meters = JSONValue.bounded(person["distanceMeters"] ?? person["distance"], 0, 20_000_000) else { return nil }
        return (meters / 1609.344 * 10).rounded() / 10
    }

    /// Grindr filters the cascade server-side, so it returns more matches than
    /// filtering one unfiltered page would. Same parameters as server.py's _grindr_cards.
    private static func cascadeQuery(_ filters: GridFilters) -> (params: [(String, String)], applied: Set<FilterKey>) {
        var params: [(String, String)] = []
        var applied: Set<FilterKey> = []
        if filters.onlineOnly { params.append(("onlineOnly", "true")) }
        if filters.photoOnly { params.append(("photoOnly", "true")) }
        if filters.ageActive {
            params.append(("ageMin", "\(filters.ageMin)"))
            params.append(("ageMax", "\(filters.ageMax)"))
            applied.insert(.age)
        }
        if let lo = filters.heightMinCm { params.append(("heightCmMin", "\(lo)")); applied.insert(.height) }
        if let hi = filters.heightMaxCm { params.append(("heightCmMax", "\(hi)")); applied.insert(.height) }
        if let lo = filters.weightMinKg { params.append(("weightGramsMin", "\(Int((lo * 1000).rounded()))")); applied.insert(.weight) }
        if let hi = filters.weightMaxKg { params.append(("weightGramsMax", "\(Int((hi * 1000).rounded()))")); applied.insert(.weight) }
        let lists: [(String, [(id: Int, slug: String, label: String)], Set<String>, FilterKey)] = [
            ("bodyTypes", Choices.bodies, filters.bodies, .bodies),
            ("sexualPositions", Choices.positions, filters.positions, .positions),
            ("tribes", Choices.tribes, filters.tribes, .tribes),
        ]
        for (name, table, chosen, key) in lists {
            let ids = Choices.ids(table, slugs: chosen)
            if !ids.isEmpty {
                params.append((name, ids.map(String.init).joined(separator: ",")))
                applied.insert(key)
            }
        }
        return (params, applied)
    }

    func grid(geohash: String, filters: GridFilters = GridFilters()) async throws -> [Card] {
        let query = Self.cascadeQuery(filters)
        var parts = URLComponents()
        parts.queryItems = ([("nearbyGeoHash", geohash), ("pageNumber", "1")] + query.params)
            .map { URLQueryItem(name: $0.0, value: $0.1) }
        let path = "/v4/cascade?" + (parts.percentEncodedQuery ?? "")
        let result = try requireOK(try await call("GET", path))
        guard let data = JSON.object(result.data) else {
            throw ApiError(status: 502, message: "Grindr returned an unreadable grid.")
        }
        rememberGeohash(geohash)
        let hidden = Set(data.arr("hiddenProfiles").compactMap { ($0 as? NSNumber)?.stringValue ?? ($0 as? String) })
        var seen: Set<String> = []
        var cards: [Card] = []
        for item in data.objs("items") {
            if let kind = item.str("type"), !kind.isEmpty, !kind.lowercased().contains("profile") { continue }
            let person = item.obj("data") ?? item
            guard let pid = person.digits("profileId"), !hidden.contains(pid), !removed.contains(pid),
                  seen.insert(pid).inserted else { continue }
            let until = Dates.parse(person["onlineUntil"])
            // With onlineOnly, profiles that omit onlineUntil were still online per Grindr.
            let online = until.map { $0 > Date() } ?? filters.onlineOnly
            cards.append(Card(
                id: "g:" + pid,
                source: .grindr,
                name: String((person.str("displayName") ?? "").trimmingCharacters(in: .whitespaces).prefix(40)),
                age: JSONValue.age(person["age"]),
                distanceMiles: Self.miles(person),
                online: online,
                photo: Self.primaryHash(person).map { Self.photoURLs($0) } ?? [],
                blurb: String((person.str("aboutMe") ?? "").trimmingCharacters(in: .whitespacesAndNewlines).prefix(400)),
                conversationId: nil,
                unread: 0,
                traits: TraitParsing.grindr(person),
                serverFiltered: query.applied,
                rightNow: person.str("rightNow")
            ))
        }
        return cards
    }

    // MARK: Inbox

    private static func previewText(_ preview: JSONObject) -> String {
        if preview["unsent"] as? Bool == true { return "" }
        if let text = preview.str("text")?.trimmingCharacters(in: .whitespacesAndNewlines), !text.isEmpty {
            return String(text.prefix(180))
        }
        switch preview.str("type") ?? "" {
        case "Image", "ExpiringImage": return "Photo"
        case "Video", "PrivateVideo": return "Video"
        case "Audio": return "Audio"
        case "Location": return "Location"
        case "Giphy": return "GIF"
        case "Gaymoji": return "Sticker"
        case "Album", "ExpiringAlbum", "ExpiringAlbumV2": return "Album"
        default: return ""
        }
    }

    func conversations() async throws -> [Conversation] {
        let body: JSONObject = [
            "unreadOnly": false, "chemistryOnly": false, "favoritesOnly": false,
            "rightNowOnly": false, "onlineNowOnly": false, "distanceMeters": NSNull(), "positions": [Any](),
        ]
        let result = try requireOK(try await call("POST", "/v4/inbox?page=1", body: body))
        guard let data = JSON.object(result.data) else {
            throw ApiError(status: 502, message: "Grindr returned an unreadable inbox.")
        }
        let me = session?.profileId ?? ""
        var items: [Conversation] = []
        for entry in data.objs("entries") {
            let person = entry.obj("data") ?? [:]
            guard let convoId = person.str("conversationId"), IDs.isGrindrConversation(convoId) else { continue }
            guard let other = person.objs("participants").first(where: { $0.digits("profileId").map { $0 != me } ?? false }),
                  let otherId = other.digits("profileId") else { continue }
            let preview = person.obj("preview") ?? [:]
            let hash = other.str("primaryMediaHash").flatMap { IDs.isGrindrHash($0) ? $0 : nil }
            items.append(Conversation(
                conversationId: convoId,
                userId: "g:" + otherId,
                source: .grindr,
                name: String((person.str("name") ?? "").trimmingCharacters(in: .whitespaces).prefix(40)),
                age: nil,
                photo: hash.map { Self.photoURLs($0) } ?? [],
                online: Dates.parse(other["onlineUntil"]).map { $0 > Date() } ?? false,
                unread: max(0, Int(JSONValue.number(person["unreadCount"]) ?? 0)),
                preview: Self.previewText(preview),
                lastAt: Dates.parse(person["lastActivityTimestamp"]),
                mine: preview.digits("senderId") == me
            ))
        }
        return items
    }

    // MARK: Threads

    private static func cdnURL(_ value: Any?) -> URL? {
        guard let text = value as? String, text.count <= 4000, let url = URL(string: text),
              url.scheme == "https", url.user == nil, url.port == nil || url.port == 443,
              let host = url.host?.lowercased() else { return nil }
        if ["cdns.grindr.com", "cdn.grindr.com"].contains(host) { return url }
        if host.hasSuffix(".cloudfront.net") {
            let label = host.dropLast(".cloudfront.net".count)
            if !label.isEmpty, label.allSatisfy({ $0.isLetter || $0.isNumber || $0 == "-" }) { return url }
        }
        return nil
    }

    func thread(_ conversationId: String) async throws -> Thread {
        guard IDs.isGrindrConversation(conversationId) else { throw ApiError(status: 400, message: "Unknown conversation.") }
        let result = try requireOK(try await call("GET", "/v5/chat/conversation/\(conversationId)/message"))
        guard let data = JSON.object(result.data) else {
            throw ApiError(status: 502, message: "Grindr returned an unreadable chat.")
        }
        let me = session?.profileId ?? ""
        var messages: [Message] = []
        for raw in data.objs("messages") {
            guard let id = raw.str("messageId"), !id.isEmpty, id.count <= 80 else { continue }
            let sender = raw.digits("senderId") ?? ""
            let body = raw.obj("body") ?? [:]
            let kind = raw.str("type") ?? ""
            let unsent = raw["unsent"] as? Bool == true
            var image: [URL] = []
            if ["Image", "ExpiringImage"].contains(kind), !unsent, let url = Self.cdnURL(body["url"]) {
                image = [url]
            }
            var text: String?
            if image.isEmpty && !unsent {
                let clean = (body.str("text") ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                text = clean.isEmpty ? Self.previewText(["type": kind]) : String(clean.prefix(2000))
            }
            messages.append(Message(
                id: id,
                text: text?.isEmpty == true ? nil : text,
                image: image,
                mine: !sender.isEmpty && sender == me,
                at: Dates.parse(raw["timestamp"]),
                canAppearInPhotoGallery: kind == "Image" && !unsent && !image.isEmpty
            ))
        }
        messages.sort { ($0.at ?? .distantPast) < ($1.at ?? .distantPast) }
        // Grindr reports when they last read, not which message. Seen = our latest message at or before it.
        var seen: String?
        if let readAt = Dates.parse(data["lastReadTimestamp"]) {
            seen = messages.last { $0.mine && ($0.at ?? .distantFuture) <= readAt }?.id
        }
        return Thread(messages: messages, theirReadId: seen)
    }

    private func otherId(userId: String, conversationId: String?) -> String? {
        if userId.hasPrefix("g:") {
            let id = String(userId.dropFirst(2))
            if !id.isEmpty, id.allSatisfy(\.isASCIIDigit) { return id }
        }
        if let conversationId, IDs.isGrindrConversation(conversationId), let me = session?.profileId, !me.isEmpty {
            let parts = conversationId.split(separator: ":").map(String.init)
            if parts[0] == me { return parts[1] }
            if parts[1] == me { return parts[0] }
        }
        return nil
    }

    /// Send a text. Returns the conversation id.
    func send(conversationId: String?, userId: String, text: String) async throws -> String? {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { throw ApiError(status: 400, message: "Message is empty.") }
        guard text.count <= 2000 else { throw ApiError(status: 400, message: "Message is too long.") }
        return try await deliver(conversationId: conversationId, userId: userId, type: "Text", body: ["text": text])
    }

    /// Upload a JPEG to Grindr's chat media and send it. Like server.py's
    /// _upload_grindr_chat_photo + _send_grindr_image.
    ///
    /// `takenOnGrindr` uses the signed upload. Grindr then marks the photo as
    /// "Taken on Grindr" and adds its timestamp stamp, the same as a photo from
    /// the official in-app camera.
    func sendPhoto(conversationId: String?, userId: String, jpeg original: Data, takenOnGrindr: Bool = false) async throws -> String? {
        let jpeg = try await Task.detached(priority: .userInitiated) {
            try ImagePrep.grindrChatJPEG(original)
        }.value
        var mediaId = 0
        var lastError: Error?
        for _ in 0..<2 {
            do {
                let upload: HTTPResult
                if takenOnGrindr {
                    upload = try await signedChatUpload(jpeg)
                } else {
                    upload = try await call(
                        "POST", "/v5/chat/media/upload?takenOnGrindr=false", bytes: (jpeg, "image/jpeg")
                    )
                }
                guard [200, 201].contains(upload.status) else {
                    let step = takenOnGrindr ? "POST /v6/chat/media/upload" : "POST /v5/chat/media/upload"
                    lastError = ApiError(
                        status: upload.status == 0 ? 502 : upload.status,
                        message: Self.uploadFailure(step: step, status: upload.status, data: upload.data)
                    )
                    continue
                }
                if let id = JSON.object(upload.data).flatMap({ JSONValue.number($0["mediaId"]) }).map(Int.init), id > 0 {
                    mediaId = id
                    break
                }
                lastError = ApiError(status: 502, message: "Grindr did not accept the photo upload.")
            } catch {
                lastError = error
            }
        }
        guard mediaId > 0 else {
            throw lastError ?? ApiError(status: 502, message: "Grindr did not accept the photo upload.")
        }
        // Keep it in your Grindr photo drawer too, as the official app does. Not required to send.
        _ = try? await call("PUT", "/v4/chat/media/drawer/\(mediaId)")
        do {
            return try await deliver(conversationId: conversationId, userId: userId, type: "Image", body: ["mediaId": mediaId])
        } catch let error as ApiError {
            let snippet = String(error.message.prefix(120))
            throw ApiError(status: error.status, message: "Photo upload: \(error.status) at POST /v4/chat/message/send: \(snippet)")
        }
    }

    private static func uploadFailure(step: String, status: Int, data: Data) -> String {
        let text = String(data: data, encoding: .utf8) ?? ""
        let snippet = text.split(whereSeparator: { $0.isWhitespace }).joined(separator: " ")
        return "Photo upload: \(status) at \(step): \(String(snippet.prefix(120)))"
    }

    // MARK: Signed uploads (Taken on Grindr)

    private static func b64url(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private static func b64urlData(_ text: String) -> Data? {
        var value = text.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        value += String(repeating: "=", count: (4 - value.count % 4) % 4)
        return Data(base64Encoded: value)
    }

    private static func sha256(_ data: Data) -> Data {
        Data(SHA256.hash(data: data))
    }

    /// The device key for this session. Makes and registers one the first time it is needed.
    private func ensureDeviceKey() async throws -> (key: P256.Signing.PrivateKey, keyId: String) {
        guard let current = session else { throw ApiError.signIn(.grindr) }
        if let stored = current.deviceKey,
           let raw = Data(base64Encoded: stored),
           let keyId = current.deviceKeyId, !keyId.isEmpty,
           let key = try? P256.Signing.PrivateKey(rawRepresentation: raw) {
            return (key, keyId)
        }
        let key = P256.Signing.PrivateKey()
        let spki = key.publicKey.derRepresentation
        let publicKey = Self.b64url(spki)
        let keyId = Self.b64url(Self.sha256(spki))
        let challengeResult = try await call("POST", "/v1/verification/device-keys/challenge")
        let challengeOK = try requireOK(challengeResult)
        let challenge = JSON.object(challengeOK.data)?.str("challenge") ?? ""
        guard !challenge.isEmpty else {
            throw ApiError(status: 502, message: "Grindr did not send a device key challenge.")
        }
        let androidId = current.device.split(separator: ";", maxSplits: 1).first.map(String.init) ?? ""
        let message = "\(current.profileId)|\(keyId)|\(publicKey)|\(androidId)|\(challenge)"
        let signature = try key.signature(for: Data(message.utf8)).derRepresentation
        let registerBody: [String: Any] = [
            "publicKey": publicKey,
            "keyId": keyId,
            "registrationSignature": Self.b64url(signature)
        ]
        _ = try requireOK(try await call("POST", "/v1/verification/device-keys", body: registerBody))
        guard var latest = session else { throw ApiError.signIn(.grindr) }
        latest.deviceKey = key.rawRepresentation.base64EncodedString()
        latest.deviceKeyId = keyId
        session = latest
        persist(latest)
        return (key, keyId)
    }

    /// Upload to the signed endpoint. Grindr marks this media as Taken on Grindr.
    private func signedChatUpload(_ jpeg: Data) async throws -> HTTPResult {
        try await refreshIfNeeded()
        let signing = try await ensureDeviceKey()
        guard let live = session else { throw ApiError.signIn(.grindr) }
        var bytes = [UInt8](repeating: 0, count: 32)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        let nonce = Self.b64url(Data(bytes))
        let timestamp = String(Int(Date().timeIntervalSince1970 * 1000))
        let androidId = live.device.split(separator: ";", maxSplits: 1).first.map(String.init) ?? ""
        let message = "\(Self.b64url(Self.sha256(jpeg)))|\(timestamp)|\(live.profileId)|\(androidId)|\(nonce)"
        let signature = try signing.key.signature(for: Data(message.utf8)).derRepresentation
        let extraHeaders: [(String, String)] = [
            ("X-Key-Id", signing.keyId),
            ("X-Sig", Self.b64url(signature)),
            ("X-Timestamp", timestamp),
            ("X-Nonce", nonce)
        ]
        return try await raw(
            "POST", "/v6/chat/media/upload?takenOnGrindr=true", body: nil,
            bytes: (jpeg, "image/jpeg"),
            device: live.device, sessionId: live.sessionId,
            extraHeaders: extraHeaders
        )
    }

    /// Your Grindr photo drawer (GET /v4/chat/media/drawer), newest photos
    /// first. Like server.py's _load_grindr_drawer + _grindr_drawer_photos.
    func drawerPhotos(albumAccount: String? = nil) async throws -> [DrawerPhoto] {
        let result: HTTPResult
        if let albumAccount {
            result = try await ownedAlbumCall("GET", "/v4/chat/media/drawer", account: albumAccount)
        } else {
            result = try await call("GET", "/v4/chat/media/drawer")
        }
        guard result.status == 200 else { return [] }
        guard let root = try? JSONSerialization.jsonObject(with: result.data) else { return [] }
        var items: [JSONObject] = []
        if let list = root as? [JSONObject] {
            items = list
        } else if let dict = root as? [String: Any] {
            for value in dict.values {
                if let list = value as? [JSONObject] { items = list; break }
            }
        }
        var out: [DrawerPhoto] = []
        for raw in items {
            guard let mediaId = Self.mediaIdString(raw["id"]), let url = Self.drawerURL(raw["url"]) else { continue }
            let ctype = (raw["contentType"] as? String ?? "").split(separator: ";").first.map { $0.trimmingCharacters(in: .whitespaces).lowercased() } ?? ""
            if ctype.hasPrefix("video/") || ctype.hasPrefix("audio/") { continue }
            if !ctype.isEmpty && !ctype.hasPrefix("image/") { continue }
            if ctype.isEmpty {
                let path = url.path.lowercased()
                if ![".jpg", ".jpeg", ".png", ".webp", ".gif"].contains(where: { path.hasSuffix($0) }) { continue }
            }
            let id = "grindr:\(mediaId)"
            if out.contains(where: { $0.id == id }) { continue }
            out.append(DrawerPhoto(id: id, source: .grindr, urls: [url], sniffiesFile: nil, grindrMediaId: mediaId))
        }
        return out
    }

    /// Send a photo that is already in your Grindr drawer.
    func sendDrawerPhoto(conversationId: String?, userId: String, mediaId: String) async throws -> String? {
        guard let id = Int(mediaId), id > 0 else { throw ApiError(status: 400, message: "Unknown photo.") }
        return try await deliver(conversationId: conversationId, userId: userId, type: "Image", body: ["mediaId": id])
    }

    private static func mediaIdString(_ value: Any?) -> String? {
        if let text = value as? String, !text.isEmpty, text.allSatisfy(\.isASCIIDigit) { return text }
        if let number = value as? NSNumber {
            if JSONValue.isBool(number) { return nil }
            let n = number.int64Value
            return n > 0 ? String(n) : nil
        }
        return nil
    }

    /// Only https Grindr CDN or CloudFront URLs are allowed in the drawer.
    private static func drawerURL(_ value: Any?) -> URL? {
        guard let text = value as? String, !text.isEmpty, text.count <= 4000,
              let url = URL(string: text), url.scheme == "https", let host = url.host?.lowercased() else { return nil }
        if ["cdns.grindr.com", "cdn.grindr.com"].contains(host) { return url }
        let suffix = ".cloudfront.net"
        if host.hasSuffix(suffix) {
            let label = String(host.dropLast(suffix.count))
            if !label.isEmpty, label.allSatisfy({ $0.isLowercase || $0.isNumber || $0 == "-" }) { return url }
        }
        return nil
    }

    private func deliver(conversationId: String?, userId: String, type: String, body: JSONObject) async throws -> String? {
        guard let other = otherId(userId: userId, conversationId: conversationId), let target = Int(other) else {
            throw ApiError(status: 400, message: "Unknown profile.")
        }
        let result = try await call(
            "POST", "/v4/chat/message/send",
            body: ["type": type, "target": ["type": "Direct", "targetId": target], "body": body]
        )
        if result.status == 403 { throw ApiError(status: 403, message: "Grindr will not deliver a message to that profile.") }
        _ = try requireOK(result, [200, 201])
        if let convoId = JSON.object(result.data)?.str("conversationId"), IDs.isGrindrConversation(convoId) {
            return convoId
        }
        if let me = session.flatMap({ Int($0.profileId) }) {
            return "\(min(me, target)):\(max(me, target))"
        }
        return conversationId
    }

    func markRead(conversationId: String, messageId: String) async {
        guard IDs.isGrindrConversation(conversationId), !messageId.isEmpty, messageId.count <= 80,
              messageId.allSatisfy({ $0.isLetter || $0.isNumber || "_.:-".contains($0) }),
              let escaped = messageId.addingPercentEncoding(withAllowedCharacters: .alphanumerics) else { return }
        _ = try? await call("POST", "/v4/chat/conversation/\(conversationId)/read/\(escaped)")
    }

    // MARK: Recent views

    /// Grindr's Viewed Me list. Grindr only sends full profiles for the viewers
    /// your plan can see. The rest arrive as masked previews, so they stay blurred here.
    func views() async throws -> GrindrViews {
        let result = try requireOK(try await call("GET", "/v7/views/list"))
        guard let data = JSON.object(result.data) else {
            throw ApiError(status: 502, message: "Grindr returned an unreadable views list.")
        }
        let total = Int(JSONValue.number(data["totalViewers"]) ?? 0)

        // Masked previews have no profileId and no name. They still carry a photo
        // hash, so give them a stable id from that hash instead of dropping them.
        func viewer(_ person: JSONObject, locked: Bool, row: Int) -> ProfileViewer? {
            let pid = person.digits("profileId")
            let hash = Self.primaryHash(person)
            let id: String
            if let pid { id = "g:" + pid }
            else if let hash { id = "h:" + hash }
            else { id = (locked ? "locked:" : "viewer:") + String(row) }
            let until = Dates.parse(person["onlineUntil"])
            let count = person.obj("viewedCount").flatMap { JSONValue.number($0["totalCount"]) }.map { Int($0) }
            let name = String((person.str("displayName") ?? "").trimmingCharacters(in: .whitespaces).prefix(40))
            let photo = hash.map { Self.photoURLs($0) } ?? []
            guard pid != nil || !photo.isEmpty || !name.isEmpty else { return nil }
            return ProfileViewer(
                id: id,
                name: name,
                age: JSONValue.age(person["age"]),
                photo: photo,
                online: until.map { $0 > Date() } ?? false,
                locked: locked,
                viewedCount: count,
                distanceMiles: pid != nil ? Self.miles(person) : nil,
                photoHash: hash
            )
        }

        // Newer replies wrap each entry in items as { type, data }. Older ones
        // split them into profiles and previews. Read both shapes.
        var full: [JSONObject] = []
        var masked: [JSONObject] = []
        if data["items"] != nil {
            for item in data.objs("items") {
                let kind = (item.str("type") ?? "").lowercased()
                if kind.contains("advert") { continue }
                let person = item.obj("data") ?? item
                if kind.contains("full") || person.str("profileId") != nil { full.append(person) }
                else { masked.append(person) }
            }
        } else {
            full = data.objs("profiles")
            masked = data.objs("previews")
        }
        var unlocked: [ProfileViewer] = []
        for (i, person) in full.enumerated() {
            if let v = viewer(person, locked: false, row: i) { unlocked.append(v) }
        }
        let unlockedIds = Set(unlocked.map { $0.id })
        let unlockedHashes = Set(unlocked.compactMap { $0.photoHash })
        var locked: [ProfileViewer] = []
        for (i, person) in masked.enumerated() {
            guard let v = viewer(person, locked: true, row: i) else { continue }
            if unlockedIds.contains(v.id) { continue }
            if let h = v.photoHash, unlockedHashes.contains(h) { continue }
            if locked.contains(where: { $0.id == v.id }) { continue }
            locked.append(v)
        }
        return GrindrViews(total: max(total, unlocked.count + locked.count), unlocked: unlocked, locked: locked)
    }

    // MARK: Right Now

    private static func safeHTTPS(_ value: Any?) -> URL? {
        guard let text = value as? String, !text.isEmpty, text.count <= 4000,
              let url = URL(string: text), url.scheme == "https", url.user == nil else { return nil }
        return url
    }

    private static func ownRightNow(_ data: JSONObject) -> RightNowPost? {
        let post = data.obj("post") ?? (data["id"] != nil ? data : nil)
        guard let post, let id = JSONValue.number(post["id"]).map({ Int64($0) }), id > 0 else { return nil }
        return RightNowPost(
            id: id,
            text: post.str("activeText") ?? "",
            hosting: post["hosting"] as? Bool ?? false,
            postStatus: (post.str("postStatus") ?? "").uppercased(),
            expiration: Dates.parse(post["expiration"])
        )
    }

    /// How many Right Now posts the account may use. Zero means none.
    func rightNowEntitlements() async -> Int {
        guard let result = try? await call("GET", "/v1/entitlements"), result.status == 200,
              let data = JSON.object(result.data) else { return 0 }
        return max(0, Int(JSONValue.number(data["rightNow"]) ?? 0))
    }

    /// Your post that is still up, or nil when there is none.
    func activeRightNowPost() async throws -> RightNowPost? {
        let result = try await call("GET", "/v3/rightnow/active-post")
        if result.status == 404 { return nil }
        guard result.status == 200 else {
            throw ApiError(status: result.status, message: Self.errorMessage(result))
        }
        guard let data = JSON.object(result.data), let post = Self.ownRightNow(data) else { return nil }
        return post.postStatus == "EXPIRED" ? nil : post
    }

    /// Upload the photo for a Right Now post. Grindr wants a centred square crop.
    func uploadRightNowMedia(_ jpeg: Data) async throws -> RightNowMedia {
        guard let image = UIImage(data: jpeg), image.size.width > 0, image.size.height > 0 else {
            throw ApiError(status: 400, message: "That photo couldn't be read.")
        }
        let width = Int(image.size.width.rounded()), height = Int(image.size.height.rounded())
        let side = min(width, height)
        let left = (width - side) / 2
        let top = (height - side) / 2
        let query = "?img_1_top=\(top)&img_1_left=\(left)&img_1_right=\(left + side)&img_1_bottom=\(top + side)"
        let result = try await call("POST", "/v1/media/upload\(query)", bytes: (jpeg, "image/jpeg"))
        _ = try requireOK(result, [200, 201])
        guard let data = JSON.object(result.data),
              let id = JSONValue.number(data["mediaId"]).map({ Int64($0) }), id > 0 else {
            throw ApiError(status: 502, message: "Grindr did not accept the photo upload.")
        }
        return RightNowMedia(mediaId: id, thumbnailUrl: data.str("thumbnailUrl") ?? "")
    }

    private static func rightNowMedia(_ mediaId: Int64?) -> [[String: Any]] {
        guard let mediaId else { return [] }
        return [["type": "image_v1", "data": ["id": mediaId]]]
    }

    private static func cleanRightNowText(_ text: String) throws -> String {
        let clean = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard clean.count <= 140 else {
            throw ApiError(status: 400, message: "Right Now text can be up to 140 characters.")
        }
        return clean
    }

    /// Put a post up. `hosting` adds the purple house emblem.
    func createRightNowPost(text: String, hosting: Bool, mediaId: Int64?) async throws -> RightNowPost? {
        let clean = try Self.cleanRightNowText(text)
        let point = session.flatMap { Geohash.isValid($0.geohash) ? Geohash.decode($0.geohash) : nil }
        let textValue: Any = clean.isEmpty ? NSNull() : clean
        let latValue: Any = point.map { $0.lat } ?? NSNull()
        let lonValue: Any = point.map { $0.lng } ?? NSNull()
        let body: JSONObject = [
            "text": textValue,
            "shareLocation": point == nil ? "NONE" : "DISTANCE_ONLY",
            "lat": latValue,
            "lon": lonValue,
            "locationRadius": NSNull(),
            "media": Self.rightNowMedia(mediaId),
            "hosting": hosting,
            "sharedFields": [Any](),
        ]
        let result = try await call("POST", "/v3/rightnow/posts", body: body)
        _ = try requireOK(result, [200, 201])
        return JSON.object(result.data).flatMap { Self.ownRightNow($0) }
    }

    /// Change your post. `hidden: true` takes it down. `mediaId: nil` leaves no photo.
    func updateRightNowPost(id: Int64, text: String, hosting: Bool, mediaId: Int64?, hidden: Bool? = nil) async throws -> RightNowPost? {
        let clean = try Self.cleanRightNowText(text)
        let textValue: Any = clean.isEmpty ? NSNull() : clean
        var patch: JSONObject = [
            "text": textValue,
            "hosting": hosting,
            "media": Self.rightNowMedia(mediaId),
            "sharedFields": [Any](),
        ]
        if let hidden { patch["hidden"] = hidden }
        let result = try await call("PATCH", "/v3/rightnow/posts/\(id)", body: patch)
        _ = try requireOK(result, [200, 201, 204])
        return JSON.object(result.data).flatMap { Self.ownRightNow($0) }
    }

    // MARK: Albums

    // Keep each operation bound to the account that opened the album picker.
    private func ownedAlbumCall(_ method: String, _ path: String, account: String, body: Any? = nil) async throws -> HTTPResult {
        guard session?.email == account else { throw ApiError.signIn(.grindr) }
        try await refreshIfNeeded()
        try Task.checkCancellation()
        guard let current = session, current.email == account else { throw ApiError.signIn(.grindr) }
        let result = try await raw(method, path, body: body, device: current.device, sessionId: current.sessionId)
        guard session?.email == account else { throw ApiError.signIn(.grindr) }
        return try requireOK(result, [200, 201, 202, 204])
    }

    func ownedAlbums(account: String) async throws -> [OwnedAlbum] {
        let result = try await ownedAlbumCall("GET", "/v1/albums", account: account)
        guard let rows = JSON.object(result.data)?["albums"] as? [JSONObject] else {
            throw ApiError(status: 502, message: "Grindr returned an unreadable album list.")
        }
        var seen = Set<Int64>()
        return rows.compactMap { item in
            guard let id = item.digits("albumId").flatMap({ Int64($0) }), id > 0, seen.insert(id).inserted else { return nil }
            return OwnedAlbum(id: id, name: item.str("albumName") ?? "", count: item.objs("content").count,
                              shareable: item["isShareable"] as? Bool == true)
        }
    }

    func createOwnedAlbum(_ name: String, account: String) async throws {
        guard !name.isEmpty, name.utf16.count <= 255 else { throw ApiError(status: 400, message: "Enter an album name of up to 255 characters.") }
        _ = try await ownedAlbumCall("POST", "/v2/albums", account: account, body: ["albumName": name])
    }

    func addOwnedAlbumPhoto(_ mediaId: Int64, to albumId: Int64, account: String) async throws {
        guard mediaId > 0, albumId > 0 else { throw ApiError(status: 400, message: "Invalid album or photo.") }
        _ = try await ownedAlbumCall("POST", "/v1/albums/\(albumId)/content/chat/list-by-id?isFresh=false",
                                     account: account, body: ["ids": [mediaId]])
    }

    func shareOwnedAlbum(_ albumId: Int64, with profileId: Int64, expiry: AlbumShareExpiry, account: String) async throws {
        guard albumId > 0, profileId > 0 else { throw ApiError(status: 400, message: "Invalid album or recipient.") }
        _ = try await ownedAlbumCall("POST", "/v4/albums/\(albumId)/shares", account: account,
                                     body: ["profiles": [["profileId": profileId, "expirationType": expiry.rawValue] as JSONObject]])
    }

    /// Albums other profiles shared with you (POST /v3/pressie-albums/feed).
    func sharedAlbums() async throws -> [SharedAlbum] {
        let result = try requireOK(try await call("POST", "/v3/pressie-albums/feed", body: [String: Any]()))
        guard let data = JSON.object(result.data) else {
            throw ApiError(status: 502, message: "Grindr returned an unreadable album list.")
        }
        var out: [SharedAlbum] = []
        for item in data.objs("sharedAlbums") {
            guard let albumId = JSONValue.number(item["albumId"]).map({ Int64($0) }), albumId > 0,
                  !out.contains(where: { $0.albumId == albumId }) else { continue }
            let cover = item.obj("coverContent")
            let profile = item.obj("profile")
            let ownerId = (profile?.digits("profileId") ?? item.digits("ownerProfileId")).flatMap { Int64($0) }
            out.append(SharedAlbum(
                albumId: albumId,
                name: String((item.str("name") ?? "").trimmingCharacters(in: .whitespaces).prefix(80)),
                viewable: item["albumViewable"] as? Bool ?? true,
                unseen: item["hasUnseenContent"] as? Bool ?? false,
                ownerId: ownerId,
                ownerName: String((profile?.str("name") ?? "").trimmingCharacters(in: .whitespaces).prefix(40)),
                ownerPhoto: Self.safeHTTPS(profile?["profileUrl"]),
                cover: Self.safeHTTPS(cover?["location"]) ?? Self.safeHTTPS(cover?["coverContent"]),
                imageCount: Int(JSONValue.number(item["imageCount"]) ?? 0),
                videoCount: Int(JSONValue.number(item["videoCount"]) ?? 0),
                online: Dates.parse(profile?["onlineUntil"]).map { $0 > Date() } ?? false
            ))
        }
        return out
    }

    /// Open a shared album. Locked or expired albums come back with no content.
    func album(_ albumId: Int64) async throws -> AlbumDetail {
        let result = try requireOK(try await call("GET", "/v2/albums/\(albumId)"))
        guard let data = JSON.object(result.data) else {
            throw ApiError(status: 502, message: "Grindr returned an unreadable album.")
        }
        var content: [AlbumContent] = []
        for item in data.objs("content") {
            let kind = (item.str("contentType") ?? "").lowercased()
            guard let url = Self.safeHTTPS(item["url"]) else { continue }
            let thumb = Self.safeHTTPS(item["thumbUrl"]) ?? Self.safeHTTPS(item["coverUrl"]) ?? url
            let cid = JSONValue.number(item["contentId"]).map { Int64($0) } ?? -Int64(content.count + 1)
            if content.contains(where: { $0.contentId == cid }) { continue }
            content.append(AlbumContent(
                contentId: cid,
                contentType: kind,
                url: url,
                thumbUrl: thumb,
                isVideo: kind.hasPrefix("video/")
            ))
        }
        return AlbumDetail(
            albumId: JSONValue.number(data["albumId"]).map { Int64($0) } ?? albumId,
            name: (data.str("albumName") ?? data.str("name") ?? "").trimmingCharacters(in: .whitespaces),
            profileId: data.digits("profileId").flatMap { Int64($0) },
            content: content,
            locked: false
        )
    }

    /// Tells Grindr you opened a shared album. Best effort.
    func markAlbumViewed(_ albumId: Int64) async {
        _ = try? await call("GET", "/v3/albums/\(albumId)/view")
    }

    /// Blurred teaser previews for an album the account cannot open.
    func paywallAlbum(_ albumId: Int64, ownerId: Int64?) async -> AlbumDetail? {
        func find(_ counterparty: Any) async -> JSONObject? {
            guard let result = try? await call("POST", "/v3/pressie-albums/feed/paywall/", body: ["counterpartyId": counterparty]),
                  result.status == 200, let data = JSON.object(result.data) else { return nil }
            return data.objs("albumPaywallContent").first {
                JSONValue.number($0["albumId"]).map { Int64($0) } == albumId
            }
        }
        var entry: JSONObject?
        if let ownerId { entry = await find(ownerId) }
        if entry == nil { entry = await find(NSNull()) }
        var urls: [URL] = []
        var seen: Set<String> = []
        func add(_ value: Any?) {
            guard let url = Self.safeHTTPS(value) else { return }
            let key = url.absoluteString.split(separator: "?").first.map(String.init) ?? url.absoluteString
            guard seen.insert(key).inserted else { return }
            urls.append(url)
        }
        for value in entry?.arr("paywallUrls") ?? [] { add(value) }
        add(entry?["paywallCoverUrl"])
        guard !urls.isEmpty else { return nil }
        let content = urls.enumerated().map { index, url in
            AlbumContent(contentId: -Int64(index + 1), contentType: "image/jpeg", url: url, thumbUrl: url, isVideo: false)
        }
        return AlbumDetail(albumId: albumId, name: "", profileId: ownerId, content: content, locked: true)
    }

    // MARK: Profiles

    func profile(_ userId: String, card: Card?) async throws -> Profile {
        guard userId.hasPrefix("g:"), let pid = otherId(userId: userId, conversationId: nil) else {
            throw ApiError(status: 400, message: "Unknown profile.")
        }
        var person: JSONObject?
        let result = try await call("GET", "/v7/profiles/\(pid)")
        if result.status == 200, let data = JSON.object(result.data) {
            person = data.objs("profiles").first ?? (data["profileId"] != nil ? data : nil)
        }
        guard let person else {
            if let card {
                return Profile(id: userId, source: .grindr, name: card.name, age: card.age, distanceMiles: card.distanceMiles,
                               online: card.online, photos: card.photo.isEmpty ? [] : [card.photo], blurb: card.blurb,
                               stats: [], conversationId: nil)
            }
            throw ApiError(status: result.status == 200 ? 404 : result.status, message: Self.errorMessage(result))
        }
        let distance = Self.miles(person) ?? card?.distanceMiles
        let loc = person.obj("location") ?? [:]
        let neighborhood = ProfileGeo.label(
            hood: [person["neighbourhood"], person["neighborhood"], person["suburb"], person["district"], person["area"],
                   loc["neighbourhood"], loc["neighborhood"], loc["suburb"], loc["district"]],
            city: [person["city"], person["town"], loc["city"], loc["town"]],
            name: [person["locationName"], person["displayLocation"], loc["name"], person["city"], loc["city"]]
        )
        let point = ProfileGeo.point(person) ?? ProfileGeo.point(loc)
        return Profile(
            id: userId,
            source: .grindr,
            name: String((person.str("displayName") ?? card?.name ?? "").prefix(40)),
            age: JSONValue.age(person["age"]) ?? card?.age,
            distanceMiles: distance,
            online: Dates.parse(person["onlineUntil"]).map { $0 > Date() } ?? (card?.online ?? false),
            photos: Self.allHashes(person).map { Self.photoURLs($0, large: true) },
            blurb: String((person.str("aboutMe") ?? card?.blurb ?? "").prefix(400)),
            stats: Self.statRows(person, distance: distance),
            conversationId: nil,
            neighborhood: neighborhood,
            latitude: point?.lat,
            longitude: point?.lng,
            rightNow: person.str("rightNow")
        )
    }

    private static func names(_ value: Any?, _ table: [Int: String]) -> [String] {
        let list = (value as? [Any]) ?? (value.map { [$0] } ?? [])
        var out: [String] = []
        for item in list {
            if let n = JSONValue.number(item), let name = table[Int(n)], !out.contains(name) { out.append(name) }
        }
        return out
    }

    private static func statRows(_ person: JSONObject, distance: Double?) -> [StatRow] {
        var rows: [StatRow] = []
        if let age = JSONValue.age(person["age"]) { rows.append(StatRow(label: "Age", value: "\(age)")) }
        if let cm = JSONValue.bounded(person["height"] ?? person["heightCm"], 120, 230) {
            rows.append(StatRow(label: "Height", value: Units.height(cm: cm)))
        }
        if var grams = JSONValue.number(person["weight"] ?? person["weightGrams"]) {
            if grams > 400 { grams /= 1000 }
            if (40...320).contains(grams) { rows.append(StatRow(label: "Weight", value: Units.weight(kg: grams))) }
        }
        let ethnicity = optionLabels(person["ethnicity"], ethnicities)
        if !ethnicity.isEmpty { rows.append(StatRow(label: "Ethnicity", value: ethnicity.joined(separator: ", "))) }
        if let body = names(person["bodyType"], bodies).first { rows.append(StatRow(label: "Body type", value: body)) }
        if let position = names(person["sexualPosition"], positions).first { rows.append(StatRow(label: "Position", value: position)) }
        let tribeList = names(person["grindrTribes"] ?? person["tribes"], tribes)
        if !tribeList.isEmpty { rows.append(StatRow(label: "Tribes", value: tribeList.joined(separator: ", "))) }
        let hiv = optionLabels(person["hivStatus"], hivStatuses)
        if !hiv.isEmpty { rows.append(StatRow(label: "HIV status", value: hiv.joined(separator: ", "))) }
        return rows
    }

    /// Read a Grindr field that can hold an id, a label, or a list of either.
    private static func optionLabels(_ value: Any?, _ table: [Int: String]) -> [String] {
        let list: [Any] = (value as? [Any]) ?? (value.map { [$0] } ?? [])
        var out: [String] = []
        for item in list {
            var name: String?
            if let n = JSONValue.number(item), let hit = table[Int(n)] { name = hit }
            else if let s = item as? String, !s.isEmpty { name = s }
            if let name, !out.contains(name) { out.append(name) }
        }
        return out
    }

    /// Grindr only keeps a block for people you've chatted with, so a block
    /// that doesn't stick falls back to hiding the profile, as on desktop.
    func block(_ userId: String) async throws {
        guard let pid = otherId(userId: userId, conversationId: nil) else { throw ApiError(status: 400, message: "Unknown profile.") }
        guard pid != session?.profileId else { throw ApiError(status: 400, message: "You can't block your own profile.") }
        _ = try requireOK(try await call("POST", "/v3/me/blocks/\(pid)"), [200, 201, 204])
        let list = try? await call("GET", "/v3.1/me/blocks")
        let blocking = list.flatMap { JSON.object($0.data) }?.arr("blocking") ?? []
        let stuck = blocking.contains { item in
            ((item as? JSONObject)?.digits("profileId") ?? (item as? NSNumber)?.stringValue ?? (item as? String)) == pid
        }
        if list?.status == 200 && !stuck {
            _ = try requireOK(try await call("POST", "/v1/me/hides/\(pid)"), [200, 201, 204])
        }
        removed.insert(pid)
    }
}
