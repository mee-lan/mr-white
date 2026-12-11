const csrfHeader = 'X-CSRF-TOKEN';
const lockName = 'whiteboard-account-session';
let refreshing: Promise<boolean> | undefined;

async function accountRequest(path: string, init?: RequestInit) {
  return fetch(`/auth/${path}`, { credentials: 'same-origin', cache: 'no-store', ...init });
}

async function accountPost(path: string, body?: { username: string; password: string }) {
  const bootstrap = await accountRequest('csrf');
  const csrf = bootstrap.headers.get(csrfHeader);
  if (!bootstrap.ok || !csrf) throw new Error('Could not prepare a secure request');
  return accountRequest(path, {
    method: 'POST',
    headers: { [csrfHeader]: csrf, ...(body && { 'Content-Type': 'application/json' }) },
    body: body && JSON.stringify(body),
  });
}

function withSessionLock<T>(action: () => Promise<T>): Promise<T> {
  return navigator.locks ? navigator.locks.request(lockName, action) : action();
}

function announceAccountChange() {
  // Notify other tabs so they can discard state owned by the previous account.
  const channel = new BroadcastChannel(lockName);
  channel.postMessage(null);
  channel.close();
}

export function watchAccountChange(refresh: () => void) {
  const channel = new BroadcastChannel(lockName);
  channel.onmessage = refresh;
  window.addEventListener('whiteboard-session-ended', refresh);
  return () => {
    channel.close();
    window.removeEventListener('whiteboard-session-ended', refresh);
  };
}

async function refreshSession() {
  if (!refreshing) {
    refreshing = withSessionLock(async () => {
      // Another tab may already have renewed the shared cookies while this tab waited.
      const current = await accountRequest('me');
      if (current.ok) return true;
      if (current.status !== 401) throw new Error('Could not check your account');
      const renewed = await accountPost('refresh');
      if (renewed.ok) return true;
      if (renewed.status === 401) return false;
      throw new Error('Could not renew your sign-in');
    }).finally(() => { refreshing = undefined; });
  }
  return refreshing;
}

export async function authenticatedFetch(url: string, init: RequestInit, notifyExpiration = true) {
  const first = await fetch(url, init);
  if (first.status !== 401) return first;
  if (init.signal?.aborted) return first;
  if (!await refreshSession()) {
    if (notifyExpiration) window.dispatchEvent(new Event('whiteboard-session-ended'));
    return first;
  }
  // The security filter rejected the first request before it could change board state.
  return fetch(url, init);
}

export async function currentAccount(signal: AbortSignal): Promise<{ username: string } | null> {
  const response = await authenticatedFetch('/auth/me', { credentials: 'same-origin', cache: 'no-store', signal }, false);
  if (response.status === 401) return null;
  if (!response.ok) throw new Error('Could not open your account');
  return response.json();
}

export function signIn(username: string, password: string, registering: boolean) {
  return withSessionLock(async () => {
    if (registering) {
      const created = await accountPost('register', { username, password });
      if (created.status === 409) throw new Error('That username is unavailable.');
      if (created.status === 400) throw new Error('Use 3–32 lowercase username characters and a unique passphrase of 15–128 characters.');
      if (!created.ok) throw new Error('Could not create your account.');
    }
    const response = await accountPost('login', { username, password });
    if (response.status === 401) throw new Error('The username or password is incorrect.');
    if (!response.ok) throw new Error('Could not sign in.');
    announceAccountChange();
  });
}

export function signOut() {
  return withSessionLock(async () => {
    const response = await accountPost('logout');
    if (!response.ok) throw new Error('Could not sign out. Try again.');
    announceAccountChange();
  });
}
