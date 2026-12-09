import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import { Page } from '@/ui/Page';

export function NotFoundScreen() {
  const { t } = useTranslation();

  return (
    <Page title={t('notFound.title')}>
      <p className="lead">{t('notFound.text')}</p>
      <nav className="links">
        <Link to="/">{t('notFound.back')}</Link>
      </nav>
    </Page>
  );
}
