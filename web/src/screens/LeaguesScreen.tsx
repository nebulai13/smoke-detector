import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';

import { useAccount, useServices } from '@/app/context';
import { periodEnds } from '@/app/dates';
import { periodBefore, type PeriodType } from '@/app/periods';
import { explainLeagues } from '@/app/problems';
import { useLeague, type LeagueView } from '@/app/useLeague';
import type { Language } from '@/i18n';
import { Button } from '@/ui/Button';
import { Alert, Status } from '@/ui/Notice';
import { Page } from '@/ui/Page';

import { LeagueStandings, XpStandings } from './leagues/Standings';
import { awardWords } from './leagues/words';

// Leagues (FR-COMP-06 to FR-COMP-08; HLD §4.9, §6.2 "The leagues screen"): the user and their friends over a week,
// a month, a quarter or half a year, the period before by its key, and the XP of the week.
//
// The type and the period are query parameters and say nothing about a person (HLD §4.9): no id is in a URL. Words
// come from the app, never from the server. Of a friend the screen shows what the server sends and nothing it could
// work out. Only the answer to the newest question is shown (`useLeague`).

type Kind = PeriodType | 'xp';

const KINDS: readonly Kind[] = ['week', 'month', 'quarter', 'half_year', 'xp'];

export function LeaguesScreen() {
  const { t, i18n } = useTranslation();
  const language = i18n.language as Language;
  const { apiFor } = useServices();
  const { me } = useAccount();
  const { view, answer, loadError, show, retry } = useLeague(apiFor(me.id));

  const kindWords: Record<Kind, string> = {
    week: t('leagues.week'),
    month: t('leagues.month'),
    quarter: t('leagues.quarter'),
    half_year: t('leagues.halfYear'),
    xp: t('leagues.xpOfWeek'),
  };

  const choose = (kind: Kind) => {
    show(kind === 'xp' ? { kind } : { kind, period: 'current' });
  };

  const dates = (startsOn: string, endsOn: string) => (
    <p className="lead league__dates">{t('leagues.dates', periodEnds(startsOn, endsOn, language))}</p>
  );

  /** Which period is shown, or that there is no league in it: what the live region says (`null` while loading). */
  function announcement(): ReactNode {
    if (loadError !== null || answer === null) {
      return null;
    }
    switch (answer.kind) {
      case 'xp':
        return dates(answer.xp.startsOn, answer.xp.endsOn);
      case 'league':
        return dates(answer.league.startsOn, answer.league.endsOn);
      case 'notFound':
        return <p className="lead">{t('leagues.notFound')}</p>;
    }
  }

  /** "The one before" (of a league that is shown) and "The current one" (of any other than the current one). */
  function periodButtons(periodView: Extract<LeagueView, { period: string }>, startsOn: string | null) {
    const { kind, period } = periodView;

    return (
      <div className="league__periods">
        {startsOn === null ? null : (
          <Button
            variant="secondary"
            onClick={() => {
              show({ kind, period: periodBefore(kind, startsOn) });
            }}
          >
            {t('leagues.before')}
          </Button>
        )}
        {period === 'current' ? null : (
          <Button
            variant="secondary"
            onClick={() => {
              show({ kind, period: 'current' });
            }}
          >
            {t('leagues.current')}
          </Button>
        )}
      </div>
    );
  }

  function content() {
    if (loadError !== null) {
      return (
        <>
          {/* What failed to load is not an answer to something the user did: the focus stays where it is. */}
          <Alert takesFocus={false}>
            <p>{explainLeagues(loadError, t)}</p>
          </Alert>
          <Button variant="secondary" onClick={retry}>
            {t('common.tryAgain')}
          </Button>
        </>
      );
    }
    if (answer === null) {
      return (
        <Status>
          <p>{t('common.loading')}</p>
        </Status>
      );
    }
    if (answer.kind === 'xp') {
      return (
        <section className="panel league">
          <XpStandings xp={answer.xp} />
          <p className="muted">{t('leagues.xpNote')}</p>
        </section>
      );
    }
    if (view.kind === 'xp') {
      return null;
    }
    if (answer.kind === 'notFound') {
      return (
        <section className="panel league">
          {periodButtons(view, null)}
        </section>
      );
    }
    const { league } = answer;
    // The server calls a league final only when a result is stored for the user, so a period before the current one
    // can stay not final for good (one the user was not in, or one still being worked out). "Still running" is said
    // only of the period asked for as `current`: what the screen asked for, not the device's clock.
    // Only the user's own entry: there is nobody to compare with, so the way to the friends is offered.
    const alone = league.entries.every((entry) => entry.you);

    return (
      <section className="panel league">
        {league.final ? null : <p className="muted">{t(view.period === 'current' ? 'leagues.running' : 'leagues.overNotFinal')}</p>}
        {league.final && league.award !== null ? <p className="league__award">{awardWords(t, league.award, language)}</p> : null}
        <LeagueStandings league={league} />
        {alone ? (
          <p className="league__alone">
            {t('leagues.alone')} <Link to="/friends">{t('leagues.addFriends')}</Link>
          </p>
        ) : null}
        {periodButtons(view, league.startsOn)}
      </section>
    );
  }

  // A new answer, or a new question: when the button that asked is gone with what it showed, the heading takes the
  // focus (Page), so that the keyboard does not start again at the top. A pressed toggle keeps it.
  const shown = `${view.kind}:${'period' in view ? view.period : ''}:${loadError === null ? (answer?.kind ?? 'loading') : 'failed'}`;

  return (
    <Page title={t('leagues.title')} view={shown}>
      <div className="toggles" role="group" aria-label={t('leagues.which')}>
        {KINDS.map((kind) => (
          <button
            key={kind}
            type="button"
            className="toggle"
            aria-pressed={view.kind === kind}
            onClick={() => {
              choose(kind);
            }}
          >
            {kindWords[kind]}
          </button>
        ))}
      </div>
      {/* Which period is shown is read out when it changes (NFR-09), so this region is in the page from the start and
          only its content changes. Not LiveStatus: that turns into a boxed notice with role="status" when filled, but
          this is the lead line of the league, and the "Loading" status next to it is the screen's only status. */}
      <div className="live" aria-live="polite" aria-atomic="true">
        {announcement()}
      </div>
      {content()}
    </Page>
  );
}
