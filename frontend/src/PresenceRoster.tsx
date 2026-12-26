import { useEffect, useState } from 'react';
import type { PresenceState } from './board-presence';

const narrowHeader = '(max-width: 600px)';

function CollaboratorBadge({ username }: { username: string }) {
  const [open, setOpen] = useState(false);
  return <span className="detail" data-open={open}>
    <button className="icon-target presence-badge" type="button" aria-label={username}
      onClick={() => setOpen(value => !value)} onBlur={() => setOpen(false)}>
      <span className="icon-surface">{username.slice(0, 2)}</span>
    </button>
    <span className="detail-text" aria-hidden="true">{username}</span>
  </span>;
}

export function PresenceRoster({ state }: { state: PresenceState }) {
  const [narrow, setNarrow] = useState(() => window.matchMedia(narrowHeader).matches);

  useEffect(() => {
    const media = window.matchMedia(narrowHeader);
    const update = () => setNarrow(media.matches);
    media.addEventListener('change', update);
    return () => media.removeEventListener('change', update);
  }, []);

  const [overflowOpen, setOverflowOpen] = useState(false);

  if (state.phase === 'connecting') return null;
  if (state.phase !== 'ready') {
    return <section className="presence-feedback" aria-label="Live collaborators">
      <p role="status">{state.phase === 'capacity' ? 'Presence is at capacity.' : 'Presence temporarily unavailable.'}</p>
    </section>;
  }

  const limit = narrow ? 1 : 3;
  const overflow = state.members.slice(limit);
  return <section className="presence-badges" aria-label="Live collaborators">
    {state.members.slice(0, limit).map(member => <CollaboratorBadge key={member.accountId} username={member.username} />)}
    {overflow.length > 0 && <details className="presence-overflow" onToggle={event => setOverflowOpen(event.currentTarget.open)} onBlur={event => {
      if (!event.currentTarget.contains(event.relatedTarget)) event.currentTarget.open = false;
    }} onKeyDown={event => {
      if (event.key === 'Escape') {
        event.stopPropagation();
        event.currentTarget.open = false;
        event.currentTarget.querySelector('summary')?.focus();
      }
    }}>
      <summary className="icon-target presence-badge" role="button" aria-expanded={overflowOpen}
        aria-label={`${overflow.length} more collaborator${overflow.length === 1 ? '' : 's'}`}>
        <span className="icon-surface">+{overflow.length}</span>
      </summary>
      <ul>{overflow.map(member => <li key={member.accountId}>{member.username}</li>)}</ul>
    </details>}
  </section>;
}
