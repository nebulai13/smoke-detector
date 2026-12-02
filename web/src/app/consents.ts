import type { components } from '@/api/schema';

// The versions of the three consent texts this build of the app shows (SRS FR-ACC-02, LEG-03). The
// registration sends each consent with the version of its text, and the server refuses any version but
// the one in force (`outdated_version`). The texts themselves are in src/i18n (`consent.*`).
//
// DRAFT: the texts of version `draft-2` were written for the build (step 8, slice 1; `draft-2` made the Art. 9
// text name everything friends see, SRS FR-FRND-03) and have not been reviewed. The owner and a lawyer must
// review them before any release (HLD §6.2 "Open points"). A change of wording needs a new version here, in
// both languages, and on the server; consents.test.ts holds a fingerprint of each text to catch a change
// without one. All three moved to `draft-2` together, so that one release has one set of versions.

export type ConsentVersions = components['schemas']['ConsentVersions'];

export type ConsentKey = keyof ConsentVersions;

export const CONSENT_KEYS: readonly ConsentKey[] = ['age18', 'art9', 'privacy'];

export const CONSENT_TEXT_VERSIONS: ConsentVersions = {
  age18: 'draft-2',
  art9: 'draft-2',
  privacy: 'draft-2',
};

/** Whether the server has the texts of this build in force (compared as opaque text). */
export function versionsInForce(answer: ConsentVersions): boolean {
  return CONSENT_KEYS.every((key) => answer[key] === CONSENT_TEXT_VERSIONS[key]);
}
