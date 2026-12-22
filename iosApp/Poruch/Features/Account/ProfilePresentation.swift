import SwiftUI
import Shared

/// Обгортка над спільним `ProfilePresenter`: корінці, рівень, жанри, штампи й панель організатора рахує ядро.
@MainActor @Observable final class ProfileScreenModel {
    private(set) var state = ProfileScreenState.companion.Empty
    private let presenter: ProfilePresenter
    private var subscription: Subscription?

    init(app: PoruchApp) {
        presenter = ProfilePresenter(app: app)
        // Перший кадр — уже згорнутий стан ядра, а не `Empty`, як у «Моїх подіях».
        state = presenter.state.value as? ProfileScreenState ?? state
        subscription = presenter.observe { [weak self] state in self?.state = state }
    }
    // Без `deinit`: модель живе стільки, скільки `AppModel`.
}

func passLevelName(_ level: PassLevel) -> String {
    switch level {
    case .first: Copy.pass_level_first
    case .regular: Copy.pass_level_regular
    case .soul: Copy.pass_level_soul
    default: Copy.pass_level_legend
    }
}
