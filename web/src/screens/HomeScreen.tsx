import { useTranslation } from 'react-i18next';

import { useServices } from '@/app/context';
import { Button } from '@/ui/Button';
import { Page } from '@/ui/Page';

// The home screen. For now only the name and the logout; the dashboard comes in the next slice of step 8.

export function HomeScreen() {
  const { t } = useTranslation();
  const { session } = useServices();

  return (
    <Page title={t('app.name')}>
      <p className="lead">{t('home.soon')}</p>
      <Button variant="secondary" onClick={() => void session.logOut()}>
        {t('home.logOut')}
      </Button>
    </Page>
  );
}
