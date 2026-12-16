import SmokeDetectorCore

/// The product an account logged last on this device (FR-LOG-01; web: `web/src/app/products.ts`, `localStorage` key
/// `smoke-detector.last-product.<userId>`): the big "+1" of the dashboard logs it. Per account: the product of one
/// account is never the next one's on the same phone. In the app: `UserDefaults`; in the tests: a fake.
///
/// Who writes it: `DashboardModel`, at every log of a product. Who removes it: `DashboardModel.logOut()` /
/// `logOutAnyway()` (`forget`) before the session ends; the app's `AccountDeviceData` (the same `UserDefaults`) forgets
/// it too, so that a logout from elsewhere (the onboarding) does not leave it behind. The offline start never reads it
/// (it says what somebody smokes, and whoever holds the phone need not be the account's owner).
///
/// Synchronous, like `UserDefaults`. A storage that cannot be read answers `nil`: then the plan's product is used.
public protocol LastProductStore: Sendable {
    func lastProduct(of userId: String) -> ProductType?
    func remember(_ product: ProductType, of userId: String)
    /// Forgetting when there is nothing is no error.
    func forget(userId: String)
}
