import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import { Page } from '@/ui/Page';

// The page "More" (a proposal, HLD §6.2 "The main menu"): the screens the main menu has no room for. A page and not
// a pop-up, so that it has an address, the back button leads back to it, and nothing has to be opened to be read.
// Each link says in a line what is behind it, because "Feed" or "Settings" alone does not tell a new user much.

const entries = [
  { to: '/feed', name: 'nav.feed', text: 'more.feed' },
  { to: '/progress', name: 'nav.progress', text: 'more.progress' },
  { to: '/settings', name: 'nav.settings', text: 'more.settings' },
] as const;

export function MoreScreen() {
  const { t } = useTranslation();

  return (
    <Page title={t('more.title')}>
      <ul role="list" className="more-list">
        {entries.map((entry) => (
          <li key={entry.to}>
            <Link to={entry.to} className="more-link">
              <span className="more-link__name">{t(entry.name)}</span>
              <span className="more-link__text">{t(entry.text)}</span>
            </Link>
          </li>
        ))}
      </ul>
    </Page>
  );
}
