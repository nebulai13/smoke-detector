import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useFriendSettings, useNotificationSettings } from '@/app/useSettings';
import { Page } from '@/ui/Page';

import { DataSection } from './settings/DataSection';
import { DeleteSection } from './settings/DeleteSection';
import { NotificationSection } from './settings/NotificationSection';
import { PlanSection } from './settings/PlanSection';
import { PrivacySection } from './settings/PrivacySection';
import { ProfileSection } from './settings/ProfileSection';
import { PushSection } from './settings/PushSection';

// The settings screen (FR-ACC-07, FR-ACC-09, FR-GAME-09, FR-SOC-01, FR-NOTIF-01, FR-NOTIF-03; HLD §6.2 "The settings
// screen"): the profile, the plan (FR-PLAN-01, FR-PLAN-03), what friends see, the notifications, the notifications in this browser (Web Push), the
// export of the user's data and deleting the account (FR-ACC-08). Every region is saved by itself, one request at a
// time, and says what the server answered: nothing is shown as saved that the server did not take. The three that
// need a load are loaded each by itself, so that one that fails does not take the others away.

export function SettingsScreen() {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const api = apiFor(me.id);
  const friends = useFriendSettings(api);
  const notifications = useNotificationSettings(api);

  return (
    <Page title={t('settings.title')}>
      <ProfileSection />
      {me.plan === undefined ? null : <PlanSection plan={me.plan} />}
      <PrivacySection loaded={friends} />
      <NotificationSection loaded={notifications} />
      <PushSection />
      <DataSection />
      <DeleteSection />
    </Page>
  );
}
