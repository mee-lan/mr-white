import '@fontsource/inter/latin-400.css';
import '@fontsource/inter/latin-600.css';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { Workspace } from './Workspace';
import './workspace.css';

const workspace = window.location.pathname.match(/^\/workspace\/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})\/?$/i);
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    {workspace ? <Workspace boardId={workspace[1].toLowerCase()} />
      : <main className="workspace" data-theme="light"><h1 className="board-hint">Board not found</h1></main>}
  </StrictMode>,
);
