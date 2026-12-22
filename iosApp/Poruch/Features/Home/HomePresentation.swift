import Foundation
import Observation
import Shared

/// Обгортка над спільним `HomePresenter` (та сама згортка, що на Android, не на головному потоці).
/// `@Observable` — щоб `HomeView` перемальовувався зі своїм станом, а не з кожною емісією `AppModel`.
@MainActor @Observable final class HomeScreenModel {
    private(set) var state = HomeScreenState.companion.Empty
    private let presenter: HomePresenter
    private var subscription: Subscription?

    init(app: PoruchApp) {
        presenter = HomePresenter(app: app)
        subscription = presenter.observe { [weak self] state in self?.state = state }
    }

    func selectFeedFilter(_ filter: FeedFilter) { presenter.selectFeedFilter(filter: filter) }
    func selectDay(_ filter: FeedFilter) { presenter.selectDay(filter: filter) }
    func selectPostMood(_ mood: PostMood?) { presenter.selectPostMood(mood: mood) }

    // Без `deinit`: модель живе весь процес, а з неізольованого `deinit` MainActor-класу підписку не закрити.
}

extension HomeScreenState {
    var searchScope: String { searchEverywhere ? Copy.scope_everywhere : Copy.scope_in_city("\(cityName)") }
    var resultIDs: [String] { resultIds }
    /// Лише ті, чиї картки вже приїхали.
    func results(limit: Int) -> [Event] { Array(results.prefix(limit)) }
    func isSaved(_ event: Event) -> Bool { isSaved(id: event.id) }
    func isWaitlisted(_ event: Event) -> Bool { isWaitlisted(id: event.id) }
}

extension PersonalRow: Identifiable {
    public var id: String { event.id }
}

let homeResultsLimit = 12
