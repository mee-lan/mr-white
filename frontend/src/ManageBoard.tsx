import { useEffect, useState, type FormEvent } from 'react';
import { boardHref, boardManagement, expiryLabel, roleLabel,
  type BoardMember, type InviteRole, type OutgoingInvite } from './board-management-api';

export function ManageBoard({ boardId }: { boardId: string }) {
  const [members, setMembers] = useState<BoardMember[]>();
  const [invites, setInvites] = useState<OutgoingInvite[]>([]);
  const [role, setRole] = useState<InviteRole>('VIEWER');
  const [username, setUsername] = useState('');
  const [link, setLink] = useState<{ id: string; url: string }>();
  const [error, setError] = useState('');
  const [status, setStatus] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    void refresh(controller.signal).catch(failure => {
      if (!controller.signal.aborted) setError(failure.message);
    });
    return () => controller.abort();
  }, [boardId]);

  async function refresh(signal?: AbortSignal) {
    const api = boardManagement(boardId);
    const [currentMembers, pendingInvites] = await Promise.all([api.members(signal), api.invites(signal)]);
    if (signal?.aborted) return;
    setMembers(currentMembers);
    setInvites(pendingInvites);
  }

  async function change(action: (api: ReturnType<typeof boardManagement>) => Promise<void>, message: string) {
    setBusy(true);
    setStatus('');
    setError('');
    try {
      await action(boardManagement(boardId));
      await refresh();
      setStatus(message);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : 'Could not update access.');
    } finally {
      setBusy(false);
    }
  }

  function inviteByUsername(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    void change(async api => {
      await api.invite(role, username.trim());
      setUsername('');
    }, 'Invitation sent.');
  }

  function share() {
    void change(async api => {
      const { invitationId, code } = await api.invite(role);
      setLink({ id: invitationId, url: `${window.location.origin}/join#${code}` });
    }, 'Share link created.');
  }

  async function copy() {
    if (!link) return;
    try {
      await navigator.clipboard.writeText(link.url);
      setStatus('Link copied.');
    } catch {
      setError('Select and copy the link from the field.');
    }
  }

  return <>
    <a href={boardHref(boardId)}>Back to board</a>
    <h1>Manage access</h1>
    {members ? <>
      <h2>Members</h2>
      <ul className="management-list">
        {members.map(member => <li key={member.accountId}>
          <span>{member.username}<small>{roleLabel(member.role)}</small></span>
          {member.role !== 'OWNER' && <div className="management-actions">
            <select aria-label={`Role for ${member.username}`} value={member.role} disabled={busy}
              onChange={event => {
                const selected = event.currentTarget.value as InviteRole;
                void change(api => api.changeRole(member.accountId, selected), 'Role updated.');
              }}>
              <option value="EDITOR">Editor</option><option value="VIEWER">Viewer</option>
            </select>
            <button type="button" className="text-button" aria-label={`Remove ${member.username}`} disabled={busy}
              onClick={() => void change(api => api.remove(member.accountId), 'Member removed.')}>Remove</button>
          </div>}
        </li>)}
      </ul>
      <h2>Invite someone</h2>
      <label>Invitation role<select value={role} disabled={busy} onChange={event => setRole(event.target.value as InviteRole)}>
        <option value="VIEWER">Viewer</option><option value="EDITOR">Editor</option>
      </select></label>
      <form onSubmit={inviteByUsername}>
        <label>Username<input value={username} onChange={event => setUsername(event.target.value)} required maxLength={128} /></label>
        <button type="submit" className="text-button" disabled={busy}>Send invitation</button>
      </form>
      <button type="button" className="text-button" disabled={busy} onClick={share}>Create share link</button>
      {link && <div className="management-actions">
        <label>Share link<input value={link.url} readOnly onFocus={event => event.target.select()} /></label>
        <button type="button" className="text-button" onClick={copy}>Copy link</button>
      </div>}
      <h2>Pending invitations</h2>
      {invites.length === 0 ? <p>No pending invitations.</p> : <ul className="management-list">
        {invites.map(invite => <li key={invite.invitationId}>
          <span>{invite.username ?? 'Share link'}<small>{roleLabel(invite.role)} · Expires {expiryLabel(invite.expiresAt)}</small></span>
          <button type="button" className="text-button" disabled={busy}
            onClick={() => void change(async api => {
              await api.revoke(invite.invitationId);
              if (link?.id === invite.invitationId) setLink(undefined);
            }, 'Invitation revoked.')}>Revoke</button>
        </li>)}
      </ul>}
    </> : !error && <p role="status">Loading access…</p>}
    {status && <p role="status">{status}</p>}
    {error && <p role="alert">{error}</p>}
  </>;
}
