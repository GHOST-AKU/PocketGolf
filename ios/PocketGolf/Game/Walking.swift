import Foundation
import QuartzCore
import PocketGolfCore
import PocketGolfSteps

extension StepSource {
    var title: String { self == .phone ? "iPhone 计步" : "健康 · 含手表" }
}

extension Game {
    func refreshSteps(choosing source: StepSource? = nil) {
        guard active, !stepBusy, let wallet else { return }
        stepBusy = true
        stepMessage = nil
        stepTask = Task {
            defer { stepBusy = false }
            do {
                let next: StepBalance
                if let source {
                    next = try await wallet.connect(source)
                } else {
                    next = try await wallet.refresh()
                }
                if Task.isCancelled { return }
                balance = next
                switch next.status {
                case .notConnected: break
                case .unavailable: stepMessage = "这个来源暂时不可用，原余额保留。"
                case .denied: stepMessage = "未获得运动权限。可在系统设置中开启，也可使用辅助移动。"
                case .noReadableData: stepMessage = "还没有可读步数，请检查来源记录和读取权限。"
                case .unchanged: stepMessage = "没有新增步数。"
                case .baseline: stepMessage = "已记下新来源的起点，从下一次新增步数开始累计。"
                case .zero: stepMessage = "同步完成，今天记录了 0 步。"
                case .credited(let steps): stepMessage = "本次已存入 \(steps) 步。"
                case .clockChanged: stepMessage = "系统时间有变化，暂缓同步。"
                case .stale: stepMessage = "本次读取已中断，回到前台后可重新同步。"
                case .failed: stepMessage = "暂时读不到步数，已有余额不变。"
                }
            } catch {
                balance = await wallet.balance()
                stepMessage = "无法连接此来源，已有余额保留。"
            }
        }
    }

    func stopSteps() {
        guard !stepBusy, let wallet else { return }
        stepBusy = true
        Task {
            defer { stepBusy = false }
            do {
                try await wallet.disconnect()
                balance = await wallet.balance()
                stepMessage = "已停止读取，已存步数保留。系统权限可以在设置中撤销。"
            } catch { stepMessage = "未能保存更改，请稍后重试。" }
        }
    }

    func recoverPayment() async {
        guard !working, let walk = round.walk, walk.method == .paying else { return }
        guard let wallet else { notify("暂时无法打开钱包，已保留本次移动"); return }
        working = true
        defer { working = false }
        do {
            let receipt = await wallet.paidSteps(for:walk.id)
            balance = await wallet.balance()
            var next = round
            try next.resolveDebit(walk.id,debit:receipt,balance:available)
            try await persist(next)
        } catch { notify("尚未恢复扣步记录，请稍后重试") }
    }

    func travel(useBalance: Bool) {
        guard !locked, !round.single, let walk = round.walk else { return }
        if walk.method == .paying {
            Task { await recoverPayment() }
            return
        }
        working = true
        Task {
            defer { working = false }
            do {
                var next = round
                if useBalance {
                    guard let wallet, let price = walk.price, price > 0 else { notify("可选择辅助移动"); return }
                    let before = await wallet.balance()
                    guard Int64(price) <= before.available else { panel = .steps; return }
                    try next.prepareDebit(walk.id,source:before.source?.rawValue)
                    try await persist(next)
                    let paid = try await wallet.spend(Int64(price),for:walk.id)
                    balance = await wallet.balance()
                    try next.resolveDebit(walk.id,debit:paid ? Int64(price) : nil,balance:available)
                    try await persist(next)
                    if !paid { notify("步数不足，余额未变"); return }
                } else {
                    try next.assist(walk.id,balance:available)
                    try await persist(next)
                }
                panel = .map
                orbit = Orbit()
                if active && !minimal, let route = walk.route {
                    walkStart = CACurrentMediaTime()
                    walkPlayback = route
                    routeTimer?.cancel()
                    routeTimer = Task { [weak self] in
                        do { try await Task.sleep(nanoseconds:1_420_000_000) } catch { return }
                        self?.walkPlayback = nil
                        self?.feedback.ready()
                    }
                } else if active { feedback.ready() }
            } catch {
                if round.walk?.method == .paying { notify("点「恢复移动」核对上次扣步，不会重复扣款") }
                else { notify("移动未能保存，原有余额保留") }
            }
        }
    }
}
