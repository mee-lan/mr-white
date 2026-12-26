import { useLayoutEffect, useRef, useState } from 'react';
import type { Point } from './board-api';

export const boardTextFont = 'Inter, sans-serif';
export const boardTextSize = 24;

export function BoardTextEditor({ position, viewport, scale, color, onCancel, onSave }: {
  position: Point; viewport: { width: number; height: number };
  scale: number; color: string; onCancel: () => void; onSave: (text: string) => void;
}) {
  const [text, setText] = useState('');
  const input = useRef<HTMLTextAreaElement>(null);
  const actions = useRef<HTMLDivElement>(null);

  useLayoutEffect(() => {
    input.current?.focus({ preventScroll: true });
  }, []);

  useLayoutEffect(() => {
    const field = input.current!;
    const toolbar = actions.current!;
    const maxX = viewport.width - toolbar.offsetWidth - 8;
    const maxY = viewport.height - toolbar.offsetHeight - 8;
    const below = position.y + field.offsetHeight + 6;
    const preferredY = below <= maxY ? below : position.y - toolbar.offsetHeight - 6;
    toolbar.style.left = `${Math.max(8, Math.min(position.x, maxX)) - position.x}px`;
    toolbar.style.top = `${Math.max(8, Math.min(preferredY, maxY)) - position.y}px`;
  }, [position, viewport, scale, text]);

  function save() {
    if (text.trim()) onSave(text);
  }

  return <div className="board-text-editor" style={{
    left: position.x, top: position.y, color, fontFamily: boardTextFont, fontSize: boardTextSize * scale,
  }} onPointerDown={event => event.stopPropagation()}>
    <div className="board-text-field">
      <span aria-hidden="true">{text}{'\u200b'}</span>
      <textarea ref={input} aria-label="Board text" rows={1} wrap="off" maxLength={1000}
        value={text} onChange={event => setText(event.target.value)}
        onKeyDown={event => {
          event.stopPropagation();
          if (event.nativeEvent.isComposing) return;
          if (event.key === 'Escape') {
            event.preventDefault();
            onCancel();
          } else if (event.key === 'Enter' && !event.shiftKey) {
            event.preventDefault();
            save();
          }
        }} />
    </div>
    <div ref={actions} className="board-text-actions">
      <button type="button" className="text-button" onClick={onCancel}>Cancel</button>
      <button type="button" className="text-button" onClick={save} disabled={!text.trim()}>Save text</button>
    </div>
  </div>;
}
