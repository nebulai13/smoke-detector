"""Writes the string catalog of the iOS app (ios/App/Resources/Localizable.xcstrings) from the web's words.

    python3 ios/tools/make_catalog.py . > ios/App/Resources/Localizable.xcstrings

The keys are the raw values of `TextKey` (ios/SmokeDetectorCore/Sources/SmokeDetectorScreens/Phrase.swift). The words
are the web's (web/src/i18n/en.ts, de.ts): a web placeholder `{{…}}` becomes the placeholder of the argument at its
position (`%lld` for a number, `%@` for text), as `TextKey.argumentKinds` declares it. A plural key takes the web's
`_one` and `_other` forms. The app's own keys (`TextKey.appOnly`) have their words here. `CatalogTests` checks the
result; when it fails after a change of `TextKey`, add the key's placeholders below and run this again.
"""
import json
import re
import sys

repo = sys.argv[1] if len(sys.argv) > 1 else '.'


def parse(path):
    out, stack, pending = {}, [], None
    for raw in open(path, encoding='utf-8'):
        line = raw.strip()
        if not line or line.startswith('//'):
            continue
        if pending is not None:
            m = re.match(r"^'(.*)',$", line)
            assert m, line
            out['.'.join(stack + [pending])] = m.group(1).replace("\\'", "'")
            pending = None
            continue
        m = re.match(r"^([A-Za-z0-9_]+): \{$", line)
        if m:
            stack.append(m.group(1))
            continue
        if re.match(r"^\},?;?$", line):
            if stack:
                stack.pop()
            continue
        m = re.match(r"^([A-Za-z0-9_]+): '(.*)',$", line)
        if m:
            out['.'.join(stack + [m.group(1)])] = m.group(2).replace("\\'", "'")
            continue
        m = re.match(r"^([A-Za-z0-9_]+):$", line)
        if m:
            pending = m.group(1)
            continue
    return out


en = parse(f'{repo}/web/src/i18n/en.ts')
de = parse(f'{repo}/web/src/i18n/de.ts')

src = open(f'{repo}/ios/SmokeDetectorCore/Sources/SmokeDetectorScreens/Phrase.swift', encoding='utf-8').read()
keys = re.findall(r'case \w+ = "([^"]+)"', src)

# The placeholders of each key in order (`TextKey.argumentKinds`): n = %lld, t = %@.
kinds = {
    # slice 1
    'problem.rateLimited': 'n', 'offline.logged': 'n', 'login.lockedForEverybody': 'n',
    'dashboard.log': 't', 'inbox.sentTo': 't',
    # slice 2: the dashboard
    'dashboard.count': 'nn', 'dashboard.left': 'n', 'dashboard.waiting': 'n',
    'dashboard.openYesterday': 'nn', 'dashboard.openDay': 'tnn', 'dashboard.checkInDay': 't',
    'dashboard.streakEndedOn': 't', 'dashboard.nudgedBy': 't',
    'event.under_limit_day': 'n', 'event.streak_extended': 'n', 'event.streak_milestone': 'n', 'event.level_up': 'n',
    'progress.days': 'n', 'progress.toNextLevelValue': 'nn', 'logout.lost': 'n',
    # slice 3: friends, duels, leagues
    'friends.level': 'n', 'friends.xp': 'n', 'friends.checkInStreak': 'n', 'friends.underLimitStreak': 'n',
    'friends.badges': 'n',
    'friends.badgesOf': 't', 'friends.milestonesOf': 't', 'friends.removeName': 't', 'friends.blockName': 't',
    'friends.incoming': 't', 'friends.acceptName': 't', 'friends.declineName': 't', 'friends.outgoing': 't',
    'friends.withdrawName': 't', 'friends.requestSent': 'tt', 'friends.nowFriends': 't', 'friends.declined': 't',
    'friends.withdrawn': 't', 'friends.removeQuestion': 't', 'friends.removeText': 't', 'friends.removeKeep': 't',
    'friends.removed': 't', 'friends.blockQuestion': 't', 'friends.blockText': 'tt', 'friends.blocked': 't',
    'friends.unblockName': 't', 'friends.unblocked': 't', 'friends.nudgeName': 't', 'friends.nudged': 'tt',
    'friends.alreadyNudged': 't', 'friends.problem.friendGone': 't', 'friends.problem.blockGone': 't',
    'duels.incoming': 'tt', 'duels.answerUntil': 't', 'duels.acceptName': 't', 'duels.declineName': 't',
    'duels.accepted': 'tt', 'duels.acceptedNoDate': 't', 'duels.declined': 't', 'duels.outgoing': 't',
    'duels.withdrawName': 't', 'duels.withdrawn': 't', 'duels.against': 't', 'duels.dates': 'ttt',
    'duels.percentYouLess': 'n', 'duels.percentYouMore': 'n', 'duels.percentTheyLess': 'tn', 'duels.percentTheyMore': 'tn',
    'duels.counted': 'tn', 'duels.behind': 't', 'duels.showDaysName': 't', 'duels.daysTable': 't',
    'duels.won': 't', 'duels.lost': 't', 'duels.draw': 't', 'duels.xp': 'n', 'duels.declinedByThem': 't',
    'duels.expiredMine': 't', 'duels.expiredTheirs': 't', 'duels.challenged': 't',
    'leagues.dates': 'tt', 'leagues.rank': 'n', 'leagues.percentLess': 'n', 'leagues.percentMore': 'n',
    'leagues.smokeFree': 'n', 'leagues.checkIns': 'n', 'leagues.counted': 'n',
    'leagues.award': 'tnn', 'leagues.awardNoXp': 'tn', 'leagues.xp': 'n',
}
plural = {
    'problem.rateLimited', 'offline.logged',
    'dashboard.left', 'dashboard.waiting', 'event.under_limit_day', 'event.streak_extended', 'event.streak_milestone',
    'progress.days', 'logout.lost',
    # slice 3
    'friends.checkInStreak', 'friends.underLimitStreak', 'friends.badges', 'duels.counted',
    'leagues.smokeFree', 'leagues.checkIns', 'leagues.counted',
}
app_only = {
    'onboarding.disclaimer': (
        'Smoke Detector helps you smoke less. It is not a medical device and gives no medical advice. If you want help with quitting, ask a doctor or a quit line.',
        'Smoke Detector hilft dir, weniger zu rauchen. Es ist kein Medizinprodukt und gibt keinen medizinischen Rat. Wenn du Hilfe beim Aufhören willst, frag eine Ärztin, einen Arzt oder eine Rauchfrei-Beratung.'),
    'register.outdatedApp': (
        'This version of the app is out of date. Update it in the App Store to register.',
        'Diese Version der App ist nicht mehr aktuell. Aktualisiere sie im App Store, um dich zu registrieren.'),
    'inbox.thenLogIn': (
        'The link opens in your browser. Then come back here and log in.',
        'Der Link öffnet sich im Browser. Komm danach hierher zurück und melde dich an.'),
    'forgot.linkOpensWeb': (
        'The link opens in your browser. Set the new password there, then come back here and log in.',
        'Der Link öffnet sich im Browser. Leg dort das neue Passwort fest, komm dann hierher zurück und melde dich an.'),
    # slice 2
    'dashboard.notKept': (
        'This device could not keep your log, so it is not counted. Is its storage full?',
        'Dieses Gerät konnte deinen Eintrag nicht speichern, deshalb ist er nicht gezählt. Ist sein Speicher voll?'),
    'dashboard.streakEndedOn': (
        '%@ is not checked in yet, and that ended your check-in streak. Check it in while it is open, and the streak goes on.',
        'Für den %@ fehlt noch der Check-in, und das hat deine Check-in-Serie beendet. Hol ihn nach, solange der Tag offen ist, dann läuft die Serie weiter.'),
    # slice 3: the share sheet in place of the web's clipboard
    'friends.share': (
        'Share the link',
        'Link teilen'),
}


def convert(key, value):
    wanted = iter(kinds.get(key, ''))

    def placeholder(_match):
        kind = next(wanted, None)
        assert kind is not None, f'{key}: more placeholders on the web than declared'
        return '%lld' if kind == 'n' else '%@'

    result = re.sub(r'\{\{[^}]+\}\}', placeholder, value)
    assert next(wanted, None) is None, f'{key}: fewer placeholders on the web than declared'
    return result


# slice 3: the sentences with a percentage are the web's words with the percent sign escaped (`%%`), which a format
# string needs; under keys of the app's own (`TextKey.percentKeysOfTheWeb`).
percent_keys = {
    'duels.percentYouLess': 'duels.youLess', 'duels.percentYouMore': 'duels.youMore',
    'duels.percentTheyLess': 'duels.theyLess', 'duels.percentTheyMore': 'duels.theyMore',
    'leagues.percentLess': 'leagues.less', 'leagues.percentMore': 'leagues.more',
}
for app_key, web_key in percent_keys.items():
    app_only[app_key] = tuple(convert(app_key, table[web_key].replace('%', '%%')) for table in (en, de))


def unit(value):
    return {'stringUnit': {'state': 'translated', 'value': value}}


strings = {}
for key in keys:
    locs = {}
    for lang, table, idx in (('en', en, 0), ('de', de, 1)):
        if key in app_only:
            locs[lang] = unit(app_only[key][idx])
        elif key in plural:
            locs[lang] = {'variations': {'plural': {
                'one': unit(convert(key, table[key + '_one'])),
                'other': unit(convert(key, table[key + '_other'])),
            }}}
        else:
            locs[lang] = unit(convert(key, table[key]))
    strings[key] = {'extractionState': 'manual', 'localizations': locs}
    if key in app_only:
        strings[key]['comment'] = ('The web\'s words with the percent sign escaped.' if key in percent_keys
                                   else 'The app\'s own words (not on the web).')
catalog = {'sourceLanguage': 'en', 'strings': dict(sorted(strings.items())), 'version': '1.0'}
print(json.dumps(catalog, ensure_ascii=False, indent=2))
print(len(keys), 'keys', file=sys.stderr)
