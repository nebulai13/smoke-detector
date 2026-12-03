import { useEffect, useRef, useState, type MouseEvent, type RefObject } from 'react';
import { useTranslation } from 'react-i18next';

import { useAccount, useServices } from '@/app/context';
import { useBusy, useFocusWhenFree } from '@/app/hooks';
import { useInvites } from '@/app/invite';
import { explain, explainFriends, explainNudge, isProblem, isStaleFriends } from '@/app/problems';
import { byName, useFriends, without, type Friend, type PublicUser } from '@/app/useFriends';
import { Button } from '@/ui/Button';
import { Alert, LiveStatus } from '@/ui/Notice';
import { LoadingPage, Page } from '@/ui/Page';
import { Question } from '@/ui/Question';

import { AddFriend, type SendOutcome } from './friends/AddFriend';
import { FriendList, type Nudged } from './friends/FriendList';
import { InvitePanel } from './friends/InvitePanel';
import { BlockedList, IncomingRequests, OutgoingRequests } from './friends/Requests';

// Friends (FR-FRND-01 to FR-FRND-04; HLD §4.7, §6.2 "The friends screen"): the friends and what they see of each
// other, the requests in both directions, the user's invite code, adding somebody by their code, removing and
// blocking, nudging a friend to check in (FR-SOC-03). An invite link that was opened (`/invite#<code>`, held by the shell) is answered here, once.
//
// Every request about another user names them in its body, never in its URL (HLD §4.7). Words come from the app
// (`explainFriends`), never from the server.
//
// One request at a time, for the whole screen (HLD §6.2): while one action is on its way (with the load of the
// lists it asks for), every other action is disabled, also the buttons that open a question.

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
  // What is in the field "Invite code of a friend": held here, so that the code of an invite link that could not be
  // sent can be put there (the address does not have it any more). It goes with the screen: another account gets a
  // screen of its own (AccountGate).
  const [code, setCode] = useState('');
  // The friends nudged in this visit of the screen. Not kept anywhere else: loaded anew, the screen offers the nudge
  // again, and the server answers `already_nudged` to a second one of the same day.
  const [nudged, setNudged] = useState<ReadonlyMap<string, Nudged>>(() => new Map());
  const acting = useBusy();
  const locked = acting.busy;
  const focusWhenFree = useFocusWhenFree(acting.busy);
  const listHeading = useRef<HTMLHeadingElement>(null);
  const renewButton = useRef<HTMLButtonElement>(null);
  // The button that asked the question: the focus goes back to it when the answer changes nothing.
  const opener = useRef<HTMLElement | null>(null);
  const linkAnswered = useRef(false);

  /** One request at a time, for the whole screen; its button is busy meanwhile, the others are disabled. */
  async function act(key: string, task: () => Promise<void>, { quiet = false } = {}) {
    await acting.run(async () => {
      setWorking(key);
      if (!quiet) {
        setMessage(null);
        setStatus(null);
      }
      try {
        await task();
      } finally {
        setWorking(null);
      }
    });
  }

  /** A refusal in the words of the app. When the lists were out of date, they are loaded again (in the lane). */
  async function refused(error: unknown, name = '') {
    setMessage(explainFriends(error, t, name));
    if (isStaleFriends(error)) {
      await friends.load();
    }
  }

  /** The button that had the focus is gone with its line: the focus goes to the list of friends. */
  function focusList() {
    listHeading.current?.focus();
  }

  async function sendCode(sending: string): Promise<SendOutcome> {
    try {
      const sent = await api.POST('/friends/requests', { body: { code: sending } });
      const name = sent.user.displayName;
      setStatus(sent.status === 'accepted' ? t('friends.nowFriends', { name }) : t('friends.requestSent', { name }));
      await friends.load();

      return 'sent';
    } catch (error) {
      if (isProblem(error, 'validation_failed') && (error.errors ?? []).some((fieldError) => fieldError.field === 'code')) {
        return 'invalid';
      }
      setMessage(explainFriends(error, t));

      return 'refused';
    }
  }

  async function send(sending: string): Promise<SendOutcome | null> {
    const outcome: { value: SendOutcome | null } = { value: null };
    await act('send', async () => {
      outcome.value = await sendCode(sending);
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
    const linked = held.code;
    if (linked === null) {
      setMessage(t('friends.linkBroken'));

      return;
    }
    void send(linked).then((outcome) => {
      // Not sent (no connection, a refusal): the code is in the field, to be sent again. Nothing else has it now.
      if (outcome !== 'sent') {
        setCode(linked);
      }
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
        await refused(error, name);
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
        await refused(error, name);
      }
    });
  }

  /** Nudges a friend (FR-SOC-03). Taken or not, the answer says nothing about whether the friend will see it. */
  async function nudge(friend: Friend) {
    const { userId, displayName: name } = friend.user;
    const done = (outcome: Nudged) => {
      // The sentence that takes the place of the button takes the focus too (FriendList).
      setNudged((before) => new Map(before).set(userId, outcome));
    };
    await act(`nudge:${userId}`, async () => {
      try {
        await api.POST('/friends/nudge', { body: { userId } });
        done('sent');
      } catch (error) {
        if (isProblem(error, 'already_nudged')) {
          done('already');

          return;
        }
        // At the daily limit (or without a connection) the button stays, to be tried again.
        setMessage(explainNudge(error, t, name));
        if (isStaleFriends(error)) {
          await friends.load();
        }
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
        await refused(error, name);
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
        await friends.load();
      } catch (error) {
        await refused(error, name);
      }
    });
  }

  async function renew() {
    await act('renew', async () => {
      try {
        const invite = await api.POST('/me/invite');
        friends.update((lists) => ({ ...lists, invite }));
        setStatus(t('friends.renewed'));
        // The button is disabled until the lane is free.
        focusWhenFree(renewButton.current);
      } catch (error) {
        await refused(error);
      }
    });
  }

  function ask(question: Asked, event: MouseEvent<HTMLButtonElement>) {
    opener.current = event.currentTarget;
    setAsked(question);
  }

  /** The question gives the focus back to the button that asked (`opener`) once it is closed. */
  function keep() {
    setAsked(null);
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
          <Button variant="secondary" busy={working === 'load'} disabled={locked} onClick={() => void act('load', friends.load, { quiet: true })}>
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
            locked={locked}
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
            locked={locked}
            nudged={nudged}
            onNudge={(friend) => void nudge(friend)}
            onRemove={(friend, event) => {
              ask({ kind: 'remove', user: friend.user }, event);
            }}
            onBlock={(friend, event) => {
              ask({ kind: 'block', user: friend.user }, event);
            }}
          />
          <OutgoingRequests requests={lists.overview.outgoing} working={working} locked={locked} onWithdraw={(user) => void change('withdraw', user)} />
          <AddFriend code={code} onCodeChange={setCode} busy={working === 'send'} locked={locked} onSend={send} />
          <InvitePanel
            ref={renewButton}
            invite={lists.invite}
            busy={working === 'renew'}
            locked={locked}
            onRenew={(event) => {
              ask({ kind: 'renew' }, event);
            }}
          />
          <BlockedList blocked={lists.blocked} working={working} locked={locked} onUnblock={(user) => void change('unblock', user)} />
        </>
      )}
      {asked === null ? null : <AskedQuestion asked={asked} opener={opener} onKeep={keep} onAct={() => answer(asked)} />}
    </Page>
  );
}

interface AskedQuestionProps {
  asked: Asked;
  /** The button that asked: the focus goes back to it when the answer changes nothing. */
  opener: RefObject<HTMLElement | null>;
  onKeep: () => void;
  onAct: () => void;
}

function AskedQuestion({ asked, opener, onKeep, onAct }: AskedQuestionProps) {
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
        returnTo={opener}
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
      returnTo={opener}
    />
  ) : (
    <Question
      title={t('friends.blockQuestion', { name })}
      text={t('friends.blockText', { name })}
      safe={t('friends.blockKeep')}
      act={t('friends.block')}
      onSafe={onKeep}
      onAct={onAct}
      returnTo={opener}
    />
  );
}
