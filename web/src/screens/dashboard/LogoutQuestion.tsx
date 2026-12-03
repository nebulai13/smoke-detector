import type { RefObject } from 'react';
import { useTranslation } from 'react-i18next';

import { Question } from '@/ui/Question';

// Logging out with logs that could not be sent (NFR-03): they are lost with the logout, so it asks first, in the
// shared modal question (src/ui/Question.tsx). The safe answer is "Stay logged in"; the focus goes back to "Log
// out" (`returnTo`) after it.

interface LogoutQuestionProps {
  waiting: number;
  /** The "Log out" button. */
  returnTo: RefObject<HTMLElement | null>;
  onStay: () => void;
  onLeave: () => void;
}

export function LogoutQuestion({ waiting, returnTo, onStay, onLeave }: LogoutQuestionProps) {
  const { t } = useTranslation();

  return (
    <Question
      title={t('logout.question')}
      text={t('logout.lost', { count: waiting })}
      safe={t('logout.stay')}
      act={t('logout.anyway')}
      onSafe={onStay}
      onAct={onLeave}
      returnTo={returnTo}
    />
  );
}
