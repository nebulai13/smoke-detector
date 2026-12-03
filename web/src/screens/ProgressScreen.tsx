import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBadges, useHealthMilestones } from '@/app/useProgress';
import type { Language } from '@/i18n';
import { Page } from '@/ui/Page';

import { BadgeSection } from './progress/BadgeSection';
import { HealthSection } from './progress/HealthSection';

// The progress screen (FR-GAME-06, FR-GAME-08, FR-GAME-09, LEG-04; HLD §6.2 "The progress screen"): the badges the
// user holds and those still to earn, and where the user stands on the health milestones. Both are for the user
// alone, and each is loaded by itself: the screen opens at once, and a part that fails does not take the other away.
// Dates are said in the account's time zone (`me.timeZone`), not the device's.

export function ProgressScreen() {
  const { t, i18n } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const api = apiFor(me.id);
  const badges = useBadges(api, me.id);
  const health = useHealthMilestones(api);
  const language = i18n.language as Language;

  return (
    <Page title={t('progressScreen.title')}>
      <BadgeSection badges={badges} timeZone={me.timeZone} language={language} />
      <HealthSection health={health} timeZone={me.timeZone} language={language} />
    </Page>
  );
}
