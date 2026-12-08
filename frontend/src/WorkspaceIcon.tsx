const glyphs = {
  hand: 'M8 13V5a2 2 0 0 1 4 0V3a2 2 0 0 1 4 0v2a2 2 0 0 1 4 0v5a2 2 0 0 1 4 0v5a7 7 0 0 1-7 7h-2a7 7 0 0 1-5-2l-6-6a2 2 0 0 1 3-3l1 2m4-8v6m4-6v6m4-1v3',
  reset: 'M9 4H5a1 1 0 0 0-1 1v4M15 4h4a1 1 0 0 1 1 1v4M20 15v4a1 1 0 0 1-1 1h-4M9 20H5a1 1 0 0 1-1-1v-4M10 12h4m-2-2v4',
  clear: 'M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 10v7m4-7v7',
  fork: 'M6 9v6m12-6v1a5 5 0 0 1-5 5H6m-2-8a2 2 0 1 0 4 0 2 2 0 1 0-4 0m12 0a2 2 0 1 0 4 0 2 2 0 1 0-4 0M4 17a2 2 0 1 0 4 0 2 2 0 1 0-4 0',
};

export function WorkspaceIcon({ name }: { name: keyof typeof glyphs }) {
  return (
    <svg width="20" height="20" viewBox={name === 'hand' ? '1 -1 26 26' : '0 0 24 24'}
      aria-hidden="true" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
      <path d={glyphs[name]} />
    </svg>
  );
}
