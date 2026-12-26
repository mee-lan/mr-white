const glyphs = {
  undo: 'm9 5-5 5 5 5m-5-5h9a6 6 0 0 1 6 6v3',
  redo: 'm15 5 5 5-5 5m5-5h-9a6 6 0 0 0-6 6v3',
  rectangle: 'M4 5h16v14H4z',
  diamond: 'm12 4 8 8-8 8-8-8Z',
  ellipse: 'M20 12a8 6 0 1 1-16 0 8 6 0 1 1 16 0z',
  text: 'M5 7V4h14v3m-7-3v16m-4 0h8',
  select: 'm5 3 14 9-7 1-3 7z',
  more: 'M5 12h.01M12 12h.01M19 12h.01',
  rotate: 'M4 11a8 8 0 1 1 2 6M4 5v6h6',
  zoomIn: 'M11 5a6 6 0 1 0 0 12 6 6 0 0 0 0-12zm4 10 5 5m-12-9h6m-3-3v6',
  zoomOut: 'M11 5a6 6 0 1 0 0 12 6 6 0 0 0 0-12zm4 10 5 5m-12-9h6',
  hand: 'M8 13V5a2 2 0 0 1 4 0V3a2 2 0 0 1 4 0v2a2 2 0 0 1 4 0v5a2 2 0 0 1 4 0v5a7 7 0 0 1-7 7h-2a7 7 0 0 1-5-2l-6-6a2 2 0 0 1 3-3l1 2m4-8v6m4-6v6m4-1v3',
  reset: 'M9 4H5a1 1 0 0 0-1 1v4M15 4h4a1 1 0 0 1 1 1v4M20 15v4a1 1 0 0 1-1 1h-4M9 20H5a1 1 0 0 1-1-1v-4M10 12h4m-2-2v4',
  clear: 'M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 10v7m4-7v7',
  fork: 'M6 9v6m12-6v1a5 5 0 0 1-5 5H6m-2-8a2 2 0 1 0 4 0 2 2 0 1 0-4 0m12 0a2 2 0 1 0 4 0 2 2 0 1 0-4 0M4 17a2 2 0 1 0 4 0 2 2 0 1 0-4 0',
};

export function WorkspaceIcon({ name }: { name: keyof typeof glyphs }) {
  return (
    <svg width="20" height="20" viewBox={name === 'hand' ? '1 -1 26 26' : '0 0 24 24'}
      aria-hidden="true" fill="none" stroke="currentColor" strokeWidth={name === 'more' ? 3 : 1.8}
      strokeLinecap="round" strokeLinejoin="round">
      <path d={glyphs[name]} />
    </svg>
  );
}
