// NOT COMPILED: this file was written on Linux, where there is no SwiftUI and no Xcode. It has never been built, and
// its accessibility code (focus, announcements) has never run. The first build on a Mac is its first check.
//
// Starting without a connection (`OfflineStartModel`): log for the account last signed in here, undo a log of this
// visit, try again. Shows nothing stored (no name, no count of the day, no history). Made anew for every visit.
// NFR-09: `status` and `offline.stillOffline` are announced; when "Undo" disappears VoiceOver goes back to the log
// button.

import SmokeDetectorCore
import SmokeDetectorScreens
import SwiftUI

struct OfflineStartView: View {
    @State private var model: OfflineStartModel
    @Environment(\.words) private var words
    @AccessibilityFocusState private var onLogButton: Bool

    init(app: AppModel, accountId: String) {
        _model = State(initialValue: OfflineStartModel(app: app, accountId: accountId))
    }

    var body: some View {
        Form {
            Section {
                Text(words(.offlineAbout))
            }
            Section {
                Picker(words(.offlineProduct), selection: $model.product) {
                    ForEach(model.products, id: \.self) { product in
                        Text(words(product.nameKey)).tag(product)
                    }
                }
                if let logButton = model.logButton {
                    AsyncButton(words(logButton)) {
                        await model.log()
                    }
                    .buttonStyle(.borderedProminent)
                    .accessibilityFocused($onLogButton)
                }
                if let status = model.status {
                    Text(words(status))
                }
                if model.canUndo {
                    AsyncButton(words(.dashboardUndo)) {
                        await model.undo()
                        if !model.canUndo {
                            onLogButton = true
                        }
                    }
                }
                if let message = model.message {
                    Text(words(message))
                }
            }
            Section {
                AsyncButton(words(.commonTryAgain), busy: model.app.retrying) {
                    await model.app.tryAgain()
                }
                if let notice = model.app.offlineNotice {
                    Text(words(notice))
                }
            }
        }
        .navigationTitle(words(.offlineTitle))
        .onChange(of: model.status) { _, status in
            if let status {
                announce(words(status))
            }
        }
        .onChange(of: model.app.offlineNotice) { _, notice in
            if let notice {
                announce(words(notice))
            }
        }
    }
}
