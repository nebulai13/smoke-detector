import { useTranslation } from 'react-i18next';
import { NavLink, Outlet } from 'react-router';

// The main navigation of the signed-in screens (HLD §6.2): "Today", "Friends", "Duels", "Leagues", "Feed", "Progress" and "Settings", the current one marked with
// `aria-current="page"` (NavLink does that). Not on the onboarding: there is nowhere else to go before the plan.

export function MainLayout() {
  const { t } = useTranslation();

  return (
    <>
      <nav className="main-nav" aria-label={t('nav.label')}>
        <ul className="main-nav__list">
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
            <NavLink to="/feed" className="main-nav__link">
              {t('nav.feed')}
            </NavLink>
          </li>
          <li>
            <NavLink to="/progress" className="main-nav__link">
              {t('nav.progress')}
            </NavLink>
          </li>
          <li>
            <NavLink to="/settings" className="main-nav__link">
              {t('nav.settings')}
            </NavLink>
          </li>
        </ul>
      </nav>
      <Outlet />
    </>
  );
}
