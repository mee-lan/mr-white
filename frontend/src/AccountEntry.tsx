import { useEffect, useState, type FormEvent } from 'react';
import { currentAccount, signIn, signOut, watchAccountChange } from './account-api';
import { BoardDirectory, JoinBoard } from './BoardDirectory';
import { ManageBoard } from './ManageBoard';
import { Workspace } from './Workspace';

export function AccountEntry({ boardId, manage, join }: { boardId?: string; manage: boolean; join: boolean }) {
  const [account, setAccount] = useState<{ username: string } | null>();
  const [version, setVersion] = useState(0);
  const [registering, setRegistering] = useState(window.location.pathname === '/register');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [theme] = useState(() => localStorage.getItem('whiteboard-theme') === 'dark' ? 'dark' : 'light');

  function recheck() {
    setAccount(undefined);
    setError('');
    setVersion(value => value + 1);
  }

  useEffect(() => watchAccountChange(recheck), []);
  useEffect(() => {
    const controller = new AbortController();
    currentAccount(controller.signal).then(
      user => { if (!controller.signal.aborted) setAccount(user); },
      () => { if (!controller.signal.aborted) setError('Could not load your account.'); },
    );
    return () => controller.abort();
  }, [version]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const fields = new FormData(event.currentTarget);
    setBusy(true);
    setError('');
    try {
      await signIn(String(fields.get('username')), String(fields.get('password')), registering);
      if (!boardId && !join) window.history.replaceState(null, '', '/');
      recheck();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not sign in.');
    } finally {
      setBusy(false);
    }
  }

  async function logout() {
    setBusy(true);
    setError('');
    try {
      await signOut();
      setRegistering(false);
      setAccount(null);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not sign out.');
    } finally {
      setBusy(false);
    }
  }

  const logoutButton = <button type="button" className="text-button account-sign-out" onClick={logout} disabled={busy}>
    Sign out
  </button>;

  if (account && boardId && !manage) {
    return <Workspace key={account.username} boardId={boardId} accountActions={logoutButton} accountError={error} />;
  }
  if (account) {
    return <main className="workspace account-entry" data-theme={theme}>
      <section className="account-panel management-panel frost">
        {join ? <JoinBoard code={window.location.hash.slice(1)} account={account.username} />
          : manage && boardId ? <ManageBoard boardId={boardId} />
          : <BoardDirectory account={account.username} signOut={logoutButton} />}
        {error && <p role="alert">{error}</p>}
      </section>
    </main>;
  }

  return (
    <main className="workspace account-entry" data-theme={theme}>
      <section className="account-panel frost">
        <h1>{registering ? 'Create an account' : 'Sign in'}</h1>
        {account === undefined ? (error
          ? <button type="button" className="text-button" onClick={recheck}>Try again</button>
          : <p role="status">Checking your sign-in…</p>) : <>
            <form onSubmit={submit}>
              <label>Username<input name="username" autoComplete="username" autoCapitalize="none" required /></label>
              <label>Password<input name="password" type="password" required
                autoComplete={registering ? 'new-password' : 'current-password'} /></label>
              <button type="submit" className="text-button" disabled={busy}>{registering ? 'Create account' : 'Sign in'}</button>
            </form>
            <button type="button" className="text-button" disabled={busy}
              onClick={() => { setRegistering(!registering); setError(''); }}>
              {registering ? 'Use an existing account' : 'Create an account'}
            </button>
          </>}
        {error && <p role="alert">{error}</p>}
      </section>
    </main>
  );
}
