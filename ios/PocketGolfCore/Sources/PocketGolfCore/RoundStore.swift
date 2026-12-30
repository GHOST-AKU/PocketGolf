import Foundation

/// One actor owns the official slot. Each save uses a compare-and-swap
/// revision and an atomic rename. Practice rounds never enter this store.
public actor RoundStore {
    public struct Snapshot: Codable, Sendable {
        public let revision: Int
        public let active: Round
        public let recent: [Round]
    }

    private let url: URL
    private var current: Snapshot?

    public init(folder: URL? = nil) throws {
        let fm = FileManager.default
        let root = try folder ?? fm.url(for:.applicationSupportDirectory,in:.userDomainMask,appropriateFor:nil,create:true)
        var dir = root.appendingPathComponent("PocketGolf",isDirectory:true)
        try fm.createDirectory(at:dir,withIntermediateDirectories:true)
        #if os(iOS)
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try dir.setResourceValues(values)
        #endif
        url = dir.appendingPathComponent("rounds.plist")
    }

    @discardableResult private func write(_ snapshot: Snapshot) throws -> Snapshot {
        let encoder = PropertyListEncoder()
        encoder.outputFormat = .binary
        let data = try encoder.encode(snapshot)
        #if os(iOS)
        try data.write(to:url,options:[.atomic,.completeFileProtection])
        #else
        try data.write(to:url,options:.atomic)
        #endif
        current = snapshot
        return snapshot
    }

    public func open(course: Course) throws -> Snapshot {
        if let current { return current }
        if !FileManager.default.fileExists(atPath:url.path) {
            return try write(Snapshot(revision:0,active:Round(course:course),recent:[]))
        }
        let saved = try PropertyListDecoder().decode(Snapshot.self,from:Data(contentsOf:url))
        guard saved.active.accepts(course) else { throw GameError.invalidSave }
        current = saved
        return saved
    }

    public func save(_ next: Round, revision: Int) throws -> Snapshot {
        guard let old = current, old.revision == revision, old.active.id == next.id,
              !next.single, next.abandoned == nil else { throw GameError.stale }
        return try write(Snapshot(revision:revision+1,active:next,recent:old.recent))
    }

    public func restart(course: Course, revision: Int) throws -> Snapshot {
        guard let old = current, old.revision == revision else { throw GameError.stale }
        var last = old.active
        if !last.closed { try last.abandon() }
        var history = old.recent
        if !last.receipts.isEmpty { history.insert(last,at:0) }
        return try write(Snapshot(revision:revision+1,active:Round(course:course),
                                  recent:Array(history.prefix(12))))
    }
}
