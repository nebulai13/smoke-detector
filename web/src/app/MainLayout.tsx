import { useTranslation } from 'react-i18next';
import { Link, NavLink, Outlet, useLocation } from 'react-router';

// The main menu of the signed-in screens (HLD §6.2 "The main menu", a proposal waiting for the owner): "Today",
// "Friends", "Duels", "Leagues" and "More". Seven entries took three rows on a phone; five fit one row, so the feed,
// the progress and the settings moved to the page "More". The current entry has `aria-current="page"`.
// Not on the onboarding: there is nowhere else to go before the plan.
//
// The menu stays before the page in the document, so that the keyboard and a screen reader meet it first, as
// before. On a phone the style sheet only shows it as a bar at the bottom of the screen.

// The screens reached through "More": on them "More" is the current entry, so that the menu still says where the
// user is.
const underMore = new Set(['/more', '/feed', '/progress', '/settings']);

export function MainLayout() {
  const { t } = useTranslation();
  const { pathname } = useLocation();
  // `/feed/` is the same page as `/feed`: a slash at the end does not change the entry.
  const moreIsCurrent = underMore.has(pathname.replace(/\/+$/, ''));

  return (
    <>
      <nav className="main-nav" aria-label={t('nav.label')}>
        <ul role="list" className="main-nav__list">
          <li>
            <NavLink to="/" end className="main-nav__link">
              {t('nav.today')}
            </NavLink>
          </li>
          <li>
            <NavLink to="/friends" className="main-nav__link">
              {t('nav.friends')}
            </NavLink>
          </li>
          <li>
            <NavLink to="/duels" className="main-nav__link">
              {t('nav.duels')}
            </NavLink>
          </li>
          <li>
            <NavLink to="/leagues" className="main-nav__link">
              {t('nav.leagues')}
            </NavLink>
          </li>
          <li>
            {/* A NavLink would mark "More" only on /more itself. */}
            <Link to="/more" className="main-nav__link" aria-current={moreIsCurrent ? 'page' : undefined}>
              {t('nav.more')}
            </Link>
          </li>
        </ul>
      </nav>
      <Outlet />
    </>
  );
}
