import type { PresenceState } from './board-presence';

export function PresenceRoster({ state }: { state: PresenceState }) {
  if (state.phase === 'connecting') return null;
  return (
    <section className="presence-roster frost" aria-label="Live collaborators">
      <h2>Live collaborators</h2>
      {state.phase === 'ready' ? (
        <ul tabIndex={state.members.length > 5 ? 0 : undefined}>
          {state.members.map(member => <li key={member.accountId} title={member.username}>{member.username}</li>)}
        </ul>
      ) : (
        <p role="status">{state.phase === 'capacity' ? 'Presence is at capacity.' : 'Presence temporarily unavailable.'}</p>
      )}
    </section>
  );
}
