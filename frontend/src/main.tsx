import '@fontsource/inter/latin-400.css';
import '@fontsource/inter/latin-600.css';
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { AccountEntry } from './AccountEntry';
import './workspace.css';

const workspace = window.location.pathname.match(/^\/workspace\/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})(\/manage)?\/?$/i);
createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <AccountEntry boardId={workspace?.[1]?.toLowerCase()} manage={Boolean(workspace?.[2])}
      join={window.location.pathname === '/join'} />
  </StrictMode>,
);
