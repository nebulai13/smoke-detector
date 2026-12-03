import { useEffect, useId, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBusy, useFocusWhenFree } from '@/app/hooks';
import { ApiProblem, explain, minutesToWait } from '@/app/problems';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';

// The export of the user's data (FR-ACC-07, GDPR Art. 15 and 20): `GET /me/export` with the signed-in API client (a
// plain link could not carry the access token), handed to the browser as a file. The export holds the user's logs
// and more, so it is kept no longer than needed: it lives in this function only, as the answer and as a blob behind
// an object URL that is revoked 30 seconds after the click, or when the screen is left before that. Nothing of it goes
// into the state of the screen, into storage or into a log.

/** The name of the file the browser saves. */
const FILE_NAME = 'smoke-detector-data.json';

/**
 * How long the object URL of an export stays valid after the click. Some browsers start the download only after
 * `click()` returned, and read the blob later still; revoked at once (or in the next task) the file can come out
 * empty or not at all. 30 seconds is far more than any browser takes to start it, and short for a file nobody keeps.
 */
const KEEP_URL_MS = 30_000;

/** Frees the blob behind `url`. A browser without `revokeObjectURL` holds nothing that could be freed. */
function revoke(url: string): void {
  try {
    URL.revokeObjectURL(url);
  } catch {
    // Nothing to free.
  }
}

/** Hands `text` to the browser as a download, through an object URL; answers that URL, which the caller revokes. */
function handOver(text: string): string {
  const url = URL.createObjectURL(new Blob([text], { type: 'application/json' }));
  const link = document.createElement('a');
  link.href = url;
  link.download = FILE_NAME;
  // In the document while it is clicked: some browsers start no download from a link outside it.
  link.hidden = true;
  document.body.append(link);
  try {
    link.click();
  } catch (error) {
    revoke(url);
    throw error;
  } finally {
    link.remove();
  }

  return url;
}

export function DataSection() {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const heading = useId();
  const [done, setDone] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const button = useRef<HTMLButtonElement>(null);
  const exporting = useBusy();
  const focusWhenFree = useFocusWhenFree(exporting.busy);
  // The object URLs not revoked yet, each with its timer.
  const [handedOver] = useState(() => new Map<string, ReturnType<typeof setTimeout>>());

  useEffect(
    () => () => {
      // Leaving the screen revokes at once what is still waiting: the download started when it was clicked, and the
      // user does not leave in the moment after the click, so nothing that is still needed is freed. The timers go
      // with it, so none fires after the screen is gone.
      for (const [url, timer] of handedOver) {
        clearTimeout(timer);
        revoke(url);
      }
      handedOver.clear();
    },
    [handedOver],
  );

  function keepForAWhile(url: string): void {
    handedOver.set(
      url,
      setTimeout(() => {
        handedOver.delete(url);
        revoke(url);
      }, KEEP_URL_MS),
    );
  }

  async function download() {
    await exporting.run(async () => {
      setDone(false);
      setMessage(null);
      try {
        keepForAWhile(handOver(JSON.stringify(await apiFor(me.id).GET('/me/export'), null, 2)));
        setDone(true);
        focusWhenFree(button.current);
      } catch (error) {
        // Five exports an hour (the contract): said as that, with the wait.
        if (error instanceof ApiProblem && error.status === 429 && error.retryAfterSeconds !== undefined) {
          setMessage(t('settings.data.limit', { count: minutesToWait(error.retryAfterSeconds) }));
        } else {
          setMessage(explain(error, t).message);
        }
      }
    });
  }

  return (
    <section className="panel settings-part" aria-labelledby={heading}>
      <h2 id={heading} className="section-title">
        {t('settings.data.title')}
      </h2>
      <p>{t('settings.data.about')}</p>
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <LiveStatus>{done ? <p>{t('settings.data.downloaded')}</p> : null}</LiveStatus>
      <Button ref={button} variant="secondary" busy={exporting.busy} onClick={() => void download()}>
        {t('settings.data.download')}
      </Button>
    </section>
  );
}
