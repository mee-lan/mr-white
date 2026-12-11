import { useEffect, useState, type FormEvent } from 'react';
import { currentAccount, signIn, signOut, watchAccountChange } from './account-api';
import { Workspace } from './Workspace';

const boardIdPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function AccountEntry({ boardId }: { boardId?: string }) {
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
      if (!boardId) window.history.replaceState(null, '', '/');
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

  function openBoard(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const id = String(new FormData(event.currentTarget).get('boardId')).trim();
    if (!boardIdPattern.test(id)) {
      setError('Enter a board ID in UUID format.');
      return;
    }
    window.location.assign(`/workspace/${id.toLowerCase()}`);
  }

  const logoutButton = <button type="button" className="text-button account-sign-out" onClick={logout} disabled={busy}>
    Sign out
  </button>;

  if (account && boardId) {
    return <Workspace boardId={boardId} accountActions={logoutButton} accountError={error} />;
  }

  return (
    <main className="workspace account-entry" data-theme={theme}>
      <section className="account-panel frost">
        <h1>{account ? 'Open a board' : registering ? 'Create an account' : 'Sign in'}</h1>
        {account === undefined ? (error
          ? <button type="button" className="text-button" onClick={recheck}>Try again</button>
          : <p role="status">Checking your sign-in…</p>) : account ? <>
            <p>Signed in as <strong>{account.username}</strong></p>
            <form onSubmit={openBoard}>
              <label>Board ID<input name="boardId" required /></label>
              <button type="submit" className="text-button">Open board</button>
            </form>
            {logoutButton}
          </> : <>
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
