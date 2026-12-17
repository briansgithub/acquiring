import CryptoKit
import Foundation

/// The release channel's `catalog-manifest.json` (contracts/catalog/README.md):
/// which catalog snapshot is current, where its fixed-path archive lives, and
/// the checksums a download must match before it is installed.
public struct CatalogReleaseManifest: Codable, Equatable, Sendable {
    public struct File: Codable, Equatable, Sendable {
        public let name: String
        public let byteSize: Int64
        public let checksum: String
        public let compressedByteSize: Int64
        public let compressedChecksum: String
    }

    public let schemaVersion: Int
    public let snapshotId: String
    public let releaseTag: String?
    public let songCount: Int
    public let downloadUrl: String
    public let files: [File]

    public static let filename = "catalog-manifest.json"

    /// The manifest sits beside the channel archive.
    public static func channelURL(for downloadURL: URL) -> URL {
        downloadURL.deletingLastPathComponent().appending(path: filename)
    }

    public var archive: File? { files.first { $0.name == "catalog.db" } }
    public var downloadURL: URL? { URL(string: downloadUrl) }
    public var compressedByteSize: Int64 { archive?.compressedByteSize ?? 0 }
    public var compressedChecksum: String { archive?.compressedChecksum ?? "" }

    public static func decode(_ data: Data, supportedSchema: Int = 3) throws -> CatalogReleaseManifest {
        let manifest: CatalogReleaseManifest
        do {
            manifest = try JSONDecoder().decode(CatalogReleaseManifest.self, from: data)
        } catch {
            throw CatalogError.invalidSchema("catalog-manifest.json could not be decoded: \(error.localizedDescription)")
        }
        try manifest.validate(supportedSchema: supportedSchema)
        return manifest
    }

    func validate(supportedSchema: Int) throws {
        func invalid(_ field: String) -> CatalogError { .invalidSchema("catalog-manifest.json has an invalid \(field)") }
        guard schemaVersion == supportedSchema else { throw invalid("schemaVersion \(schemaVersion)") }
        guard Self.isSHA256(snapshotId) else { throw invalid("snapshotId") }
        guard songCount > 0 else { throw invalid("songCount") }
        guard let url = downloadURL, url.scheme == "https" else { throw invalid("downloadUrl") }
        guard let archive else { throw invalid("files entry for catalog.db") }
        guard Self.isSHA256(archive.checksum), Self.isSHA256(archive.compressedChecksum) else { throw invalid("checksum") }
        guard archive.byteSize > 0, archive.compressedByteSize > 0 else { throw invalid("size") }
    }

    static func isSHA256(_ value: String) -> Bool {
        value.count == 64 && value.allSatisfy { ("0"..."9").contains($0) || ("a"..."f").contains($0) }
    }

    /// Lowercase hex SHA-256 of a file, streamed.
    public static func sha256Hex(of url: URL) throws -> String {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var hasher = SHA256()
        while let chunk = try handle.read(upToCount: 4 * 1024 * 1024), !chunk.isEmpty {
            hasher.update(data: chunk)
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }
}
