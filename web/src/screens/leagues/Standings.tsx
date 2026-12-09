import { useId, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';

import type { League, LeagueEntry, XpLeague } from '@/app/useLeague';

import { reduction } from './words';

// The standings of a league (FR-COMP-06 to FR-COMP-08; HLD §4.9 "What a user sees"), in the order the server gives.
// Of a friend the list says what the server sends and nothing worked out from it: while the league runs, only
// whether the friend is ahead of the user, level or behind, never a rank or a percentage. Every row ends with what
// it says about the person (the standing, the percentage, the XP), so that it reads the same in every row.

interface RowProps {
  rank: number | null;
  name: string;
  you: boolean;
  facts?: string | null;
  result?: ReactNode;
}

function Row({ rank, name, you, facts = null, result = null }: RowProps) {
  const { t } = useTranslation();

  return (
    <li className={you ? 'standing standing--you' : 'standing'} aria-current={you ? 'true' : undefined}>
      <p className="standing__who">
        {rank === null ? null : <span className="standing__rank">{t('leagues.rank', { rank })} </span>}
        <span className="standing__name">{name}</span>
      </p>
      {facts === null ? null : <p className="standing__facts">{facts}</p>}
      {result === null ? null : <p className="standing__result">{result}</p>}
    </li>
  );
}

function StandingsList({ children }: { children: ReactNode }) {
  const { t } = useTranslation();
  const heading = useId();

  return (
    <>
      <h2 id={heading} className="section-title">
        {t('leagues.standings')}
      </h2>
      <ol role="list" className="standings" aria-labelledby={heading}>
        {children}
      </ol>
    </>
  );
}

/** A percentage or a number of XP and its sign stay on one line. */
const unbroken = (words: string) => <span className="nowrap">{words}</span>;

export function LeagueStandings({ league }: { league: League }) {
  const { t } = useTranslation();

  /** Smoke-free days, check-ins and counted days: what the server sends of everybody with a day that counts. */
  function factsOf(entry: LeagueEntry): string | null {
    if (entry.countedDays === null) {
      return null;
    }

    return [
      entry.smokeFreeDays === null ? null : t('leagues.smokeFree', { count: entry.smokeFreeDays }),
      entry.checkIns === null ? null : t('leagues.checkIns', { count: entry.checkIns }),
      t('leagues.counted', { count: entry.countedDays }),
    ]
      .filter((fact) => fact !== null)
      .join(' · ');
  }

  function resultOf(entry: LeagueEntry): ReactNode {
    const percent = entry.reductionPercent === null ? null : unbroken(reduction(t, entry.reductionPercent));
    if (league.final) {
      // A final league is made of stored results: without one there is no rank (HLD §4.9).
      // A rank without a percentage is a result over fewer days than a percentage needs: the row says so, so that it
      // does not look like something is missing.
      if (entry.rank === null) {
        return t('leagues.noDayCounted');
      }
      return percent ?? t('leagues.tooFewDays');
    }
    if (entry.you) {
      return percent ?? t('leagues.noDayYet');
    }
    switch (entry.standing) {
      case 'ahead':
        return t('leagues.ahead');
      case 'level':
        return t('leagues.level');
      case 'behind':
        return t('leagues.behind');
      case null:
        // Nobody is ahead or behind while one of the two has no day that counts.
        return entry.countedDays === null ? t('leagues.noDayYet') : t('leagues.notCompared');
    }
  }

  return (
    <StandingsList>
      {league.entries.map((entry) => (
        <Row
          key={entry.user.userId}
          // While the league runs only the user's own entry has a rank; the server sends none of a friend.
          rank={league.final || entry.you ? entry.rank : null}
          name={entry.you ? t('leagues.you') : entry.user.displayName}
          you={entry.you}
          facts={factsOf(entry)}
          result={resultOf(entry)}
        />
      ))}
    </StandingsList>
  );
}

export function XpStandings({ xp }: { xp: XpLeague }) {
  const { t } = useTranslation();

  return (
    <StandingsList>
      {xp.entries.map((entry) => (
        <Row
          key={entry.user.userId}
          rank={entry.rank}
          name={entry.you ? t('leagues.you') : entry.user.displayName}
          you={entry.you}
          result={unbroken(t('leagues.xp', { xp: entry.xp }))}
        />
      ))}
    </StandingsList>
  );
}
