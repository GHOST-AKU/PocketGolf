import Foundation

public enum Stage: String, Codable, Sendable { case playing, walking, arrived, won }
public enum GameError: Error { case stale, conflictingShot, invalidSave, debitMismatch }

/// Save only the result necessary for a scorecard. The sensor window, attitude
/// samples and full flight path are transient.
public struct Receipt: Identifiable, Codable, Sendable, Equatable {
    public let id, roundID: UUID
    public let holeIndex, sequence, shotIndex, stroke: Int
    public let algorithm: Int
    public let date: Date
    public let uptime: Double
    public let start, landing: Vec
    public let touch: Bool
    public let club: Club
    public let aim: Double
    public let launch: Launch
    public let lie: Lie
    public let carry, roll: Double
    public let cup: CupResult
    public let impacts: [Impact]
    public var holed: Bool { cup == .direct || cup == .rim }
    public var score: Int { stroke + (lie.penalty ? 1 : 0) }
}

public struct Walk: Identifiable, Codable, Sendable, Equatable {
    public enum Method: String, Codable, Sendable { case open, paying, wallet, assisted, abandoned }
    public let id, roundID, shotID: UUID
    public let holeIndex: Int
    public let route: Route?
    public let started: Date
    public let startBalance: Int64
    public internal(set) var method: Method = .open
    public internal(set) var source: String?
    public internal(set) var ended: Date?
    public internal(set) var balanceAfter: Int64?
    public var price: Int? { route?.steps }
    public var debit: Int { method == .wallet ? (price ?? 0) : 0 }
}

public struct HoleScore: Codable, Identifiable, Sendable, Equatable {
    public let holeIndex, par, strokes, penalties, steps: Int
    public var id: Int { holeIndex }
    public var relative: Int { strokes-par }
}

public struct Round: Identifiable, Codable, Sendable {
    public let id: UUID
    public let courseID: String
    public let courseVersion: Int
    public let started: Date
    public let single: Bool
    public private(set) var holeIndex: Int
    public private(set) var stage: Stage = .playing
    public private(set) var ball = Vec()
    public private(set) var scores: [HoleScore] = []
    public private(set) var receipts: [Receipt] = []
    public private(set) var walks: [Walk] = []
    public private(set) var completed: Date?
    public private(set) var abandoned: Date?

    public init(course: Course, singleHole: Int? = nil, id: UUID = UUID(), now: Date = Date()) {
        self.id = id
        started = now
        courseID = course.id
        courseVersion = course.version
        single = singleHole != nil
        holeIndex = singleHole ?? 0
    }

    public var strokes: Int { receipts.last?.holeIndex == holeIndex ? receipts.last?.score ?? 0 : 0 }
    public var last: Receipt? { receipts.last?.holeIndex == holeIndex ? receipts.last : nil }
    public var walk: Walk? { stage == .walking ? walks.last : nil }
    public var steps: Int { walks.reduce(0) { $0 + $1.debit } }
    public var total: Int { scores.reduce(0) { $0 + $1.strokes } + (stage == .won ? 0 : strokes) }
    public var relative: Int { scores.reduce(0) { $0 + $1.relative } }
    public var closed: Bool { completed != nil || abandoned != nil }

    public func accepts(_ course: Course) -> Bool {
        guard courseID == course.id, courseVersion == course.version, course.holes.indices.contains(holeIndex),
              ball.finite, !single, abandoned == nil else { return false }
        if stage == .walking {
            guard let w = walk, w.roundID == id, w.shotID == receipts.last?.id,
                  w.method == .open || w.method == .paying else { return false }
        }
        return true
    }

    public func confirm(_ shot: Shot, id shotID: UUID = UUID(), now: Date = Date(),
                        uptime: Double = ProcessInfo.processInfo.systemUptime) -> Receipt {
        Receipt(id:shotID,roundID:id,holeIndex:holeIndex,sequence:receipts.count+1,
                shotIndex:(last?.shotIndex ?? 0)+1,stroke:strokes+1,algorithm:GolfBall.algorithm,
                date:now,uptime:uptime,start:shot.start,landing:shot.end,touch:shot.strike.touch,
                club:shot.club,aim:shot.aim,launch:shot.launch,lie:shot.lie,carry:shot.carry,roll:shot.roll,
                cup:shot.cup,impacts:shot.impacts)
    }

    /// The local position and receipt move together in the next atomic snapshot.
    /// Replaying an earlier receipt cannot rewind the active hole.
    @discardableResult public mutating func record(_ event: Receipt, on course: Course,
                                                   balance: Int64, walkID: UUID = UUID()) throws -> Bool {
        if let old = receipts.first(where: { $0.id == event.id }) {
            guard old == event else { throw GameError.conflictingShot }
            return false
        }
        guard !closed, stage == .playing, course.id == courseID, course.version == courseVersion,
              course.holes.indices.contains(holeIndex), event.roundID == id,
              event.holeIndex == holeIndex, event.sequence == receipts.count+1,
              event.shotIndex == (last?.shotIndex ?? 0)+1, event.stroke == strokes+1,
              event.start == ball, event.landing.finite else { throw GameError.stale }
        let hole = course.holes[holeIndex]
        receipts.append(event)
        if event.lie.penalty { return true }
        ball = event.landing.at(0)
        if event.holed {
            ball = hole.cup
            stage = .won
            let penalty = receipts.filter { $0.holeIndex == holeIndex && $0.lie.penalty }.count
            let steps = walks.filter { $0.holeIndex == holeIndex }.reduce(0) { $0 + $1.debit }
            scores.append(HoleScore(holeIndex:holeIndex,par:hole.par,strokes:event.score,penalties:penalty,steps:steps))
            if single || holeIndex == course.holes.count-1 { completed = event.date }
        } else if !single && (ball-event.start).length > 0.01 {
            // An unreachable route still permits an explicit no-debit assisted
            // move. Never charge an invented straight path through a lake.
            let route = try? hole.route(from:event.start,to:ball)
            walks.append(Walk(id:walkID,roundID:id,shotID:event.id,holeIndex:holeIndex,
                              route:route,started:event.date,startBalance:balance))
            stage = .walking
        }
        return true
    }

    public mutating func prepareDebit(_ walkID: UUID, source: String?) throws {
        guard let w = walk, w.id == walkID, w.method == .open, (w.price ?? 0) > 0 else { throw GameError.stale }
        walks[walks.count-1].source = source
        walks[walks.count-1].method = .paying
    }

    /// A payment intent is saved before the wallet debit. If the app is
    /// interrupted, resolve with the wallet receipt for this exact walk ID.
    /// A missing receipt simply reopens the walk without spending.
    public mutating func resolveDebit(_ walkID: UUID, debit: Int64?, balance: Int64, now: Date = Date()) throws {
        guard let w = walk, w.id == walkID, w.method == .paying else { throw GameError.stale }
        let index = walks.count-1
        guard let debit else {
            walks[index].method = .open
            walks[index].source = nil
            return
        }
        guard debit > 0, let price = w.price, Int64(price) == debit else { throw GameError.debitMismatch }
        walks[index].method = .wallet
        walks[index].ended = now
        walks[index].balanceAfter = balance
        stage = .arrived
    }

    public mutating func assist(_ walkID: UUID, balance: Int64, now: Date = Date()) throws {
        guard let w = walk, w.id == walkID, w.method == .open else { throw GameError.stale }
        let index = walks.count-1
        walks[index].method = .assisted
        walks[index].ended = now
        walks[index].balanceAfter = balance
        stage = .arrived
    }

    public mutating func advance() throws {
        if stage == .arrived { stage = .playing; return }
        guard stage == .won, !closed, !single else { throw GameError.stale }
        holeIndex += 1
        ball = Vec()
        stage = .playing
    }

    public mutating func abandon(now: Date = Date()) throws {
        guard !closed, walk?.method != .paying else { throw GameError.stale }
        if stage == .walking {
            walks[walks.count-1].method = .abandoned
            walks[walks.count-1].ended = now
        }
        abandoned = now
    }
}
