// Manage tab: import and export, Git sync and sharing. Also the secret audit list on the Secrets tab.
import { api } from './api.js';
import { el, toast, confirmDialog } from './ui.js';

const $ = (id) => document.getElementById(id);

function summary(r) {
  return `${r.created} created, ${r.updated} updated, ${r.skipped} unchanged`;
}

async function upload(url, file) {
  const headers = { 'Content-Type': 'application/zip' };
  const token = document.querySelector('meta[name="_csrf"]')?.content;
  const header = document.querySelector('meta[name="_csrf_header"]')?.content;
  if (token && header) headers[header] = token;
  const res = await fetch(url, { method: 'POST', headers, credentials: 'same-origin', body: file });
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new Error(data?.detail || `Upload failed (${res.status})`);
  return data;
}

export function initManage({ treeId, access, onImported }) {
  const run = async (what, action) => {
    try {
      const result = await action();
      toast(`${what}: ${summary(result)}`, 'success', 6000);
      await onImported();
    } catch (e) {
      toast(e.message, 'error', 8000);
    }
  };

  $('import-form')?.addEventListener('submit', (e) => {
    e.preventDefault();
    const file = $('import-file').files[0];
    if (!file) return;
    run('Import', () => upload(`/api/trees/${treeId}/import?overwrite=${$('import-overwrite').checked}`, file));
  });
  $('import-built-ins')?.addEventListener('click',
    () => run('Built-in skills', () => api('POST', `/api/trees/${treeId}/import-built-ins`)));
  $('git-form')?.addEventListener('submit', async (e) => {
    e.preventDefault();
    if (!await confirmDialog('Sync from Git?', 'Skills with the same path are replaced. Earlier versions stay in History.',
      { confirmText: 'Sync' })) return;
    const form = new FormData(e.target);
    run('Git sync', () => api('POST', `/api/trees/${treeId}/git-sync`, Object.fromEntries(form)));
  });

  if (access !== 'OWNER') return;

  const list = async () => {
    const shares = await api('GET', `/api/trees/${treeId}/shares`);
    $('shares').replaceChildren(...shares.map((s) => el('li', {},
      el('span', { text: `${s.username} (${s.role === 'WRITE' ? 'can edit' : 'read only'}) ` }),
      el('button', {
        type: 'button', class: 'small danger', text: 'Remove', 'aria-label': `Stop sharing with ${s.username}`,
        onclick: async () => {
          try {
            await api('DELETE', `/api/trees/${treeId}/shares/${encodeURIComponent(s.username)}`);
            await list();
          } catch (err) {
            toast(err.message, 'error');
          }
        },
      }))));
  };
  $('share-form').addEventListener('submit', async (e) => {
    e.preventDefault();
    const { username, role } = Object.fromEntries(new FormData(e.target));
    try {
      await api('PUT', `/api/trees/${treeId}/shares/${encodeURIComponent(username.trim())}`, { role });
      e.target.reset();
      await list();
    } catch (err) {
      toast(err.message, 'error');
    }
  });

  const audit = async () => {
    const rows = await api('GET', `/api/trees/${treeId}/audit`);
    const fmt = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
    $('audit-rows').replaceChildren(...rows.map((r) => el('tr', {},
      el('td', { text: fmt.format(new Date(r.createdAt)) }),
      el('td', { text: r.username }),
      el('td', { text: r.action }),
      el('td', {}, el('code', { text: r.secretName })),
      el('td', { text: r.via }))));
  };
  $('tab-secrets').addEventListener('click', () => audit().catch((e) => toast(e.message, 'error')));
  list().catch((e) => toast(e.message, 'error'));
}
