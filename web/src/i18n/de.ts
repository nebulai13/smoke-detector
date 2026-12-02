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
    required: 'Bitte füll das aus.',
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
    resent: 'Falls für diese Adresse eine Anmeldung wartet, ist ein neuer Link unterwegs.',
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
  // ENTWURF (Schritt 8, Teil 1): Die Einwilligungstexte müssen vor jeder Veröffentlichung vom Owner und
  // von einer Anwältin oder einem Anwalt geprüft werden (SRS FR-ACC-02, LEG-03, C-3; HLD §6.2).
  consent: {
    age18: 'Ich bin mindestens 18 Jahre alt.',
    art9:
      'Ich willige ausdrücklich ein, dass Smoke Detector meine Rauchdaten verarbeitet: meine Einträge, meinen Plan und meine Fortschritte. Das sind Gesundheitsdaten (Art. 9 DSGVO). Sie werden nur genutzt, um die App für mich zu betreiben. Meine Freunde sehen nur Ergebnisse, die daraus berechnet sind (Reduktion in Prozent, Serien, Level, Abzeichen), nie einzelne Einträge, Anzahlen oder meine Limits. Ich kann diese Einwilligung jederzeit widerrufen, indem ich mein Konto lösche.',
    privacy: 'Ich habe die Datenschutzerklärung gelesen und akzeptiere sie.',
  },
  inbox: {
    title: 'Schau in dein Postfach',
    sentTo: 'Wir haben eine Mail an {{email}} geschickt.',
    validity: 'Öffne den Link darin, um deine Adresse zu bestätigen. Der Link gilt 24 Stunden.',
    spam: 'Nach ein paar Minuten noch nichts da? Schau im Spam-Ordner nach oder hol dir einen neuen Link.',
    resend: 'Link nochmal schicken',
    resent: 'Ein neuer Link ist unterwegs. Der ältere funktioniert nicht mehr.',
  },
  verify: {
    title: 'Bestätige deine E-Mail-Adresse',
    intro: 'Ein letzter Schritt: Gib dein Passwort ein, damit wir wissen, dass du es bist.',
    passwordHint: 'Das, das du bei der Registrierung gewählt hast.',
    submit: 'Bestätigen und anmelden',
    wrongPassword: 'Das ist nicht das Passwort, das du bei der Registrierung gewählt hast.',
    expired: 'Dieser Link funktioniert nicht mehr. Ein Link gilt einmal und 24 Stunden lang, und nur der neueste.',
    signUpAgain: 'Nochmal registrieren',
  },
  forgot: {
    title: 'Passwort zurücksetzen',
    intro: 'Gib deine E-Mail-Adresse ein, und wir schicken dir einen Link für ein neues Passwort.',
    submit: 'Link schicken',
    sent: 'Falls diese Adresse ein Konto hat, ist ein Link für ein neues Passwort unterwegs. Er gilt eine Stunde.',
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
  dex: {
    placeholder: 'Dex, der freundliche Rauchmelder',
  },
};
