import { screen } from '@testing-library/react';
import { beforeEach, describe, expect, it } from 'vitest';

import { givenSomebodyIsSignedIn, newcomer, renderApp } from '@/test/app';

// SRS LEG-04: the health content is information, not a medical device, and the onboarding says so (the milestone
// screen has its own line). Found missing by the draft of the privacy policy on 2026-12-09.

describe('the onboarding says what the app is not', () => {
  beforeEach(() => {
    localStorage.clear();
  });

  it('LEG-04: before the plan is made, the screen says that the app gives no medical advice', async () => {
    givenSomebodyIsSignedIn({ me: newcomer() });
    renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'Your plan' });

    const note = screen.getByRole('note');
    expect(note).toHaveTextContent('Smoke Detector is not a medical product and gives no medical advice. If you have questions about your health or about stopping, talk to a doctor.');
    // It comes before the button that starts the plan, so it is read first.
    expect(note.compareDocumentPosition(screen.getByRole('button', { name: 'Start' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('LEG-04: in German', async () => {
    givenSomebodyIsSignedIn({ me: newcomer({ locale: 'de' }) });
    renderApp('/');
    await screen.findByRole('heading', { level: 1, name: 'Dein Plan' });

    expect(screen.getByRole('note')).toHaveTextContent(
      'Smoke Detector ist kein Medizinprodukt und gibt keinen medizinischen Rat. Wenn du Fragen zu deiner Gesundheit oder zum Aufhören hast, sprich mit einer Ärztin oder einem Arzt.',
    );
  });
});
