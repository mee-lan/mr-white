import type { TouchEvent } from 'react';

export function activateOnTouchEnd(event: TouchEvent<HTMLButtonElement>, activate: () => void) {
  const touch = event.changedTouches[0];
  const bounds = event.currentTarget.getBoundingClientRect();
  if (!touch || event.touches.length || touch.clientX < bounds.left || touch.clientX > bounds.right
    || touch.clientY < bounds.top || touch.clientY > bounds.bottom) return;
  // A tap after a canvas gesture can finish without a synthesized click.
  event.preventDefault();
  activate();
}
