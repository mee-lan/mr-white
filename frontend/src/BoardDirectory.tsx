import { useEffect, useState, type FormEvent, type ReactNode } from 'react';
import { acceptInvite, boardHref, createBoard, expiryLabel, listBoards, listIncoming, redeemLink,
  roleLabel, type BoardsList, type IncomingInvite } from './board-management-api';

export function BoardDirectory({ account, signOut }: { account: string; signOut: ReactNode }) {
  const [boards, setBoards] = useState<BoardsList>();
  const [invitations, setInvitations] = useState<IncomingInvite[]>([]);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    function load() {
      void Promise.all([listBoards(controller.signal), listIncoming(controller.signal)]).then(
        ([available, pending]) => {
          if (controller.signal.aborted) return;
          setBoards(available);
          setInvitations(pending);
        },
        () => { if (!controller.signal.aborted) setError('Could not load your boards.'); },
      );
    }
    load();
    window.addEventListener('focus', load);
    return () => {
      controller.abort();
      window.removeEventListener('focus', load);
    };
  }, []);

  async function openAfter(action: () => Promise<{ boardId: string }>) {
    setBusy(true);
    setError('');
    try {
      window.location.assign(boardHref((await action()).boardId));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not open the board.');
      setBusy(false);
    }
  }

  function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const name = String(new FormData(event.currentTarget).get('name')).trim();
    void openAfter(() => createBoard(name));
  }

  return <>
    <div className="management-heading">
      <div><h1>My boards</h1><p>Signed in as <strong>{account}</strong></p></div>
      {signOut}
    </div>
    <form onSubmit={create}>
      <label>Board name<input name="name" required maxLength={80} /></label>
      <button type="submit" className="text-button" disabled={busy}>Create board</button>
    </form>
    {boards && boards.length > 0 ? <ul className="management-list" aria-label="My boards">
      {boards.map(board => <li key={board.boardId}>
        <a href={boardHref(board.boardId)}>{board.name}</a><small>{roleLabel(board.role)}</small>
      </li>)}
    </ul> : boards && <p>No boards yet.</p>}
    {!boards && !error && <p role="status">Loading boards…</p>}
    <h2>Invitations</h2>
    {invitations.length === 0 ? <p>No pending invitations.</p> : <ul className="management-list">
      {invitations.map(invite => <li key={invite.invitationId}>
        <span>{invite.boardName}<small>{roleLabel(invite.role)} · Expires {expiryLabel(invite.expiresAt)}</small></span>
        <button type="button" className="text-button" disabled={busy}
          onClick={() => void openAfter(() => acceptInvite(invite.invitationId))}>Accept</button>
      </li>)}
    </ul>}
    {error && <p role="alert">{error}</p>}
  </>;
}

export function JoinBoard({ code, account }: { code: string; account: string }) {
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function join() {
    setBusy(true);
    try {
      const { boardId } = await redeemLink(code);
      window.location.replace(boardHref(boardId));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not join the board.');
      setBusy(false);
    }
  }

  return <>
    <h1>Join a board</h1>
    <p>Accept this invitation as <strong>{account}</strong>.</p>
    {code && <button type="button" className="text-button" disabled={busy} onClick={join}>Accept invitation</button>}
    {(error || !code) && <p role="alert">{error || 'This share link is unavailable.'}</p>}
    <a href="/">Back to my boards</a>
  </>;
}
