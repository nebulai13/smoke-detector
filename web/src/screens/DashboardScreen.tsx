import { useCallback, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBusy } from '@/app/hooks';
import { explain, isProblem } from '@/app/problems';
import { lastProduct, rememberProduct } from '@/app/products';
import { useToday, type DayEvent } from '@/app/useToday';
import type { ProductType } from '@/core/logging/logbook';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';
import { Page } from '@/ui/Page';

import { LogButtons } from './dashboard/LogButtons';
import { LogoutQuestion } from './dashboard/LogoutQuestion';
import { Celebration, Rejections } from './dashboard/Notes';
import { OpenDays } from './dashboard/OpenDays';
import { ProgressPanel } from './dashboard/ProgressPanel';
import { TodayCount } from './dashboard/TodayCount';

// The dashboard (FR-LOG-01 to FR-LOG-07, FR-GAME-06; HLD §6.2): today's count against the limit, one click to log,
// the check-in, and the progress. Logging works without a connection; everything else needs the server.

export function DashboardScreen() {
  const { t } = useTranslation();
  const { session } = useServices();
  const { me, setMe } = useAccount();
  const toOnboarding = useCallback(() => {
    // The server has no plan for this account: the onboarding, not an error.
    const rest = { ...me, onboardingComplete: false };
    delete rest.plan;
    setMe(rest);
  }, [me, setMe]);
  const day = useToday(me.id, toOnboarding);
  const [product, setProduct] = useState<ProductType>(() => lastProduct(me.id) ?? me.plan?.defaultProduct ?? 'cigarette');
  const [message, setMessage] = useState<string | null>(null);
  const [events, setEvents] = useState<DayEvent[] | null>(null);
  const [question, setQuestion] = useState<number | null>(null);
  const checking = useBusy();
  const leaving = useBusy();
  const logOutButton = useRef<HTMLDivElement>(null);

  function log(chosen: ProductType) {
    setMessage(null);
    setProduct(chosen);
    rememberProduct(me.id, chosen);
    day.log(chosen).catch(() => {
      setMessage(t('problem.unexpected'));
    });
  }

  async function checkIn(date: string) {
    await checking.run(async () => {
      setMessage(null);
      try {
        setEvents(await day.checkIn(date));
      } catch (error) {
        setMessage(isProblem(error, 'day_finalized') ? t('dashboard.dayClosed') : explain(error, t).message);
      }
    });
  }

  async function leave() {
    try {
      await day.clear();
    } finally {
      await session.logOut();
    }
  }

  async function logOut() {
    await leaving.run(async () => {
      const waiting = await day.sendBeforeLogout();
      if (waiting > 0) {
        setQuestion(waiting);

        return;
      }
      await leave();
    });
  }

  const { today } = day;

  return (
    <Page title={t('dashboard.title')}>
      {day.loadError === null ? null : (
        <>
          <Alert takesFocus={false}>
            <p>{explain(day.loadError.error, t).message}</p>
          </Alert>
          <Button variant="secondary" onClick={day.retry}>
            {t('common.tryAgain')}
          </Button>
        </>
      )}
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      {today === null ? null : <TodayCount today={today} />}
      <LogButtons product={product} onLog={log} />
      <div className="live" aria-live="polite">
        {day.pending > 0 ? <p className="muted">{t('dashboard.waiting', { count: day.pending })}</p> : null}
      </div>
      {day.canUndo ? (
        <Button variant="quiet" onClick={() => void day.undo()}>
          {t('dashboard.undo')}
        </Button>
      ) : null}
      <Rejections rejections={day.rejections} onDismiss={(id) => void day.dismiss(id)} />
      {today === null || day.loadError !== null ? null : today.checkedIn ? (
        <p className="checked-in">{t('dashboard.checkedIn')}</p>
      ) : (
        <Button busy={checking.busy} onClick={() => void checkIn(today.date)}>
          {t('dashboard.checkIn')}
        </Button>
      )}
      <LiveStatus label={t('dashboard.celebration')}>{events === null ? null : <Celebration events={events} />}</LiveStatus>
      {today === null ? null : <OpenDays today={today.date} days={day.openDays} busy={checking.busy} onCheckIn={(date) => void checkIn(date)} />}
      {day.progress === null ? null : <ProgressPanel progress={day.progress} />}
      <div ref={logOutButton} className="links">
        <Button variant="quiet" busy={leaving.busy} onClick={() => void logOut()}>
          {t('account.logOut')}
        </Button>
      </div>
      {question === null ? null : (
        <LogoutQuestion
          waiting={question}
          onStay={() => {
            setQuestion(null);
            logOutButton.current?.querySelector('button')?.focus();
          }}
          onLeave={() => {
            setQuestion(null);
            void leave();
          }}
        />
      )}
    </Page>
  );
}
