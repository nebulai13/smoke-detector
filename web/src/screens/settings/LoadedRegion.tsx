import { useId, useRef, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';

import { useRetry } from '@/app/hooks';
import { explain } from '@/app/problems';
import type { Loaded } from '@/app/useLoaded';
import { Button } from '@/ui/Button';
import { Alert, Status } from '@/ui/Notice';

// A region of the settings screen that shows settings the server has to give first ("What friends see",
// "Notifications"). Until they are there it shows "Loading", and when they cannot be loaded it says so with "Try
// again" and no form: a form over settings that were never loaded would show defaults as if they were the user's,
// and saving it would overwrite what the user chose.

interface LoadedRegionProps<T> {
  title: string;
  loaded: Loaded<T>;
  /** The form, with the settings as the server has them. */
  children: (value: T) => ReactNode;
}

export function LoadedRegion<T>({ title, loaded, children }: LoadedRegionProps<T>) {
  const { t } = useTranslation();
  const heading = useId();
  const titleRef = useRef<HTMLHeadingElement>(null);
  const lane = useRetry(loaded.load, titleRef);
  const { value, error } = loaded;

  return (
    <section className="panel settings-part" aria-labelledby={heading}>
      <h2 id={heading} ref={titleRef} tabIndex={-1} className="section-title">
        {title}
      </h2>
      {value !== null ? (
        children(value)
      ) : error !== null ? (
        <>
          {/* What failed to load is not an answer to something the user did: the focus stays where it is. */}
          <Alert takesFocus={false}>
            <p>
              {t('settings.failed')} {explain(error, t).message}
            </p>
          </Alert>
          <Button
            variant="secondary"
            busy={lane.busy}
            onClick={(event) => {
              lane.retry(event.currentTarget);
            }}
          >
            {t('common.tryAgain')}
          </Button>
        </>
      ) : (
        <Status>
          <p>{t('common.loading')}</p>
        </Status>
      )}
    </section>
  );
}
