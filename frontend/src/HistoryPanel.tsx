import { useLayoutEffect, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';

type Props = {
  latest: number;
  clearSequences: readonly number[];
  viewing?: number;
  loading?: number;
  disabled: boolean;
  onSelect: (sequence: number) => void;
  children?: ReactNode;
};

export function HistoryPanel({ latest, clearSequences, viewing, loading, disabled, onSelect, children }: Props) {
  const buttons = useRef(new Map<number, HTMLButtonElement>());
  const initial = useRef(viewing ?? latest);
  const [tabStop, setTabStop] = useState(initial.current);
  const clears = new Set(clearSequences);

  useLayoutEffect(() => {
    buttons.current.get(initial.current)?.focus();
  }, []);

  function navigate(event: KeyboardEvent<HTMLButtonElement>, sequence: number) {
    const target = event.key === 'ArrowDown' ? Math.max(0, sequence - 1)
      : event.key === 'ArrowUp' ? Math.min(latest, sequence + 1)
      : event.key === 'Home' ? latest
      : event.key === 'End' ? 0 : null;
    if (target === null) return;
    event.preventDefault();
    buttons.current.get(target)?.focus();
  }

  return (
    <section id="board-history" aria-labelledby="board-history-title" className="history-panel frost">
      <h2 id="board-history-title">History</h2>
      <ol>
        {Array.from({ length: latest + 1 }, (_, index) => {
          const sequence = latest - index;
          const name = sequence === 0 ? 'Board created' : clears.has(sequence) ? 'Board cleared' : 'Stroke added';
          const live = sequence === latest;
          const selected = sequence === viewing;
          const status = [live && 'Live', selected && 'Viewing', sequence === loading && 'Loading'].filter(Boolean);
          return (
            <li key={sequence} data-head={live} data-viewing={selected}>
              <span className="history-marker" aria-hidden="true" />
              <button type="button" ref={node => {
                if (node) buttons.current.set(sequence, node);
                else buttons.current.delete(sequence);
              }} tabIndex={sequence === Math.min(tabStop, latest) ? 0 : -1}
                aria-label={`Version ${sequence}, ${[name, ...status].join(', ')}`}
                aria-pressed={selected} aria-disabled={disabled}
                title={`Version ${sequence}`}
                onFocus={() => setTabStop(sequence)} onKeyDown={event => navigate(event, sequence)}
                onClick={() => { if (!disabled) onSelect(sequence); }}>
                <strong>{name}</strong>
                <span>{status.length ? status.join(' · ') : `Version ${sequence}`}</span>
              </button>
            </li>
          );
        })}
      </ol>
      {children}
    </section>
  );
}
