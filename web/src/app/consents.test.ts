import { createHash } from 'node:crypto';
import { describe, expect, it } from 'vitest';

import { CONSENT_KEYS, CONSENT_TEXT_VERSIONS } from '@/app/consents';
import { de } from '@/i18n/de';
import { en } from '@/i18n/en';

// A consent is given to a text, and the version names that text (SRS FR-ACC-02, LEG-03). So a text cannot
// change without its version: the fingerprints below are of the wording that carries the version next to it.
//
// When this test fails because a text was changed on purpose: give the consent a new version in
// src/app/consents.ts (and in the settings of the server), then put the new fingerprint here.

const FINGERPRINTS: Record<string, { version: string; text: string }> = {
  age18: { version: 'draft-2', text: '55bc1a6317ba3da3' },
  art9: { version: 'draft-2', text: 'd331ee20cbe75b91' },
  privacy: { version: 'draft-2', text: '5ee0f1bd18971e79' },
};

const fingerprint = (key: string) => createHash('sha256').update(`${de.consent[key as 'age18']}\n${en.consent[key as 'age18']}`).digest('hex').slice(0, 16);

describe('the consent texts', () => {
  it.each(CONSENT_KEYS)('LEG-03: the text of %s is the one its version names, in both languages', (key) => {
    expect({ version: CONSENT_TEXT_VERSIONS[key], text: fingerprint(key) }).toEqual(FINGERPRINTS[key]);
  });

  it('FR-FRND-03: the consent to the smoking data names everything friends see', () => {
    // What a consent says has to be true: friends see XP and, as far as the setting allows, health milestones too.
    expect(en.consent.art9).toMatch(/XP/);
    expect(en.consent.art9).toMatch(/health milestones/i);
    expect(de.consent.art9).toMatch(/XP/);
    expect(de.consent.art9).toMatch(/Gesundheits-Meilensteine/i);
  });
});
