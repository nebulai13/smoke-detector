// The English words of the app (FR-I18N-01). `de.ts` has the same keys: the type `Messages` makes the
// compiler say when one of them is missing. Voice: docs/BRAND.md (casual, warm, never preachy).

export const en = {
  app: {
    name: 'Smoke Detector',
  },
  common: {
    loading: 'Loading…',
    tryAgain: 'Try again',
    email: 'E-mail address',
    password: 'Password',
    passwordHint: 'At least 10 characters.',
    passwordTooShort: 'Too short: a password must have at least 10 characters.',
    passwordTooLong: 'Too long: a password can have at most 200 characters.',
    linkIncomplete: 'This link is not complete. Open it again from the mail, or copy the whole link.',
  },
  problem: {
    invalidCredentials: 'The e-mail address or the password is not right.',
    rateLimited_one: 'Too many attempts. Try again in {{count}} minute.',
    rateLimited_other: 'Too many attempts. Try again in {{count}} minutes.',
    rateLimitedLater: 'Too many attempts. Try again a little later.',
    noConnection: 'No connection to the server. Check your internet and try again.',
    server: 'Something went wrong on our side. Please try again in a moment.',
    unexpected: 'That did not work. Please try again.',
    checkFields: 'Please look at the marked fields.',
  },
  field: {
    email: {
      required: 'Please fill in your e-mail address.',
      invalid_format: 'This is not an e-mail address.',
      too_long: 'This e-mail address is too long.',
    },
    displayName: {
      required: 'Please tell your friends your name.',
      too_short: 'Your name needs at least 2 visible characters.',
      too_long: 'Your name can have at most 30 characters.',
      invalid_format: 'Your name has characters that cannot be shown. Use letters, digits, punctuation or emoji.',
    },
    password: {
      required: 'Please fill in a password.',
      too_short: 'Too short: a password must have at least 10 characters.',
      too_long: 'Too long: a password can have at most 200 characters.',
      invalid_format: 'This password has characters that cannot be used.',
    },
    other: 'This is not right yet.',
  },
  start: {
    failedTitle: 'Smoke Detector cannot start',
  },
  home: {
    soon: 'Your dashboard is on its way. Dex is still tidying up.',
    logOut: 'Log out',
  },
  notFound: {
    title: 'Page not found',
    text: 'There is nothing at this address. Maybe the link has a typo.',
    back: 'To the start',
  },
  login: {
    title: 'Log in',
    intro: 'Good to see you!',
    submit: 'Log in',
    forgot: 'Forgot your password?',
    newHere: 'New here?',
    register: 'Create an account',
    resend: 'Send the confirmation link again',
    resent: 'If a registration is waiting for this address, a new link is on its way. It can take a minute or two.',
    // More than a quarter of an hour: the address was guessed at from many places, and is locked for everybody.
    lockedForEverybody: 'Too many attempts. Try again in {{minutes}} minutes, or set a new password.',
    setNewPassword: 'Set a new password',
  },
  register: {
    title: 'Create an account',
    intro: 'Smoke less, together with your friends. It takes a minute.',
    displayName: 'Your name for friends',
    displayNameHint: 'Your friends see it. 2 to 30 characters.',
    consentsTitle: 'Before you start',
    consentMissing: 'Without this the app cannot be used.',
    privacyPending: 'The privacy policy will be linked here before the app opens to everyone.',
    submit: 'Create my account',
    haveAccount: 'I already have an account',
    outdated: 'This page is out of date. Load it again to register.',
    reload: 'Load the page again',
  },
  // DRAFT (version draft-2): the consent texts must be reviewed by the owner and a lawyer before any
  // release (SRS FR-ACC-02, LEG-03, C-3; HLD §6.2). A change of wording needs a new version in
  // src/app/consents.ts and on the server (src/app/consents.test.ts holds a fingerprint of each text).
  consent: {
    age18: 'I am 18 or older.',
    art9:
      'I explicitly agree that Smoke Detector processes my smoking data: what I log, my plan and my progress. This is health data (GDPR Art. 9). It is used only to run the app for me. My friends see only results worked out from it (reduction in percent, streaks, level, XP, badges and, as far as my own setting allows, health milestones), never single entries, counts, my limits or my baseline. I can withdraw this consent at any time by deleting my account.',
    privacy: 'I have read the privacy policy and I accept it.',
  },
  // A mail is queued, never "sent": it goes out a minute or two later, and the answer never says whether there is
  // one (the contract's note "Mails take a minute or two").
  mail: {
    nothingArrived: 'Nothing arrived?',
    spam: 'Have a look in the spam folder. A mail can also take a few minutes.',
    newLinkCost:
      'You can ask for a new link, but every new link makes the earlier one stop working, and only a few mails can be sent per hour. If the new one does not arrive either, try again later.',
  },
  inbox: {
    title: 'Look into your inbox',
    sentTo: 'A mail to {{email}} is on its way. It can take a minute or two.',
    validity: 'Open the link in it to confirm your address. The link is valid for 24 hours.',
    password: 'The page it opens asks for the password you just chose.',
    resend: 'Send the link again',
    resent: 'A new link is on its way. It can take a minute or two. The earlier one does not work any more.',
  },
  verify: {
    title: 'Confirm your e-mail address',
    intro: 'One last step: type your password to show that it is really you.',
    passwordHint: 'The one you chose when you signed up.',
    submit: 'Confirm and log in',
    wrongPassword: 'This is not the password you chose when you signed up.',
    replaced: 'Forgot it, or was this address signed up again since then? Then only a new sign-up helps.',
    expired: 'This link does not work any more. A link works once and for 24 hours, and only the newest one.',
    used: 'Maybe it was used already, by a second click: then your address is confirmed and you can log in. If not, ask for a new link.',
    toLogin: 'To the login',
    signUpAgain: 'Sign up again',
  },
  forgot: {
    title: 'Reset your password',
    intro: 'Tell us your e-mail address and we will send you a link to set a new password.',
    submit: 'Send the link',
    sent: 'If this address has an account, a mail with a link to set a new password is on its way. It can take a minute or two. The link is valid for one hour.',
    // A registration that is not confirmed yet gets no reset mail (the reset must not confirm an account).
    notConfirmed: 'Not confirmed your address yet? Then no mail comes for a new password: ask for the confirmation link instead.',
    askAgain: 'Ask again',
    backToLogin: 'Back to the login',
  },
  reset: {
    title: 'Set a new password',
    password: 'New password',
    submit: 'Set the new password',
    done: 'Your new password is set. You are logged out on every device.',
    toLogin: 'To the login',
    expired: 'This link does not work any more. A link works once and for one hour.',
    askAgain: 'Ask for a new link',
  },
};

/** The shape every language has: the same keys, each a text. */
type Texts<T> = { [K in keyof T]: T[K] extends string ? string : Texts<T[K]> };

export type Messages = Texts<typeof en>;
