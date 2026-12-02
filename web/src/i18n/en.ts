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
    required: 'Please fill this in.',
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
    resent: 'If a registration is waiting for this address, a new link is on its way.',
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
  // DRAFT (step 8, slice 1): the consent texts must be reviewed by the owner and a lawyer before any
  // release (SRS FR-ACC-02, LEG-03, C-3; HLD §6.2). A change of wording needs a new version in
  // src/app/consents.ts and on the server.
  consent: {
    age18: 'I am 18 or older.',
    art9:
      'I explicitly agree that Smoke Detector processes my smoking data: what I log, my plan and my progress. This is health data (GDPR Art. 9). It is used only to run the app for me. My friends see only results worked out from it (reduction in percent, streaks, level, badges), never single entries, counts or my limits. I can withdraw this consent at any time by deleting my account.',
    privacy: 'I have read the privacy policy and I accept it.',
  },
  inbox: {
    title: 'Look into your inbox',
    sentTo: 'We have sent a mail to {{email}}.',
    validity: 'Open the link in it to confirm your address. The link is valid for 24 hours.',
    spam: 'Nothing there after a few minutes? Have a look in the spam folder, or ask for a new link.',
    resend: 'Send the link again',
    resent: 'A new link is on its way. The older one does not work any more.',
  },
  verify: {
    title: 'Confirm your e-mail address',
    intro: 'One last step: type your password to show that it is really you.',
    passwordHint: 'The one you chose when you signed up.',
    submit: 'Confirm and log in',
    wrongPassword: 'This is not the password you chose when you signed up.',
    expired: 'This link does not work any more. A link works once and for 24 hours, and only the newest one.',
    signUpAgain: 'Sign up again',
  },
  forgot: {
    title: 'Reset your password',
    intro: 'Tell us your e-mail address and we will send you a link to set a new password.',
    submit: 'Send the link',
    sent: 'If this address has an account, a link to set a new password is on its way. It is valid for one hour.',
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
  dex: {
    placeholder: 'Dex, the friendly smoke detector',
  },
};

/** The shape every language has: the same keys, each a text. */
type Texts<T> = { [K in keyof T]: T[K] extends string ? string : Texts<T[K]> };

export type Messages = Texts<typeof en>;
