import Foundation

public struct CatalogAssetIdentity: Codable, Equatable, Sendable {
    public let eTag: String?
    public let lastModified: String?
    public let contentLength: Int64?
    /// SHA-256 of the uncompressed catalog, from catalog-manifest.json. The
    /// strongest identity: when both sides have one it alone decides.
    public let snapshotId: String?

    public init(eTag: String?, lastModified: String?, contentLength: Int64?, snapshotId: String? = nil) {
        self.eTag = eTag
        self.lastModified = lastModified
        self.contentLength = contentLength
        self.snapshotId = snapshotId
    }

    public init(manifest: CatalogReleaseManifest) {
        self.init(eTag: nil, lastModified: nil, contentLength: manifest.compressedByteSize, snapshotId: manifest.snapshotId)
    }

    public func matches(_ other: Self) -> Bool? {
        if let snapshotId, let otherSnapshotId = other.snapshotId {
            return snapshotId == otherSnapshotId
        }
        if let eTag, let otherETag = other.eTag {
            return eTag == otherETag
        }
        if let lastModified, let otherLastModified = other.lastModified,
           let contentLength, let otherContentLength = other.contentLength {
            return lastModified == otherLastModified && contentLength == otherContentLength
        }
        return nil
    }

    init?(response: HTTPURLResponse) {
        let eTag = response.value(forHTTPHeaderField: "ETag")
        let lastModified = response.value(forHTTPHeaderField: "Last-Modified")
        let contentLength = response.expectedContentLength > 0 ? response.expectedContentLength : nil
        guard eTag != nil || lastModified != nil || contentLength != nil else { return nil }
        self.init(eTag: eTag, lastModified: lastModified, contentLength: contentLength)
    }
}

public struct CatalogAssetMetadata: Equatable, Sendable {
    public let identity: CatalogAssetIdentity?
    public let byteCount: Int64?
    public let songCount: Int?
    public let manifest: CatalogReleaseManifest?

    public init(identity: CatalogAssetIdentity?, byteCount: Int64?, songCount: Int? = nil, manifest: CatalogReleaseManifest? = nil) {
        self.identity = identity
        self.byteCount = byteCount
        self.songCount = songCount
        self.manifest = manifest
    }
}

public protocol CatalogAssetMetadataService: Sendable {
    func remoteAsset() async throws -> CatalogAssetMetadata
    func installedAssetIdentity() async -> CatalogAssetIdentity?
    func recordInstalledAsset(_ identity: CatalogAssetIdentity?) async throws
    /// The channel's catalog-manifest.json, or nil when it is missing, invalid or unreachable.
    func releaseManifest() async -> CatalogReleaseManifest?
}

public extension CatalogAssetMetadataService {
    func releaseManifest() async -> CatalogReleaseManifest? { nil }
}

public actor CatalogAssetMetadataTracker: CatalogAssetMetadataService {
    typealias FetchResponse = @Sendable (URLRequest) async throws -> URLResponse
    typealias FetchData = @Sendable (URLRequest) async throws -> (Data, URLResponse)

    private let configuration: CatalogConfiguration
    private let fetchResponse: FetchResponse
    private let fetchData: FetchData?

    public init(configuration: CatalogConfiguration, session: URLSession = .shared) {
        self.init(
            configuration: configuration,
            fetchResponse: { request in
                let (_, response) = try await session.data(for: request)
                return response
            },
            fetchData: { request in try await session.data(for: request) }
        )
    }

    init(configuration: CatalogConfiguration, fetchResponse: @escaping FetchResponse, fetchData: FetchData? = nil) {
        self.configuration = configuration
        self.fetchResponse = fetchResponse
        self.fetchData = fetchData
    }

    public func releaseManifest() async -> CatalogReleaseManifest? {
        guard let fetchData else { return nil }
        let request = URLRequest(
            url: CatalogReleaseManifest.channelURL(for: configuration.downloadURL),
            cachePolicy: .reloadIgnoringLocalCacheData
        )
        guard let (data, response) = try? await fetchData(request),
              let http = response as? HTTPURLResponse,
              (200..<300).contains(http.statusCode) else { return nil }
        return try? CatalogReleaseManifest.decode(data, supportedSchema: configuration.contract.schemaVersion)
    }

    public func remoteAsset() async throws -> CatalogAssetMetadata {
        if let manifest = await releaseManifest() {
            return CatalogAssetMetadata(
                identity: CatalogAssetIdentity(manifest: manifest),
                byteCount: manifest.compressedByteSize,
                songCount: manifest.songCount,
                manifest: manifest
            )
        }
        var request = URLRequest(
            url: configuration.downloadURL,
            cachePolicy: .reloadIgnoringLocalCacheData
        )
        request.httpMethod = "HEAD"
        let response = try await fetchResponse(request)
        guard let response = response as? HTTPURLResponse else { throw CatalogError.emptyResponse }
        guard (200..<300).contains(response.statusCode) else { throw CatalogError.http(response.statusCode) }
        let byteCount = response.expectedContentLength > 0 ? response.expectedContentLength : nil
        return CatalogAssetMetadata(
            identity: CatalogAssetIdentity(response: response),
            byteCount: byteCount
        )
    }

    public func installedAssetIdentity() -> CatalogAssetIdentity? {
        try? JSONDecoder().decode(
            CatalogAssetIdentity.self,
            from: Data(contentsOf: installedIdentityURL)
        )
    }

    public func recordInstalledAsset(_ identity: CatalogAssetIdentity?) throws {
        try FileManager.default.createDirectory(
            at: configuration.directoryURL,
            withIntermediateDirectories: true
        )
        try? FileManager.default.removeItem(at: installedIdentityURL)
        guard let identity else { return }
        try JSONEncoder().encode(identity).write(to: installedIdentityURL, options: .atomic)
    }

    private var installedIdentityURL: URL {
        configuration.directoryURL.appending(path: "installed-asset.json")
    }
}
