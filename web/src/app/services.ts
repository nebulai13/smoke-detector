import { createApi, type Api } from '@/core/api/api';
import { createSession, type Session } from '@/core/session/session';

/** What the screens work with: the session and the typed API, sharing one session. */
export interface Services {
  session: Session;
  api: Api;
}

export interface ServicesOptions {
  /** The API root. Default: `/api/v1` on the origin of the page (HLD AD-9). */
  baseUrl?: string;
}

export function createServices(options: ServicesOptions = {}): Services {
  const where = options.baseUrl === undefined ? {} : { baseUrl: options.baseUrl };
  const session = createSession(where);
  const api = createApi({ ...where, session });

  return { session, api };
}
