import Foundation
import CoreMotion
import HealthKit
import UIKit

public enum StepSource: String, Codable, Sendable {
    case phone, healthKit
    public var available: Bool {
        switch self {
        case .phone: return CMPedometer.isStepCountingAvailable()
        case .healthKit:
            let enabled = Bundle.main.object(forInfoDictionaryKey: "PGHealthKitEnabled") as? String
            return enabled != "NO" && HKHealthStore.isHealthDataAvailable()
        }
    }
}

public enum StepStatus: Equatable, Sendable {
    case notConnected, unavailable, denied, noReadableData, unchanged, baseline, zero
    case credited(Int64)
    case stale, clockChanged, failed
}

public struct StepBalance: Sendable {
    public let available: Int64
    public let source: StepSource?
    public let lastRead: Date?
    public let earnedToday: Int64
    public let spentToday: Int64
    public let status: StepStatus
}

public enum StepAccountError: Error { case invalidDebit, conflictingDebit }

/// An iOS host calls connect only in response to a tap, and refresh only on
/// foreground activation or a manual request. No pedometer stream or observer.
public actor StepAccount {
    private struct Account: Codable {
        var selected: StepSource?
        var lastSource: StepSource?
        var day = 0
        var start: Date?
        var lastRead: Date?
        var high: Int64 = 0
        var available: Int64 = 0
        var debits: [UUID: Int64] = [:]
        var earnedDay: Int64?
        var spentDay: Int64?
        var lastSpend: Date?
    }

    private let pedometer = CMPedometer()
    private lazy var health = HKHealthStore()
    private let path: URL
    private var account: Account
    private var revision: UInt64 = 0
    private let now: @Sendable () -> Date

    public init(now: @escaping @Sendable () -> Date = { Date() }) throws {
        let fm = FileManager.default
        var folder = try fm.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                appropriateFor: nil, create: true)
            .appendingPathComponent("PocketGolfSteps", isDirectory: true)
        try fm.createDirectory(at: folder, withIntermediateDirectories: true)
        var flags = URLResourceValues()
        flags.isExcludedFromBackup = true
        try folder.setResourceValues(flags)
        let url = folder.appendingPathComponent("wallet.json")
        path = url
        self.now = now
        if fm.fileExists(atPath: url.path) {
            account = try JSONDecoder().decode(Account.self, from: Data(contentsOf: url))
        } else {
            account = Account()
        }
    }

    private func commit(_ next: Account) throws {
        try JSONEncoder().encode(next).write(to: path, options: [.atomic, .completeFileProtection])
        account = next
    }

    public func balance() -> StepBalance {
        report(account.selected == nil ? .notConnected : .unchanged)
    }

    private func report(_ status: StepStatus) -> StepBalance {
        let today = now()
        let calendar = Calendar.current
        let earned = account.lastRead.map { calendar.isDate($0, inSameDayAs: today) } == true
        let spent = account.lastSpend.map { calendar.isDate($0, inSameDayAs: today) } == true
        return StepBalance(available: account.available, source: account.selected,
                           lastRead: account.lastRead,
                           earnedToday: earned ? (account.earnedDay ?? 0) : 0,
                           spentToday: spent ? (account.spentDay ?? 0) : 0,
                           status: status)
    }

    @MainActor private static func foreground() -> Bool {
        UIApplication.shared.applicationState == .active
    }

    /// Calling disconnect blocks pending results. Revoking OS access is a
    /// separate user action in Settings / Health.
    public func disconnect() throws {
        revision &+= 1
        var next = account
        next.selected = nil
        try commit(next)
    }

    public func connect(_ source: StepSource = .phone) async throws -> StepBalance {
        guard source.available else { return report(.unavailable) }
        guard await Self.foreground() else { return report(.stale) }
        revision &+= 1
        let token = revision
        if source == .healthKit {
            let type = HKQuantityType(.stepCount)
            try await health.requestAuthorization(toShare: [], read: [type])
            // Successful presentation of the sheet does not imply read access.
        } else if Self.motionDenied {
            return report(.denied)
        }
        guard revision == token, !Task.isCancelled else { return report(.stale) }
        var next = account
        next.selected = source
        try commit(next)
        return try await refresh()
    }

    private static var motionDenied: Bool {
        let status = CMPedometer.authorizationStatus()
        return status == .denied || status == .restricted
    }

    public func refresh() async throws -> StepBalance {
        guard let source = account.selected else { return report(.notConnected) }
        guard source.available else { return report(.unavailable) }
        guard !Task.isCancelled, await Self.foreground(), source == account.selected else { return report(.stale) }
        if source == .phone && Self.motionDenied { return report(.denied) }
        revision &+= 1
        let token = revision
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        let end = now()
        let parts = calendar.dateComponents([.year, .month, .day], from: end)
        guard let y = parts.year, let m = parts.month, let d = parts.day else {
            return report(.clockChanged)
        }
        let day = y * 10_000 + m * 100 + d
        let same = account.day == day
        let midnight = calendar.startOfDay(for: end)
        let last = account.lastRead ?? Date.distantPast
        let start = same ? (account.start ?? midnight) : max(midnight, last)
        guard day >= account.day, end > last, end > start else { return report(.clockChanged) }
        let total: Int64?
        do {
            switch source {
            case .phone:
                // Core Motion retains at most seven days. Only this local day
                // should ever be awarded, even after a long absence.
                guard end.timeIntervalSince(start) <= 7 * 86400 else { return report(.clockChanged) }
                total = try await phoneTotal(start, end)
            case .healthKit:
                total = try await healthTotal(start, end)
            }
        } catch {
            if Task.isCancelled || token != revision { return report(.stale) }
            if source == .healthKit, (error as? HKError)?.code == .errorNoData {
                return report(.noReadableData)
            }
            return report(source == .phone && Self.motionDenied ? .denied : .failed)
        }
        guard await Self.foreground(), token == revision, source == account.selected,
              !Task.isCancelled else { return report(.stale) }
        let finished = now()
        guard calendar.timeZone == .current, finished >= end,
              calendar.isDate(end, inSameDayAs: finished) else { return report(.clockChanged) }
        guard let total, total >= 0 else { return report(.noReadableData) }
        let switched = same && account.lastSource != nil && account.lastSource != source
        let high = same ? account.high : 0
        let credit = switched ? 0 : max(0, total - high)
        var next = account
        guard next.available <= Int64.max - credit else { return report(.failed) }
        next.available += credit
        next.earnedDay = (same ? (account.earnedDay ?? 0) : 0) + credit
        next.day = day
        next.start = start
        next.lastRead = end
        next.lastSource = source
        next.high = max(total, high)
        try commit(next)
        if switched { return report(.baseline) }
        if total == 0 { return report(.zero) }
        return report(credit > 0 ? .credited(credit) : .unchanged)
    }

    /// Read-only reconciliation for a game that closed between intent and arrival.
    public func paidSteps(for walk: UUID) -> Int64? { account.debits[walk] }

    /// The host reuses a walk's stable ID when retrying a debit.
    @discardableResult public func spend(_ steps: Int64, for walk: UUID) throws -> Bool {
        guard steps > 0 else { throw StepAccountError.invalidDebit }
        if let previous = account.debits[walk] {
            guard previous == steps else { throw StepAccountError.conflictingDebit }
            return true
        }
        guard account.available >= steps else { return false }
        var next = account
        next.available -= steps
        let date = now()
        let same = account.lastSpend.map { Calendar.current.isDate($0, inSameDayAs: date) } == true
        next.spentDay = (same ? (account.spentDay ?? 0) : 0) + steps
        next.lastSpend = date
        next.debits[walk] = steps
        try commit(next)
        return true
    }

    private func phoneTotal(_ start: Date, _ end: Date) async throws -> Int64? {
        try await withCheckedThrowingContinuation { continuation in
            pedometer.queryPedometerData(from: start, to: end) { data, error in
                if let error { continuation.resume(throwing: error) }
                else { continuation.resume(returning: data?.numberOfSteps.int64Value) }
            }
        }
    }

    private func healthTotal(_ start: Date, _ end: Date) async throws -> Int64? {
        let type = HKQuantityType(.stepCount)
        let interval = HKQuery.predicateForSamples(withStart: start, end: end, options: [.strictStartDate])
        return try await withCheckedThrowingContinuation { continuation in
            // Ask for one system total. Never use .separateBySource, add
            // individual device counts, or add Core Motion on top.
            let query = HKStatisticsQuery(quantityType: type, quantitySamplePredicate: interval,
                                          options: [.cumulativeSum]) { _, result, error in
                if let error { continuation.resume(throwing: error) }
                else {
                    let n = result?.sumQuantity()?.doubleValue(for: .count())
                    continuation.resume(returning: n.flatMap { Int64(exactly: $0.rounded(.down)) })
                }
            }
            health.execute(query)
        }
    }
}
