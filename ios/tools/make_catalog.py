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

# slice 4: the feed, the progress, the settings, "More", notifications on the device, and the audit's keys.
kinds.update({
    'feed.levelUp': 'tn', 'feed.levelUpMine': 'n', 'feed.badge': 'tt', 'feed.badgeMine': 't',
    'feed.duelWon': 'tt', 'feed.duelWonMine': 't', 'feed.duelWonAnonymous': 't',
    'feed.duelDraw': 'tt', 'feed.duelDrawMine': 't', 'feed.duelDrawAnonymous': 't',
    'feed.milestone': 'tt', 'feed.milestoneMine': 't',
    'feed.reacted.cheer': 't', 'feed.reacted.strong': 't', 'feed.reacted.keep_going': 't', 'feed.earned': 'n',
    'progressScreen.earnedCount': 'nn', 'progressScreen.earnedOn': 't', 'progressScreen.newBadge': 't',
    'progressScreen.since': 'tt', 'progressScreen.due': 't',
    'settings.profile.avatarNumber': 'n', 'settings.profile.useDeviceZone': 't',
    'settings.data.limit': 'n', 'settings.delete.tooMany': 'n',
    'settings.plan.baseline': 't', 'settings.plan.limit': 'n', 'settings.plan.pending': 't',
    'friends.linkQuestionText': 't',
})
plural |= {'settings.data.limit', 'settings.delete.tooMany'}
app_only.update({
    # the audit of the dashboard round: "Done" above the number pad, and logs that were lost (A5)
    'common.done': (
        'Done',
        'Fertig'),
    'dashboard.logsLost': (
        'Logs that waited on this device could not be read and are lost. What the server has counted is safe.',
        'Einträge, die auf diesem Gerät gewartet haben, konnten nicht gelesen werden und sind verloren. Was der Server gezählt hat, ist sicher.'),
    # the audit of slice 3 (I3): a friend request from a link is asked first
    'friends.linkQuestion': (
        'Send a friend request with this invite code?',
        'Mit diesem Einladungscode eine Freundschaftsanfrage senden?'),
    'friends.linkQuestionText': (
        'Code: %@. Send it only if the link came from somebody you know.',
        'Code: %@. Sende sie nur, wenn der Link von jemandem kommt, den du kennst.'),
    'friends.linkKeep': (
        'Do not send',
        'Nicht senden'),
    # notifications on this device (the web's `settings.push.*` speak of a browser)
    'settings.device.title': (
        'Notifications on this device',
        'Mitteilungen auf diesem Gerät'),
    'settings.device.on': (
        'This device shows notifications of the app.',
        'Dieses Gerät zeigt Mitteilungen der App.'),
    'settings.device.off': (
        'This device shows no notifications of the app.',
        'Dieses Gerät zeigt keine Mitteilungen der App.'),
    'settings.device.turnOn': (
        'Turn on notifications on this device',
        'Mitteilungen auf diesem Gerät einschalten'),
    'settings.device.turnOff': (
        'Turn off notifications on this device',
        'Mitteilungen auf diesem Gerät ausschalten'),
    'settings.device.denied': (
        'Notifications of Smoke Detector are not allowed on this device. You can change that in the Settings app, under Notifications.',
        'Mitteilungen von Smoke Detector sind auf diesem Gerät nicht erlaubt. Das kannst du in der App „Einstellungen“ unter „Mitteilungen“ ändern.'),
    'settings.device.notRegistered': (
        'The server could not be told that this device shows notifications, so they may not arrive. The app tries again at the next start.',
        'Dem Server konnte nicht gesagt werden, dass dieses Gerät Mitteilungen zeigt, darum kommen sie vielleicht nicht an. Die App versucht es beim nächsten Start noch einmal.'),
    # the export goes to the share sheet, not to a download
    'settings.data.ready': (
        'Your data is ready as a file. Choose where to keep it.',
        'Deine Daten sind als Datei bereit. Wähle, wo du sie aufbewahren willst.'),
    'settings.delete.noAnswerApp': (
        'No answer from the server. Your account may or may not be deleted. Open the app again later to find out.',
        'Keine Antwort vom Server. Dein Konto ist vielleicht gelöscht, vielleicht nicht. Öffne die App später noch einmal, um es herauszufinden.'),
    # Your plan: the web's words of the branch `dev/web-leftovers` (web/src/i18n/en.ts, de.ts there), not on this
    # branch's web yet. When that branch is merged, take these off `slice4AppOnly` and out of this table.
    'settings.plan.title': (
        'Your plan',
        'Dein Plan'),
    'settings.plan.baseline': (
        'Your baseline now: %@ a day. It follows what you log, week by week.',
        'Deine Basis jetzt: %@ am Tag. Sie folgt dem, was du einträgst, Woche für Woche.'),
    'settings.plan.limit': (
        'Your limit today: %lld.',
        'Dein Limit heute: %lld.'),
    'settings.plan.pending': (
        'Your change counts from %@. Until then your limit follows the plan as it was.',
        'Deine Änderung gilt ab %@. Bis dahin richtet sich dein Limit nach dem Plan, wie er war.'),
    'settings.plan.save': (
        'Save the plan',
        'Plan speichern'),
    'settings.plan.saved': (
        'Plan saved. Nothing you reached is reset.',
        'Plan gespeichert. Nichts von dem, was du erreicht hast, wird zurückgesetzt.'),
    'settings.plan.unchanged': (
        'Nothing was changed.',
        'Es wurde nichts geändert.'),
})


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
