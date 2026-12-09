import { useEffect, useRef, useState, type MouseEvent } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBusy } from '@/app/hooks';
import { useInvites } from '@/app/invite';
import { explain, explainFriends, isProblem, isStaleFriends } from '@/app/problems';
import { byName, useFriends, without, type PublicUser } from '@/app/useFriends';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';
import { LoadingPage, Page } from '@/ui/Page';
import { Question } from '@/ui/Question';

import { AddFriend, type SendOutcome } from './friends/AddFriend';
import { FriendList } from './friends/FriendList';
import { InvitePanel } from './friends/InvitePanel';
import { BlockedList, IncomingRequests, OutgoingRequests } from './friends/Requests';

// Friends (FR-FRND-01 to FR-FRND-04; HLD §4.7, §6.2 "The friends screen"): the friends and what they see of each
// other, the requests in both directions, the user's invite code, adding somebody by their code, removing and
// blocking. An invite link that was opened (`/invite#<code>`, held by the shell) is answered here, once.
//
// Every request about another user names them in its body, never in its URL (HLD §4.7). Words come from the app
// (`explainFriends`), never from the server.

type Asked = { kind: 'remove'; user: PublicUser } | { kind: 'block'; user: PublicUser } | { kind: 'renew' };

export function FriendsScreen() {
  const { t } = useTranslation();
  const { apiFor } = useServices();
  const { me } = useAccount();
  const api = apiFor(me.id);
  const invites = useInvites();
  const friends = useFriends(api);
  const [message, setMessage] = useState<string | null>(null);
  const [status, setStatus] = useState<string | null>(null);
  const [asked, setAsked] = useState<Asked | null>(null);
  const [working, setWorking] = useState<string | null>(null);
  const acting = useBusy();
  const sending = useBusy();
  const listHeading = useRef<HTMLHeadingElement>(null);
  const renewButton = useRef<HTMLButtonElement>(null);
  // The button that asked the question: the focus goes back to it when the answer changes nothing.
  const opener = useRef<HTMLElement | null>(null);
  const linkAnswered = useRef(false);

  /** One change at a time; its button is busy meanwhile. */
  async function act(key: string, task: () => Promise<void>) {
    await acting.run(async () => {
      setWorking(key);
      setMessage(null);
      setStatus(null);
      try {
        await task();
      } finally {
        setWorking(null);
      }
    });
  }

  /** A refusal in the words of the app. When the lists were out of date, they are loaded again. */
  function refused(error: unknown, name = '') {
    setMessage(explainFriends(error, t, name));
    if (isStaleFriends(error)) {
      void friends.load();
    }
  }

  /** The button that had the focus is gone with its line: the focus goes to the list of friends. */
  function focusList() {
    listHeading.current?.focus();
  }

  async function sendCode(code: string): Promise<SendOutcome> {
    setMessage(null);
    setStatus(null);
    try {
      const sent = await api.POST('/friends/requests', { body: { code } });
      const name = sent.user.displayName;
      setStatus(sent.status === 'accepted' ? t('friends.nowFriends', { name }) : t('friends.requestSent', { name }));
      void friends.load();

      return 'sent';
    } catch (error) {
      if (isProblem(error, 'validation_failed') && (error.errors ?? []).some((fieldError) => fieldError.field === 'code')) {
        return 'invalid';
      }
      setMessage(explainFriends(error, t));

      return 'refused';
    }
  }

  async function send(code: string): Promise<SendOutcome | null> {
    const outcome: { value: SendOutcome | null } = { value: null };
    await sending.run(async () => {
      outcome.value = await sendCode(code);
    });

    return outcome.value;
  }

  // An invite link that was opened is answered once (also under React's strict mode, whose second effect finds it
  // taken). The address is `/friends` already: a reload sends nothing again.
  useEffect(() => {
    if (linkAnswered.current) {
      return;
    }
    linkAnswered.current = true;
    const held = invites.take();
    if (held === null) {
      return;
    }
    if (held.code === null) {
      setMessage(t('friends.linkBroken'));

      return;
    }
    void send(held.code).then((outcome) => {
      if (outcome === 'invalid') {
        setMessage(t('friends.linkBroken'));
      }
    });
    // Only once, when the screen opens (`send` and `t` are read as they are then).
  }, []);

  async function accept(user: PublicUser) {
    const name = user.displayName;
    await act(`accept:${user.userId}`, async () => {
      try {
        const friend = await api.POST('/friends/requests/accept', { body: { userId: user.userId } });
        friends.update((lists) => {
          const rest = without(lists, user.userId);

          return { ...rest, overview: { ...rest.overview, friends: byName([...rest.overview.friends, friend]) } };
        });
        setStatus(t('friends.nowFriends', { name }));
        focusList();
      } catch (error) {
        refused(error, name);
      }
    });
  }

  /** A change whose answer says nothing but "done": the user goes from the lists, and the status says what happened. */
  async function change(key: 'decline' | 'withdraw' | 'unblock', user: PublicUser) {
    const name = user.displayName;
    const path = { decline: '/friends/requests/decline', withdraw: '/friends/requests/withdraw', unblock: '/friends/unblock' } as const;
    const words = { decline: t('friends.declined', { name }), withdraw: t('friends.withdrawn', { name }), unblock: t('friends.unblocked', { name }) };
    await act(`${key}:${user.userId}`, async () => {
      try {
        await api.POST(path[key], { body: { userId: user.userId } });
        friends.update((lists) =>
          key === 'unblock' ? { ...lists, blocked: lists.blocked.filter((block) => block.user.userId !== user.userId) } : without(lists, user.userId),
        );
        setStatus(words[key]);
        focusList();
      } catch (error) {
        refused(error, name);
      }
    });
  }

  async function remove(user: PublicUser) {
    const name = user.displayName;
    await act(`remove:${user.userId}`, async () => {
      try {
        await api.POST('/friends/remove', { body: { userId: user.userId } });
        friends.update((lists) => without(lists, user.userId));
        setStatus(t('friends.removed', { name }));
        focusList();
      } catch (error) {
        refused(error, name);
      }
    });
  }

  async function block(user: PublicUser) {
    const name = user.displayName;
    await act(`block:${user.userId}`, async () => {
      try {
        await api.POST('/friends/block', { body: { userId: user.userId } });
        friends.update((lists) => without(lists, user.userId));
        setStatus(t('friends.blocked', { name }));
        focusList();
        // The list of blocks is the server's (with the time of the block): loaded again, with the rest.
        void friends.load();
      } catch (error) {
        refused(error, name);
      }
    });
  }

  async function renew() {
    await act('renew', async () => {
      try {
        const invite = await api.POST('/me/invite');
        friends.update((lists) => ({ ...lists, invite }));
        setStatus(t('friends.renewed'));
        renewButton.current?.focus();
      } catch (error) {
        refused(error);
      }
    });
  }

  function ask(question: Asked, event: MouseEvent<HTMLButtonElement>) {
    opener.current = event.currentTarget;
    setAsked(question);
  }

  function keep() {
    setAsked(null);
    opener.current?.focus();
  }

  function answer(question: Asked) {
    setAsked(null);
    if (question.kind === 'renew') {
      void renew();
    } else if (question.kind === 'remove') {
      void remove(question.user);
    } else {
      void block(question.user);
    }
  }

  const { lists, loadError } = friends;

  // The screen opens with its lists, or with the reason why they could not be loaded.
  if (lists === null && loadError === null) {
    return <LoadingPage text={t('common.loading')} />;
  }

  return (
    <Page title={t('friends.title')}>
      {loadError === null ? null : (
        <>
          {/* What failed to load is not an answer to something the user did: the focus stays where it is. */}
          <Alert takesFocus={false}>
            <p>{explain(loadError, t).message}</p>
          </Alert>
          <Button variant="secondary" onClick={() => void friends.load()}>
            {t('common.tryAgain')}
          </Button>
        </>
      )}
      {message === null ? null : (
        <Alert>
          <p>{message}</p>
        </Alert>
      )}
      <LiveStatus>{status === null ? null : <p>{status}</p>}</LiveStatus>
      {lists === null ? null : (
        <>
          <IncomingRequests
            requests={lists.overview.incoming}
            working={working}
            onAccept={(user) => void accept(user)}
            onDecline={(user) => void change('decline', user)}
            onBlock={(user, event) => {
              ask({ kind: 'block', user }, event);
            }}
          />
          <FriendList
            ref={listHeading}
            friends={lists.overview.friends}
            working={working}
            onRemove={(friend, event) => {
              ask({ kind: 'remove', user: friend.user }, event);
            }}
            onBlock={(friend, event) => {
              ask({ kind: 'block', user: friend.user }, event);
            }}
          />
          <OutgoingRequests requests={lists.overview.outgoing} working={working} onWithdraw={(user) => void change('withdraw', user)} />
          <AddFriend busy={sending.busy} onSend={send} />
          <InvitePanel
            ref={renewButton}
            invite={lists.invite}
            busy={working === 'renew'}
            onRenew={(event) => {
              ask({ kind: 'renew' }, event);
            }}
          />
          <BlockedList blocked={lists.blocked} working={working} onUnblock={(user) => void change('unblock', user)} />
        </>
      )}
      {asked === null ? null : <AskedQuestion asked={asked} onKeep={keep} onAct={() => answer(asked)} />}
    </Page>
  );
}

function AskedQuestion({ asked, onKeep, onAct }: { asked: Asked; onKeep: () => void; onAct: () => void }) {
  const { t } = useTranslation();

  if (asked.kind === 'renew') {
    return (
      <Question
        title={t('friends.renewQuestion')}
        text={t('friends.renewText')}
        safe={t('friends.renewKeep')}
        act={t('friends.renew')}
        onSafe={onKeep}
        onAct={onAct}
      />
    );
  }
  const name = asked.user.displayName;

  return asked.kind === 'remove' ? (
    <Question
      title={t('friends.removeQuestion', { name })}
      text={t('friends.removeText', { name })}
      safe={t('friends.removeKeep', { name })}
      act={t('friends.remove')}
      onSafe={onKeep}
      onAct={onAct}
    />
  ) : (
    <Question
      title={t('friends.blockQuestion', { name })}
      text={t('friends.blockText', { name })}
      safe={t('friends.blockKeep')}
      act={t('friends.block')}
      onSafe={onKeep}
      onAct={onAct}
    />
  );
}
