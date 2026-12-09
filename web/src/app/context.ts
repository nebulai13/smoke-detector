import { createContext, useContext } from 'react';

import type { components } from '@/api/schema';

import type { Services } from './services';

export const ServicesContext = createContext<Services | null>(null);

/** The services of the app shell. */
export function useServices(): Services {
  const services = useContext(ServicesContext);
  if (services === null) {
    throw new Error('useServices() needs the AppShell around it.');
  }

  return services;
}

/** The token of a mail link, held in memory for the page it came with (see `LinkTokenGate` in AppShell.tsx). */
export interface HeldLinkToken {
  pathname: string;
  token: string;
}

export const LinkTokenContext = createContext<HeldLinkToken | null>(null);

/**
 * A word for the next login screen of this tab: that the account was deleted (FR-ACC-08), already in the language the
 * deletion was asked in (`lang`), since the account's language is gone with the account. Nothing secret.
 */
export interface LoginNote {
  accountDeleted: string;
  lang: string;
}

/**
 * Where a screen leaves a `LoginNote` before it ends the session: held in memory by the shell (not in the address or
 * in the history, so a reload does not say it again). The login screen takes it when it appears.
 */
export interface LoginNoteHolder {
  current: LoginNote | null;
}

export const LoginNoteContext = createContext<LoginNoteHolder>({ current: null });

export type Me = components['schemas']['Me'];

/** The signed-in account (`GET /me`), loaded once by `AccountGate`, and the way to replace it. */
export interface Account {
  me: Me;
  setMe: (me: Me) => void;
}

export const AccountContext = createContext<Account | null>(null);

/** The account of the signed-in area. */
export function useAccount(): Account {
  const account = useContext(AccountContext);
  if (account === null) {
    throw new Error('useAccount() needs the AccountGate around it.');
  }

  return account;
}
