import { useState } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBusy, useFocusWhenFree } from '@/app/hooks';
import { explain, explainFeed, isStaleFeed } from '@/app/problems';
import { useFeed, type FeedEntry, type ReactionKey } from '@/app/useFeed';
import { Button } from '@/ui/Button';
import { Alert } from '@/ui/Notice';
import { LoadingPage, Page } from '@/ui/Page';

import { FeedItem } from './feed/FeedItem';
import { sentenceOf } from './feed/words';

// The feed (FR-SOC-01, FR-SOC-02, FR-SOC-04; HLD §4.12, §6.2 "The feed screen"): what the user and the friends
// reached, in the server's order and without a time, and the three preset reactions to an entry of somebody else.
//
// The entry id goes in the body of the reaction, never in a URL. Words come from the app (`sentenceOf`,
// `explainFeed`), never from the server. Of a friend the screen shows what the server sends and nothing it could
// work out.
//
// One request at a time, for the whole screen (HLD §6.2): while a reaction (or a load after "Try again") is on its
// way, every reaction button is disabled.

/** What the last reaction earned, and to which entry: said in that entry. */
interface Earned {
  entryId: string;
  xp: number;
}

export function FeedScreen() {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const api = apiFor(me.id);
  const feed = useFeed(api);
  const [message, setMessage] = useState<string | null>(null);
  const [earned, setEarned] = useState<Earned | null>(null);
  const [working, setWorking] = useState<string | null>(null);
  const acting = useBusy();
  const locked = acting.busy;
  const focusWhenFree = useFocusWhenFree(acting.busy);

  /** One request at a time, for the whole screen; its button is busy meanwhile, the others are disabled. */
  async function act(key: string, task: () => Promise<void>, { quiet = false } = {}) {
    await acting.run(async () => {
      setWorking(key);
      if (!quiet) {
        setMessage(null);
        setEarned(null);
      }
      try {
        await task();
      } finally {
        setWorking(null);
      }
    });
  }

  async function react(entry: FeedEntry, reaction: ReactionKey, button: HTMLButtonElement) {
    // The reaction that is chosen already is not sent again: it would change nothing, and count towards the limit.
    if (entry.myReaction === reaction) {
      return;
    }
    await act(`${entry.id}:${reaction}`, async () => {
      try {
        const result = await api.POST('/feed/reactions', { body: { entryId: entry.id, reaction } });
        // Marked as the server stored it, which is what the answer says.
        feed.update((entries) => entries.map((each) => (each.id === entry.id ? { ...each, myReaction: result.reaction } : each)));
        // A changed reaction, or one above the daily maximum, earns nothing: nothing to celebrate (as with a duel).
        if (result.xp > 0) {
          setEarned({ entryId: entry.id, xp: result.xp });
        }
        // The button is disabled until the lane is free; the keyboard goes on from it then (NFR-09).
        focusWhenFree(button);
      } catch (error) {
        // The alert takes the focus. An entry that is gone means the feed is out of date: loaded again, in the lane.
        setMessage(explainFeed(error, t));
        if (isStaleFeed(error)) {
          await feed.load();
        }
      }
    });
  }

  const { entries, loadError } = feed;

  // The screen opens with its entries, or with the reason why they could not be loaded.
  if (entries === null && loadError === null) {
    return <LoadingPage text={t('common.loading')} />;
  }

  // What this version cannot tell is left out (a type, badge or milestone it does not know).
  const told = (entries ?? []).flatMap((entry) => {
    const sentence = sentenceOf(entry, t);

    return sentence === null ? [] : [{ entry, sentence }];
  });

  return (
    <Page title={t('feed.title')}>
      {loadError === null ? null : (
        <>
          {/* What failed to load is not an answer to something the user did: the focus stays where it is. */}
          <Alert takesFocus={false}>
            <p>
              {t('feed.loadFailed')} {explain(loadError, t).message}
            </p>
          </Alert>
          <Button variant="secondary" busy={working === 'load'} disabled={locked} onClick={() => void act('load', feed.load, { quiet: true })}>
            {t('common.tryAgain')}
          </Button>
        </>
      )}
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      {entries === null ? null : told.length === 0 ? (
        <p className="lead">{t('feed.empty')}</p>
      ) : (
        <ul role="list" className="feed" aria-label={t('feed.list')}>
          {told.map(({ entry, sentence }) => (
            <FeedItem
              key={entry.id}
              entry={entry}
              sentence={sentence}
              working={working}
              locked={locked}
              earned={earned !== null && earned.entryId === entry.id ? earned.xp : null}
              onReact={(reacted, reaction, button) => void react(reacted, reaction, button)}
            />
          ))}
        </ul>
      )}
    </Page>
  );
}
