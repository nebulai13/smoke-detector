import i18next, { type i18n } from 'i18next';

import { de } from './de';
import { en } from './en';

export type Language = 'de' | 'en';

export const LANGUAGES: readonly Language[] = ['de', 'en'];

declare module 'i18next' {
  interface CustomTypeOptions {
    defaultNS: 'translation';
    resources: { translation: typeof en };
  }
}

/**
 * An i18next instance of its own for one language, ready at once (the texts are part of the bundle, nothing
 * is loaded from anywhere).
 */
export function createI18n(language: Language): i18n {
  const instance = i18next.createInstance();
  void instance.init({
    lng: language,
    fallbackLng: false,
    supportedLngs: LANGUAGES,
    resources: { de: { translation: de }, en: { translation: en } },
    // React escapes what it renders.
    interpolation: { escapeValue: false },
    initAsync: false,
  });

  return instance;
}

/**
 * The language of the browser (`navigator.languages`, in its order): German when a German locale comes before an
 * English one, English otherwise (also when neither is asked for).
 */
export function languageOf(locales: readonly string[]): Language {
  for (const locale of locales) {
    const primary = locale.toLowerCase().split(/[-_]/)[0];
    if (primary === 'de') {
      return 'de';
    }
    if (primary === 'en') {
      return 'en';
    }
  }

  return 'en';
}
