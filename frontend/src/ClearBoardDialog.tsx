import { useLayoutEffect, useRef } from 'react';
import { activateOnTouchEnd } from './touch-activation';

type Props = { canConfirm: boolean; onDismiss: () => void; onConfirm: () => void };

export function ClearBoardDialog({ canConfirm, onDismiss, onConfirm }: Props) {
  const dialog = useRef<HTMLDialogElement>(null);
  const cancelButton = useRef<HTMLButtonElement>(null);

  useLayoutEffect(() => {
    if (dialog.current && !dialog.current.open) dialog.current.showModal();
    cancelButton.current?.focus();
  }, []);

  function cancel() { dialog.current?.close(); }

  function confirm() {
    if (!canConfirm) return;
    dialog.current?.close();
    onConfirm();
  }

  return (
    <dialog ref={dialog} className="board-dialog" aria-labelledby="clear-board-title"
      aria-describedby="clear-board-description" onClose={onDismiss}>
      <h2 id="clear-board-title">Clear board?</h2>
      <p id="clear-board-description">This clears the live board for everyone. Earlier versions remain in History.</p>
      <div className="board-dialog-actions">
        <button ref={cancelButton} type="button" className="text-button" onClick={cancel}
          onTouchEnd={event => activateOnTouchEnd(event, cancel)}>Cancel</button>
        <button type="button" className="text-button danger-button" disabled={!canConfirm} onClick={confirm}
          onTouchEnd={event => activateOnTouchEnd(event, confirm)}>Clear board</button>
      </div>
    </dialog>
  );
}
