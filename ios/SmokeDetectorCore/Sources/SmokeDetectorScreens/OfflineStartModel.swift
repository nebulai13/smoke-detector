import Foundation
import Observation
import SmokeDetectorCore

/// Starting without a connection (FR-LOG-02, NFR-03; HLD §6.2 "Starting without a connection", decided by the owner on
/// 2026-12-08 in exactly this narrow form; web: `OfflineStartScreen.tsx`). Made by the view at
/// `Route.offlineStart(accountId:)`, for that account; a new one for every visit.
///
/// It offers one thing: to log a session for the account last signed in here, and to undo a log of this visit.
/// Nothing stored is shown, because whoever has the phone in hand need not be the account's owner: no name, no count
/// of the day, no history, not how many logs waited before, and not the product the account logged last. So:
///
/// - `product` is the first product of the contract (cigarette) at first, whatever the account logs; another can be
///   chosen, and the choice is remembered nowhere (a new visit starts with cigarette again).
/// - `logButton` is `dashboard.log` with the name of `product` (`+1 Cigarette`).
/// - `log()`: one log of `product` into the account's logbook (`app.services.logbook(for: accountId).log`); nothing
///   is sent from here. `status` then says `offline.logged` with the number of logs of THIS visit (none before:
///   `nil`). A logbook that fails: `message` is `problem.unexpected`.
/// - `undo()`: takes back the last log of this visit (`Logbook.remove`), never one from before; `canUndo` only while
///   this visit has a log.
/// - One change of the logbook at a time: an undo must know the log before it.
/// - "Try again" is `app.tryAgain()`, which shows `app.retrying` and `app.offlineNotice` (`offline.stillOffline`).
///
/// The words are in the device's language (`app.language`): the account's is not known without a connection.
/// The view's job: the focus goes on to the log button when "Undo" disappears; `status` and `app.offlineNotice` are
/// announced (live region).
@MainActor
@Observable
public final class OfflineStartModel {
    @ObservationIgnored public let app: AppModel
    /// The account the logs are for. Never shown.
    @ObservationIgnored public let accountId: String

    public var product: ProductType = .cigarette
    public private(set) var status: Phrase?
    public private(set) var message: Phrase?

    public init(app: AppModel, accountId: String) {
        self.app = app
        self.accountId = accountId
    }

    /// The products to choose from, in the order of the contract.
    /// The logs of this visit, oldest first: the only ones "Undo" can take back.
    private var thisVisit: [String] = []
    /// The change of the logbook under way: the next one waits for it.
    @ObservationIgnored private var lastChange: Task<Void, Never>?

    public var products: [ProductType] {
        ProductType.allCases
    }

    /// The words of the log button: `dashboard.log` with the name of the product.
    public var logButton: Phrase? {
        Phrase(.dashboardLog, .key(Self.name(of: product)))
    }

    /// Whether "Undo" is offered.
    public var canUndo: Bool {
        !thisVisit.isEmpty
    }

    /// How many logs this visit made and did not undo.
    public var loggedThisVisit: Int {
        thisVisit.count
    }

    public func log() async {
        let chosen = product
        await oneAtATime {
            do {
                let logbook = try self.app.services.logbook(for: self.accountId)
                let log = try await logbook.log(LogInput(productType: chosen))
                self.thisVisit.append(log.id)
                self.message = nil
            } catch {
                self.message = Phrase(.problemUnexpected)
            }
            self.updateStatus()
        }
    }

    public func undo() async {
        await oneAtATime {
            guard let last = self.thisVisit.last else {
                return
            }
            do {
                try await self.app.services.logbook(for: self.accountId).remove(id: last)
                self.thisVisit.removeLast()
                self.message = nil
            } catch {
                self.message = Phrase(.problemUnexpected)
            }
            self.updateStatus()
        }
    }

    private func updateStatus() {
        status = thisVisit.isEmpty ? nil : Phrase(.offlineLogged, .number(thisVisit.count))
    }

    /// One change of the logbook at a time: an undo must know the log before it.
    private func oneAtATime(_ change: @escaping @MainActor () async -> Void) async {
        let previous = lastChange
        let task = Task { @MainActor in
            await previous?.value
            await change()
        }
        lastChange = task
        await task.value
    }

    /// The key of a product's name.
    static func name(of product: ProductType) -> TextKey {
        switch product {
        case .cigarette: .productCigarette
        case .rolled: .productRolled
        case .cigar: .productCigar
        case .pipe: .productPipe
        case .shisha: .productShisha
        case .vape: .productVape
        case .heatedTobacco: .productHeatedTobacco
        case .other: .productOther
        }
    }
}
