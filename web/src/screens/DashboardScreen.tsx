import { useCallback, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { logOutHere } from '@/app/deviceMemory';
import { useBusy } from '@/app/hooks';
import { explain, isProblem } from '@/app/problems';
import { lastProduct, rememberProduct } from '@/app/products';
import { LogbookUnavailable } from '@/app/services';
import { useToday, type DayEvent } from '@/app/useToday';
import type { ProductType } from '@/core/logging/logbook';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';
import { Page } from '@/ui/Page';

import { LogButtons } from './dashboard/LogButtons';
import { LogoutQuestion } from './dashboard/LogoutQuestion';
import { Celebration, Rejections } from './dashboard/Notes';
import { Nudges } from './dashboard/Nudges';
import { OpenDays } from './dashboard/OpenDays';
import { ProgressPanel } from './dashboard/ProgressPanel';
import { TodayCount } from './dashboard/TodayCount';

// The dashboard (FR-LOG-01 to FR-LOG-07, FR-GAME-06; HLD §6.2): today's count against the limit, one click to log,
// the check-in, who nudged the user to check in (FR-SOC-03), and the progress. Logging works without a connection; everything else needs the server.

export function DashboardScreen() {
  const { t } = useTranslation();
  const services = useServices();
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
  // The answer of the last check-in, with the day it was for.
  const [checked, setChecked] = useState<{ date: string; events: DayEvent[] } | null>(null);
  const [question, setQuestion] = useState<number | null>(null);
  const checking = useBusy();
  const leaving = useBusy();
  // From "Log out anyway" on: nothing more is logged (the logbook is being emptied).
  const [leavingAnyway, setLeavingAnyway] = useState(false);
  const logOutButton = useRef<HTMLButtonElement>(null);
  const logButton = useRef<HTMLButtonElement>(null);

  function log(chosen: ProductType) {
    setMessage(null);
    setProduct(chosen);
    rememberProduct(me.id, chosen);
    day.log(chosen).catch((error: unknown) => {
      // Not kept, so not counted: the browser keeps no data (a private window), or refused to store this one.
      setMessage(error instanceof LogbookUnavailable || error instanceof DOMException ? t('dashboard.noStorage') : t('problem.unexpected'));
    });
  }

  function undo() {
    // The Undo button goes away: the keyboard goes on at the big button (NFR-09).
    logButton.current?.focus();
    day.undo().catch(() => {
      setMessage(t('problem.unexpected'));
    });
  }

  async function checkIn(date: string) {
    await checking.run(async () => {
      setMessage(null);
      try {
        setChecked({ date, events: await day.checkIn(date) });
      } catch (error) {
        if (isProblem(error, 'plan_required')) {
          // The server has no plan for this account: the onboarding, not an error.
          toOnboarding();

          return;
        }
        if (isProblem(error, 'day_finalized')) {
          setMessage(t('dashboard.dayClosed'));
        } else if (isProblem(error, 'day_in_future') || isProblem(error, 'day_before_start')) {
          // Trying again cannot help.
          setMessage(t('dashboard.cannotCheckIn'));
        } else {
          setMessage(explain(error, t).message);
        }
      }
    });
  }

  async function leave() {
    setLeavingAnyway(true);
    // The logbook is emptied; the product logged last and the badges celebrated say how this account smokes and what
    // it earned: they do not stay on the device either.
    await logOutHere(services, me.id);
  }

  /** How many logs still wait after a last try to send them; none when the logbook cannot even be opened. */
  async function stillWaiting(): Promise<number> {
    try {
      return await day.sendBeforeLogout();
    } catch {
      return 0;
    }
  }

  async function logOut() {
    await leaving.run(async () => {
      const waiting = await stillWaiting();
      if (waiting > 0) {
        setQuestion(waiting);

        return;
      }
      await leave();
    });
  }

  const { today } = day;
  // A later day than the one checked in that is still open (and not checked in): the first of them, as it is now.
  const openLater = checked === null ? null : (day.openDays.filter((open) => open.date > checked.date).map((open) => open.date).sort()[0] ?? null);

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
      <LogButtons product={product} onLog={log} logButton={logButton} disabled={leaving.busy || leavingAnyway} />
      <div className="live" aria-live="polite">
        {day.pending > 0 ? <p className="muted">{t('dashboard.waiting', { count: day.pending })}</p> : null}
      </div>
      {day.canUndo ? (
        <Button variant="quiet" onClick={undo}>
          {t('dashboard.undo')}
        </Button>
      ) : null}
      <Rejections
        rejections={day.rejections}
        onDismiss={(id) => {
          day.dismiss(id).catch(() => {
            setMessage(t('problem.unexpected'));
          });
        }}
      />
      {day.loadError === null ? <Nudges nudgedBy={day.nudgedBy} /> : null}
      {today === null || day.loadError !== null ? null : today.checkedIn ? (
        <p className="checked-in">{t('dashboard.checkedIn')}</p>
      ) : (
        <Button busy={checking.busy} onClick={() => void checkIn(today.date)}>
          {t('dashboard.checkIn')}
        </Button>
      )}
      <LiveStatus label={t('dashboard.celebration')}>{checked === null ? null : <Celebration events={checked.events} openLater={openLater} today={today?.date ?? null} />}</LiveStatus>
      {today === null ? null : <OpenDays today={today.date} days={day.openDays} busy={checking.busy} onCheckIn={(date) => void checkIn(date)} />}
      {day.progress === null ? null : <ProgressPanel progress={day.progress} />}
      <div className="links">
        <Button ref={logOutButton} variant="quiet" busy={leaving.busy || leavingAnyway} onClick={() => void logOut()}>
          {t('account.logOut')}
        </Button>
      </div>
      {question === null ? null : (
        <LogoutQuestion
          waiting={question}
          returnTo={logOutButton}
          onStay={() => {
            setQuestion(null);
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
