import { authenticatedFetch } from './account-api';
import type { BoardRole } from './board-api';

export type InviteRole = 'EDITOR' | 'VIEWER';
export type BoardsList = { boardId: string; name: string; role: BoardRole }[];
export type IncomingInvite = {
  invitationId: string; boardName: string; role: InviteRole; expiresAt: string;
};
export type OutgoingInvite = {
  invitationId: string; username: string | null; role: InviteRole; expiresAt: string;
};
export type BoardMember = { accountId: string; username: string; role: BoardRole };

const options: RequestInit = { credentials: 'same-origin', cache: 'no-store' };

export function boardHref(boardId: string) {
  return `/workspace/${encodeURIComponent(boardId)}`;
}

export function roleLabel(role: BoardRole) {
  return role === 'OWNER' ? 'Owner' : role === 'EDITOR' ? 'Editor' : 'Viewer';
}

export function expiryLabel(expiresAt: string) {
  return new Date(expiresAt).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' });
}

async function read<T>(path: string, signal?: AbortSignal): Promise<T> {
  const response = await authenticatedFetch(path, { ...options, signal });
  if (!response.ok) throw new Error(response.status === 403 ? 'Only the board owner can manage access.' : 'Could not load this page.');
  return response.json();
}

async function write(path: string, method: string, body?: unknown) {
  const token = await fetch('/auth/csrf', options);
  const csrf = token.headers.get('X-CSRF-TOKEN');
  if (!token.ok || !csrf) throw new Error('Could not prepare a secure request.');
  const response = await authenticatedFetch(path, { ...options, method,
    headers: { 'X-CSRF-TOKEN': csrf, ...(body !== undefined && { 'Content-Type': 'application/json' }) },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return response;
}

export const listBoards = (signal?: AbortSignal) => read<BoardsList>('/boards', signal);
export const listIncoming = (signal?: AbortSignal) => read<IncomingInvite[]>('/boards/invitations', signal);

export async function createBoard(name: string): Promise<{ boardId: string }> {
  const response = await write('/boards', 'POST', { name });
  if (!response.ok) throw new Error(response.status === 400 ? 'Enter a board name of 1–80 characters.' : 'Could not create the board.');
  return response.json();
}

export async function acceptInvite(id: string): Promise<{ boardId: string }> {
  const response = await write(`/boards/invitations/${encodeURIComponent(id)}/accept`, 'POST');
  if (!response.ok) throw new Error('This invitation is unavailable.');
  return response.json();
}

export async function redeemLink(code: string): Promise<{ boardId: string }> {
  const response = await write('/boards/invitations/redeem', 'POST', { code });
  if (!response.ok) throw new Error('This share link is unavailable.');
  return response.json();
}

export function boardManagement(boardId: string) {
  const path = `/boards/${encodeURIComponent(boardId)}`;
  async function memberChange(accountId: string, method: 'PATCH' | 'DELETE', role?: InviteRole) {
    const response = await write(`${path}/members/${encodeURIComponent(accountId)}`, method, role && { role });
    if (!response.ok) throw new Error('Could not change this membership.');
  }
  return {
    members: (signal?: AbortSignal) => read<BoardMember[]>(`${path}/members`, signal),
    invites: (signal?: AbortSignal) => read<OutgoingInvite[]>(`${path}/invitations`, signal),
    async invite(role: InviteRole, username?: string): Promise<{ invitationId: string; code: string | null }> {
      const response = await write(`${path}/invitations`, 'POST', {
        kind: username === undefined ? 'LINK' : 'USERNAME', username, role,
      });
      if (!response.ok) throw new Error(response.status === 404 ? 'That username was not found.' : 'Could not create the invitation.');
      return response.json();
    },
    changeRole: (accountId: string, role: InviteRole) => memberChange(accountId, 'PATCH', role),
    remove: (accountId: string) => memberChange(accountId, 'DELETE'),
    async revoke(invitationId: string) {
      const response = await write(`${path}/invitations/${encodeURIComponent(invitationId)}`, 'DELETE');
      if (!response.ok) throw new Error('Could not revoke this invitation.');
    },
  };
}
