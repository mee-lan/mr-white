import { useLayoutEffect, useRef } from 'react';
import { activateOnTouchEnd } from './touch-activation';

export type ForkPhase = 'confirm' | 'submitting' | 'rejected' | 'unconfirmed';

type Props = {
  boardName: string;
  sequence: number;
  phase: ForkPhase;
  canConfirm: boolean;
  onDismiss: () => void;
  onConfirm: () => void;
};

export function ForkBoardDialog({ boardName, sequence, phase, canConfirm, onDismiss, onConfirm }: Props) {
  const dialog = useRef<HTMLDialogElement>(null);
  const dismiss = useRef<HTMLButtonElement>(null);
  const status = useRef<HTMLParagraphElement>(null);
  const submitting = phase === 'submitting';
  const unconfirmed = phase === 'unconfirmed';
  const message = submitting ? 'Creating fork…' : unconfirmed
    ? 'A fork may have been created. Creating another fork could make a duplicate.'
    : phase === 'rejected' ? 'The fork could not be created. You can try again or return to History.' : '';

  useLayoutEffect(() => {
    if (dialog.current && !dialog.current.open) dialog.current.showModal();
  }, []);

  useLayoutEffect(() => {
    if (submitting) status.current?.focus();
    else dismiss.current?.focus();
  }, [phase, submitting]);

  function close() { if (!submitting) dialog.current?.close(); }

  return (
    <dialog ref={dialog} className="board-dialog" aria-labelledby="fork-title" aria-describedby="fork-description"
      onClose={onDismiss} onCancel={event => { if (submitting) event.preventDefault(); }}>
      <h2 id="fork-title">Fork this version?</h2>
      <p id="fork-description">Create an independent board from version {sequence} of {boardName}.</p>
      {message && <p ref={status} role="status" tabIndex={-1}>{message}</p>}
      <div className="board-dialog-actions">
        <button ref={dismiss} type="button" className="text-button" disabled={submitting} onClick={close}
          onTouchEnd={event => activateOnTouchEnd(event, close)}>{unconfirmed ? 'Back to history' : 'Cancel'}</button>
        {!unconfirmed && <button type="button" className="text-button primary-button" disabled={!canConfirm || submitting}
          onClick={onConfirm} onTouchEnd={event => activateOnTouchEnd(event, onConfirm)}>
          {phase === 'rejected' ? 'Try again' : 'Create fork'}
        </button>}
      </div>
    </dialog>
  );
}
