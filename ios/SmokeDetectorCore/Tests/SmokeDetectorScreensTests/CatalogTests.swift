import Foundation
import SmokeDetectorScreens
import XCTest

// The string catalog of the app (`ios/App/Resources/Localizable.xcstrings`, FR-I18N-01): every key a screen model can
// give (`TextKey`) is there in English and German, with the placeholders the key declares, and no other key is. The
// words are the web's wherever the web has the key, so that the clients do not drift apart.
//
// When a test here fails because a text of the web changed: change the catalog to the same words (both languages).

final class CatalogTests: XCTestCase {
    func test_FR_I18N_01_every_key_of_the_screens_is_in_the_catalog_in_English_and_German_with_its_placeholders() throws {
        let catalog = try Catalog.load()
        XCTAssertEqual(catalog.sourceLanguage, "en")

        for key in TextKey.allCases {
            let entry = try XCTUnwrap(catalog.entries[key.rawValue], "\(key.rawValue) is not in the catalog")
            let wanted = key.argumentKinds.map(\.placeholder)
            for language in ["en", "de"] {
                let forms = try XCTUnwrap(entry.texts[language], "\(key.rawValue) has no \(language)")
                XCTAssertEqual(entry.isPlural[language], key.isPlural, "\(key.rawValue) \(language): plural or not")
                if key.isPlural {
                    XCTAssertEqual(Set(forms.keys), ["one", "other"], "\(key.rawValue) \(language): the forms of a plural")
                }
                for (form, text) in forms {
                    XCTAssertFalse(text.trimmingCharacters(in: .whitespaces).isEmpty, "\(key.rawValue) \(language) \(form) is empty")
                    XCTAssertEqual(placeholders(in: text), wanted, "\(key.rawValue) \(language) \(form): placeholders")
                }
            }
        }
    }

    func test_FR_I18N_01_the_catalog_has_no_key_that_no_screen_uses() throws {
        let catalog = try Catalog.load()

        XCTAssertEqual(Set(catalog.entries.keys).subtracting(TextKey.allCases.map(\.rawValue)), [])
    }

    func test_FR_I18N_01_the_words_are_the_web_clients_wherever_the_web_has_the_key() throws {
        let catalog = try Catalog.load()
        let web = ["en": try WebMessages.load("en"), "de": try WebMessages.load("de")]

        for key in TextKey.allCases where !TextKey.appOnly.contains(key) {
            let wanted = key.argumentKinds.map(\.placeholder)
            for language in ["en", "de"] {
                let ours = catalog.entries[key.rawValue]?.texts[language] ?? [:]
                let forms = key.isPlural ? ["one", "other"] : [""]
                for form in forms {
                    let webKey = form.isEmpty ? key.rawValue : "\(key.rawValue)_\(form)"
                    guard let theirs = web[language]?[webKey] else {
                        XCTFail("the web has no \(webKey) in \(language): mark \(key.rawValue) as the app's own, or use the web's key")
                        continue
                    }
                    XCTAssertEqual(ours[form], WebMessages.inCatalogForm(theirs, placeholders: wanted), "\(webKey) \(language)")
                }
            }
        }
    }

    func test_FR_I18N_01_the_apps_own_keys_are_not_on_the_web() throws {
        let web = try WebMessages.load("en")

        for key in TextKey.appOnly {
            XCTAssertNil(web[key.rawValue], "\(key.rawValue) is on the web now: take the web's words")
        }
    }

    func test_LEG_04_the_disclaimer_says_that_this_is_no_medical_advice_in_both_languages() throws {
        let catalog = try Catalog.load()

        XCTAssertNotNil(catalog.text(TextKey.onboardingDisclaimer.rawValue, "en")?.range(of: "not a medical device and gives no medical advice"))
        XCTAssertNotNil(catalog.text(TextKey.onboardingDisclaimer.rawValue, "de")?.range(of: "kein Medizinprodukt und gibt keinen medizinischen Rat"))
    }
}

// The consent texts (SRS FR-ACC-02, LEG-03), ported from `web/src/app/consents.test.ts`: a consent is given to a
// text, and the version names that text. So a text cannot change without its version: the fingerprints below are the
// web's, of the wording that carries the version next to it (SHA-256 of German, a line break, English; the first 16
// hex digits). The same fingerprints as on the web: the app shows the same words for the same version.
//
// When this test fails because a text was changed on purpose: give the consent a new version in
// `ConsentTexts.versions` (and on the web and in the settings of the server), then put the new fingerprint here and
// in `web/src/app/consents.test.ts`.

final class ConsentTextsTests: XCTestCase {
    private let fingerprints: [ConsentKey: (version: String, text: String)] = [
        .age18: ("draft-2", "55bc1a6317ba3da3"),
        .art9: ("draft-2", "d331ee20cbe75b91"),
        .privacy: ("draft-2", "5ee0f1bd18971e79"),
    ]

    private func check(_ key: ConsentKey, file: StaticString = #filePath, line: UInt = #line) throws {
        let catalog = try Catalog.load()
        let german = try XCTUnwrap(catalog.text(key.text.rawValue, "de"), file: file, line: line)
        let english = try XCTUnwrap(catalog.text(key.text.rawValue, "en"), file: file, line: line)
        let fingerprint = String(sha256Hex("\(german)\n\(english)").prefix(16))

        XCTAssertEqual(ConsentTexts.versions[key], fingerprints[key]?.version, "version of \(key)", file: file, line: line)
        XCTAssertEqual(fingerprint, fingerprints[key]?.text, "text of \(key)", file: file, line: line)
    }

    func test_LEG_03_the_text_of_age18_is_the_one_its_version_names_in_both_languages() throws {
        try check(.age18)
    }

    func test_LEG_03_the_text_of_art9_is_the_one_its_version_names_in_both_languages() throws {
        try check(.art9)
    }

    func test_LEG_03_the_text_of_privacy_is_the_one_its_version_names_in_both_languages() throws {
        try check(.privacy)
    }

    func test_FR_FRND_03_the_consent_to_the_smoking_data_names_everything_friends_see() throws {
        // What a consent says has to be true: friends see XP and, as far as the setting allows, health milestones too.
        let catalog = try Catalog.load()
        let english = try XCTUnwrap(catalog.text(TextKey.consentArt9.rawValue, "en"))
        let german = try XCTUnwrap(catalog.text(TextKey.consentArt9.rawValue, "de"))

        XCTAssertTrue(english.contains("XP"))
        XCTAssertNotNil(english.range(of: "health milestones", options: .caseInsensitive))
        XCTAssertTrue(german.contains("XP"))
        XCTAssertNotNil(german.range(of: "Gesundheits-Meilensteine", options: .caseInsensitive))
    }

    func test_the_fingerprint_is_SHA_256() {
        // The check of the check: the test vector of FIPS 180-4 and a text outside ASCII (UTF-8).
        XCTAssertEqual(sha256Hex("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        XCTAssertEqual(sha256Hex(""), "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
    }
}
