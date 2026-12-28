// Wires the tree, editor, secrets panel and tabs together on the workspace page.
import { SkillTreeView } from './tree.js';
import { SkillEditor } from './editor.js';
import { SecretsPanel } from './secrets.js';
import { initManage } from './manage.js';
import { toast, wireCopyButtons } from './ui.js';

const root = document.getElementById('workspace');
const treeId = Number(root.dataset.treeId);
const access = root.dataset.access;
const readOnly = access === 'READ';

// ---------- tabs
const tabs = [...document.querySelectorAll('[role="tab"]')];
function showTab(id) {
  for (const t of tabs) {
    const active = t.id === id;
    t.setAttribute('aria-selected', String(active));
    t.tabIndex = active ? 0 : -1;
    document.getElementById(t.getAttribute('aria-controls')).hidden = !active;
  }
  if (id === 'tab-editor') editor.cm.refresh();
}
tabs.forEach((t, i) => {
  t.addEventListener('click', () => showTab(t.id));
  t.addEventListener('keydown', (e) => {
    const d = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
    if (!d) return;
    const next = tabs[(i + d + tabs.length) % tabs.length];
    next.focus();
    showTab(next.id);
  });
});

// ---------- modules
const secrets = new SecretsPanel({
  treeId,
  onChange: () => editor.refreshSecretWarnings(),
});

const editor = new SkillEditor({
  readOnly,
  // Only owners can list secrets, so others get no missing-secret warnings.
  getSecretNames: () => (access === 'OWNER' ? secrets.names() : null),
  onSaved: () => {},
  onManageSecrets: (name) => {
    showTab('tab-secrets');
    secrets.focusNew(name);
  },
});

const tree = new SkillTreeView({
  readOnly,
  treeId,
  container: document.getElementById('tree'),
  stats: document.getElementById('tree-stats'),
  onOpen: async (node) => {
    const ok = await editor.open(node.id);
    if (ok) showTab('tab-editor');
    return ok;
  },
  // A rename or move of any ancestor changes the open skill's path, so re-read it from the tree.
  onRenamed: () => editor.skill && editor.updateMeta(tree.get(editor.skill.id)),
  onDeleted: (ids) => {
    if (editor.skill && ids.has(editor.skill.id)) {
      editor.cleanGeneration = null;
      editor.close();
      tree.setOpenSkill(null);
    }
  },
});

document.getElementById('new-skill').addEventListener('click', () => tree.create('SKILL'));
document.getElementById('new-folder').addEventListener('click', () => tree.create('FOLDER'));
document.getElementById('expand-all').addEventListener('click', () => tree.expandAll());
document.getElementById('collapse-all').addEventListener('click', () => tree.collapseAll());

const filter = document.getElementById('tree-filter');
let filterTimer;
filter.addEventListener('input', () => {
  clearTimeout(filterTimer);
  filterTimer = setTimeout(() => tree.setFilter(filter.value), 120);
});
filter.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') {
    filter.value = '';
    tree.setFilter('');
    document.getElementById('tree').focus();
  } else if (e.key === 'ArrowDown') {
    e.preventDefault();
    document.getElementById('tree').focus();
  }
});
document.addEventListener('keydown', (e) => {
  const typing = e.target.closest('input, textarea, select, [contenteditable], .CodeMirror');
  if (e.key === '/' && !typing) {
    e.preventDefault();
    filter.focus();
  }
});

// ---------- connect tab
const mcpUrl = `${location.origin}/mcp`;
document.getElementById('mcp-url').textContent = mcpUrl;
document.getElementById('mcp-config').textContent = JSON.stringify({
  mcpServers: {
    skilltree: { type: 'http', url: mcpUrl, headers: { Authorization: 'Bearer <your st_ token>' } },
  },
}, null, 2);
wireCopyButtons();

initManage({ treeId, access, onImported: () => tree.load() });

// ---------- start
(async () => {
  try {
    await Promise.all([tree.load(), access === 'OWNER' ? secrets.load() : null]);
  } catch (e) {
    toast(e.message, 'error', 8000);
    return;
  }
  const m = location.hash.match(/^#skill-(\d+)$/);
  if (m && tree.get(Number(m[1]))) {
    await tree.activate(Number(m[1]));
  }
})();
