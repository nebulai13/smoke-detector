import type { Messages } from './en';

// Die deutschen Wörter der App (FR-I18N-01). Ton: docs/BRAND.md (du, locker, warm, nie belehrend).

export const de: Messages = {
  app: {
    name: 'Smoke Detector',
  },
  common: {
    loading: 'Lädt…',
    tryAgain: 'Nochmal versuchen',
    email: 'E-Mail-Adresse',
    password: 'Passwort',
    passwordHint: 'Mindestens 10 Zeichen.',
    passwordTooShort: 'Zu kurz: Ein Passwort braucht mindestens 10 Zeichen.',
    passwordTooLong: 'Zu lang: Ein Passwort darf höchstens 200 Zeichen haben.',
    linkIncomplete: 'Dieser Link ist nicht vollständig. Öffne ihn nochmal aus der Mail oder kopier den ganzen Link.',
  },
  problem: {
    invalidCredentials: 'E-Mail-Adresse oder Passwort stimmen nicht.',
    rateLimited_one: 'Zu viele Versuche. Versuch es in {{count}} Minute nochmal.',
    rateLimited_other: 'Zu viele Versuche. Versuch es in {{count}} Minuten nochmal.',
    rateLimitedLater: 'Zu viele Versuche. Versuch es etwas später nochmal.',
    noConnection: 'Keine Verbindung zum Server. Prüf dein Internet und versuch es nochmal.',
    server: 'Bei uns ist etwas schiefgegangen. Versuch es gleich nochmal.',
    unexpected: 'Das hat nicht geklappt. Versuch es bitte nochmal.',
    checkFields: 'Schau dir bitte die markierten Felder an.',
  },
  field: {
    email: {
      required: 'Bitte gib deine E-Mail-Adresse ein.',
      invalid_format: 'Das ist keine E-Mail-Adresse.',
      too_long: 'Diese E-Mail-Adresse ist zu lang.',
    },
    displayName: {
      required: 'Bitte sag deinen Freunden, wie du heißt.',
      too_short: 'Dein Name braucht mindestens 2 sichtbare Zeichen.',
      too_long: 'Dein Name darf höchstens 30 Zeichen haben.',
      invalid_format: 'Dein Name hat Zeichen, die sich nicht anzeigen lassen. Nimm Buchstaben, Ziffern, Satzzeichen oder Emoji.',
    },
    password: {
      required: 'Bitte gib ein Passwort ein.',
      too_short: 'Zu kurz: Ein Passwort braucht mindestens 10 Zeichen.',
      too_long: 'Zu lang: Ein Passwort darf höchstens 200 Zeichen haben.',
      invalid_format: 'Dieses Passwort hat Zeichen, die nicht gehen.',
    },
    other: 'Das passt noch nicht.',
  },
  start: {
    failedTitle: 'Smoke Detector kann nicht starten',
  },
  home: {
    soon: 'Dein Dashboard ist unterwegs. Dex räumt noch auf.',
    logOut: 'Abmelden',
  },
  notFound: {
    title: 'Seite nicht gefunden',
    text: 'Unter dieser Adresse gibt es nichts. Vielleicht hat der Link einen Tippfehler.',
    back: 'Zum Start',
  },
  login: {
    title: 'Anmelden',
    intro: 'Schön, dass du da bist!',
    submit: 'Anmelden',
    forgot: 'Passwort vergessen?',
    newHere: 'Neu hier?',
    register: 'Konto anlegen',
    resend: 'Bestätigungslink nochmal schicken',
    resent: 'Falls für diese Adresse eine Registrierung wartet, ist ein neuer Link unterwegs. Das kann ein, zwei Minuten dauern.',
    lockedForEverybody: 'Zu viele Versuche. Versuch es in {{minutes}} Minuten nochmal oder leg ein neues Passwort fest.',
    setNewPassword: 'Neues Passwort festlegen',
  },
  register: {
    title: 'Konto anlegen',
    intro: 'Weniger rauchen, gemeinsam mit deinen Freunden. Dauert eine Minute.',
    displayName: 'Dein Name für Freunde',
    displayNameHint: 'Deine Freunde sehen ihn. 2 bis 30 Zeichen.',
    consentsTitle: 'Bevor es losgeht',
    consentMissing: 'Ohne das geht die App nicht.',
    privacyPending: 'Die Datenschutzerklärung wird hier verlinkt, bevor die App für alle öffnet.',
    submit: 'Konto anlegen',
    haveAccount: 'Ich habe schon ein Konto',
    outdated: 'Diese Seite ist nicht mehr aktuell. Lade sie neu, um dich zu registrieren.',
    reload: 'Seite neu laden',
  },
  // ENTWURF (Version draft-2): Die Einwilligungstexte müssen vor jeder Veröffentlichung vom Owner und
  // von einer Anwältin oder einem Anwalt geprüft werden (SRS FR-ACC-02, LEG-03, C-3; HLD §6.2).
  consent: {
    age18: 'Ich bin mindestens 18 Jahre alt.',
    art9:
      'Ich willige ausdrücklich ein, dass Smoke Detector meine Rauchdaten verarbeitet: meine Einträge, meinen Plan und meine Fortschritte. Das sind Gesundheitsdaten (Art. 9 DSGVO). Sie werden nur genutzt, um die App für mich zu betreiben. Meine Freunde sehen nur Ergebnisse, die daraus berechnet sind (Reduktion in Prozent, Serien, Level, XP, Abzeichen und, soweit meine eigene Einstellung es erlaubt, Gesundheits-Meilensteine), nie einzelne Einträge, Anzahlen, meine Limits oder meinen Normalwert. Ich kann diese Einwilligung jederzeit widerrufen, indem ich mein Konto lösche.',
    privacy: 'Ich habe die Datenschutzerklärung gelesen und akzeptiere sie.',
  },
  mail: {
    nothingArrived: 'Nichts angekommen?',
    spam: 'Schau im Spam-Ordner nach. Eine Mail kann auch ein paar Minuten brauchen.',
    newLinkCost:
      'Du kannst einen neuen Link anfordern, aber jeder neue Link legt den früheren still, und pro Stunde gehen nur wenige Mails raus. Kommt auch der neue nicht an, versuch es später nochmal.',
  },
  inbox: {
    title: 'Schau in dein Postfach',
    sentTo: 'Eine Mail an {{email}} ist unterwegs. Das kann ein, zwei Minuten dauern.',
    validity: 'Öffne den Link darin, um deine Adresse zu bestätigen. Der Link gilt 24 Stunden.',
    password: 'Die Seite, die er öffnet, fragt nach dem Passwort, das du gerade gewählt hast.',
    resend: 'Link nochmal schicken',
    resent: 'Ein neuer Link ist unterwegs. Das kann ein, zwei Minuten dauern. Der frühere funktioniert nicht mehr.',
  },
  verify: {
    title: 'Bestätige deine E-Mail-Adresse',
    intro: 'Ein letzter Schritt: Gib dein Passwort ein, damit wir wissen, dass du es bist.',
    passwordHint: 'Das Passwort, das du bei der Registrierung gewählt hast.',
    submit: 'Bestätigen und anmelden',
    wrongPassword: 'Das ist nicht das Passwort, das du bei der Registrierung gewählt hast.',
    replaced: 'Vergessen, oder wurde die Adresse seitdem nochmal registriert? Dann hilft nur eine neue Registrierung.',
    expired: 'Dieser Link funktioniert nicht mehr. Ein Link gilt einmal und 24 Stunden lang, und nur der neueste.',
    used: 'Vielleicht wurde er schon benutzt, durch einen zweiten Klick: Dann ist deine Adresse bestätigt, und du kannst dich anmelden. Wenn nicht, fordere einen neuen Link an.',
    toLogin: 'Zur Anmeldung',
    signUpAgain: 'Nochmal registrieren',
  },
  forgot: {
    title: 'Passwort zurücksetzen',
    intro: 'Gib deine E-Mail-Adresse ein, und wir schicken dir einen Link für ein neues Passwort.',
    submit: 'Link schicken',
    sent: 'Falls diese Adresse ein Konto hat, ist eine Mail mit einem Link für ein neues Passwort unterwegs. Das kann ein, zwei Minuten dauern. Der Link gilt eine Stunde.',
    notConfirmed: 'Deine Adresse ist noch nicht bestätigt? Dann kommt keine Mail für ein neues Passwort: Fordere stattdessen den Bestätigungslink an.',
    askAgain: 'Nochmal anfordern',
    backToLogin: 'Zurück zur Anmeldung',
  },
  reset: {
    title: 'Neues Passwort festlegen',
    password: 'Neues Passwort',
    submit: 'Neues Passwort speichern',
    done: 'Dein neues Passwort gilt. Du bist auf allen Geräten abgemeldet.',
    toLogin: 'Zur Anmeldung',
    expired: 'Dieser Link funktioniert nicht mehr. Ein Link gilt einmal und eine Stunde lang.',
    askAgain: 'Neuen Link anfordern',
  },
};
