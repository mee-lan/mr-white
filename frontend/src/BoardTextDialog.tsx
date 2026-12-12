import { useLayoutEffect, useRef, useState, type FormEvent } from 'react';

export function BoardTextDialog({ onCancel, onSubmit }: { onCancel: () => void; onSubmit: (text: string) => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const input = useRef<HTMLInputElement>(null);
  const [text, setText] = useState('');

  useLayoutEffect(() => {
    if (!dialog.current?.open) dialog.current?.showModal();
    input.current?.focus();
  }, []);

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (text.trim()) onSubmit(text.trim());
  }

  return <dialog className="board-dialog" ref={dialog} aria-labelledby="board-text-title" onClose={onCancel}>
    <h2 id="board-text-title">Place text</h2>
    <form onSubmit={submit}>
      <label className="board-text-input">Board text
        <input ref={input} maxLength={1000} value={text} required onChange={event => setText(event.target.value)} />
      </label>
      <div className="board-dialog-actions">
        <button type="button" className="text-button" onClick={() => dialog.current?.close()}>Cancel</button>
        <button type="submit" className="text-button" disabled={!text.trim()}>Place text</button>
      </div>
    </form>
  </dialog>;
}
