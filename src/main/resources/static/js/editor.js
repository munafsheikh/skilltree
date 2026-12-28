// Skill file editor: EasyMDE (CodeMirror 5) with save, undo/redo, dirty tracking, conflict handling,
// revision history and secret references.
import { api } from './api.js';
import { el, toast, choiceDialog, diffDialog } from './ui.js';

const SECRET_RE = /\$\{\{\s*secrets\.([A-Z][A-Z0-9_]*)\s*\}\}/g;

export class SkillEditor {
  constructor({ getSecretNames, onSaved, onManageSecrets, readOnly = false }) {
    this.readOnly = readOnly;
    this.getSecretNames = getSecretNames;
    this.onSaved = onSaved;
    this.onManageSecrets = onManageSecrets;
    this.skill = null;
    this.cleanGeneration = null;
    this.saving = false;

    this.wrap = document.getElementById('editor-wrap');
    this.empty = document.getElementById('editor-empty');
    this.pathEl = document.getElementById('editor-path');
    this.statusEl = document.getElementById('editor-status');
    this.warnEl = document.getElementById('secret-warning');
    this.btnSave = document.getElementById('btn-save');
    this.btnUndo = document.getElementById('btn-undo');
    this.btnRedo = document.getElementById('btn-redo');
    this.btnSecret = document.getElementById('btn-secret');
    this.btnHistory = document.getElementById('btn-history');
    this.secretMenu = document.getElementById('secret-menu');
    this.historyMenu = document.getElementById('history-menu');

    this.mde = new window.EasyMDE({
      element: document.getElementById('editor'),
      autoDownloadFontAwesome: false,
      spellChecker: false,
      nativeSpellcheck: true,
      forceSync: false,
      autofocus: false,
      tabSize: 2,
      indentWithTabs: false,
      lineNumbers: true,
      minHeight: '0px',
      placeholder: 'Write the skill in Markdown. Start with YAML frontmatter (name, description, tags).',
      status: ['lines', 'words', 'cursor'],
      toolbar: ['bold', 'italic', 'heading', '|', 'code', 'quote', 'unordered-list', 'ordered-list', '|',
        'link', 'table', 'horizontal-rule', '|', 'preview', 'side-by-side', 'fullscreen'],
      // Show YAML frontmatter as a code block in the preview instead of a stray horizontal rule.
      previewRender: (text) => this.mde.markdown(
        text.replace(/^---\r?\n([\s\S]*?)\r?\n---\r?\n/, (_, yaml) => `\`\`\`yaml\n${yaml}\n\`\`\`\n`)),
      renderingConfig: {
        sanitizerFunction: (html) => window.DOMPurify.sanitize(html),
        codeSyntaxHighlighting: false,
      },
      sideBySideFullscreen: false,
      shortcuts: { toggleSideBySide: null, toggleFullScreen: null },
    });
    this.cm = this.mde.codemirror;
    if (readOnly) {
      this.cm.setOption('readOnly', true);
      for (const b of [this.btnSave, this.btnUndo, this.btnRedo, this.btnSecret]) b.hidden = true;
    }
    new ResizeObserver(() => this.cm.refresh()).observe(this.wrap);
    this.cm.addOverlay({
      token(stream) {
        if (stream.match(/\$\{\{\s*secrets\.[A-Z][A-Z0-9_]*\s*\}\}/)) return 'secret-ref';
        while (stream.next() != null && !stream.match(/\$\{\{/, false)) { /* skip */ }
        return null;
      },
    });
    const save = () => {
      this.save();
    };
    this.cm.addKeyMap({ 'Ctrl-S': save, 'Cmd-S': save, 'Shift-Ctrl-Z': 'redo', 'Shift-Cmd-Z': 'redo' });
    let warnTimer;
    this.cm.on('changes', () => {
      this.#refreshState();
      clearTimeout(warnTimer);
      warnTimer = setTimeout(() => this.refreshSecretWarnings(), 300);
    });

    this.btnSave.addEventListener('click', save);
    this.btnUndo.addEventListener('click', () => {
      this.cm.undo();
      this.cm.focus();
    });
    this.btnRedo.addEventListener('click', () => {
      this.cm.redo();
      this.cm.focus();
    });
    this.btnSecret.addEventListener('click', (e) => {
      e.stopPropagation();
      this.#toggleMenu(this.secretMenu, this.btnSecret, () => this.#buildSecretMenu());
    });
    this.btnHistory.addEventListener('click', (e) => {
      e.stopPropagation();
      this.#toggleMenu(this.historyMenu, this.btnHistory, () => this.#buildHistoryMenu());
    });
    document.addEventListener('click', (e) => {
      for (const [menu, btn] of [[this.secretMenu, this.btnSecret], [this.historyMenu, this.btnHistory]]) {
        if (!menu.hidden && !menu.contains(e.target)) this.#closeMenu(menu, btn);
      }
    });
    document.addEventListener('keydown', (e) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's' && this.skill) {
        e.preventDefault();
        this.save();
      }
    });
    window.addEventListener('beforeunload', (e) => {
      if (this.isDirty()) {
        e.preventDefault();
        e.returnValue = '';
      }
    });
  }

  // ---------- state

  isDirty() {
    return !!this.skill && this.cleanGeneration !== null && !this.cm.isClean(this.cleanGeneration);
  }

  #setStatus(text, kind) {
    this.statusEl.textContent = text;
    this.statusEl.dataset.kind = kind;
  }

  #refreshState() {
    if (!this.skill) return;
    const { undo, redo } = this.cm.historySize();
    this.btnUndo.disabled = undo === 0;
    this.btnRedo.disabled = redo === 0;
    const dirty = this.isDirty();
    this.btnSave.disabled = !dirty || this.saving;
    if (!this.saving && this.statusEl.dataset.kind !== 'conflict') {
      this.#setStatus(dirty ? 'Unsaved changes' : `Saved · v${this.skill.version}`, dirty ? 'dirty' : 'clean');
    }
    document.title = `${dirty ? '● ' : ''}${this.skill.name} · skilltree`;
  }

  refreshSecretWarnings() {
    const names = this.getSecretNames();
    if (!this.skill || !names) return;
    const known = new Set(names);
    const missing = [...new Set([...this.cm.getValue().matchAll(SECRET_RE)].map((m) => m[1]))]
      .filter((n) => !known.has(n));
    if (missing.length === 0) {
      this.warnEl.hidden = true;
      return;
    }
    this.warnEl.replaceChildren(
      el('span', { text: `References ${missing.length === 1 ? 'a secret that does' : 'secrets that do'} not exist in this tree: ` }),
      ...missing.map((n) => el('code', { text: n })),
      el('button', { type: 'button', class: 'small', text: 'Add secret', onclick: () => this.onManageSecrets(missing[0]) }));
    this.warnEl.hidden = false;
  }

  // ---------- open / close

  /** Opens a skill, asking first if the current one has unsaved changes. Returns false if the user cancels. */
  async open(skillId) {
    if (this.skill?.id === skillId) return true;
    if (!await this.confirmLeave()) return false;
    let skill;
    try {
      skill = await api('GET', `/api/skills/${skillId}`);
    } catch (e) {
      toast(e.message, 'error');
      return false;
    }
    this.#show(skill);
    return true;
  }

  #show(skill) {
    this.skill = skill;
    this.empty.hidden = true;
    this.wrap.hidden = false;
    this.statusEl.dataset.kind = '';
    this.mde.value(skill.content);
    this.cm.clearHistory();
    this.cleanGeneration = this.cm.changeGeneration(true);
    this.cm.setCursor({ line: 0, ch: 0 });
    this.cm.refresh();
    this.#renderPath();
    this.#refreshState();
    this.refreshSecretWarnings();
    try {
      history.replaceState(null, '', `#skill-${skill.id}`);
    } catch { /* ignore */ }
  }

  close() {
    this.skill = null;
    this.cleanGeneration = null;
    this.wrap.hidden = true;
    this.empty.hidden = false;
    document.title = `${document.getElementById('workspace').dataset.treeName} · skilltree`;
    try {
      history.replaceState(null, '', location.pathname);
    } catch { /* ignore */ }
  }

  async confirmLeave() {
    if (!this.isDirty()) return true;
    const choice = await choiceDialog('Unsaved changes', `Save your changes to '${this.skill.name}' first?`, [
      { key: 'cancel', label: 'Keep editing' },
      { key: 'discard', label: 'Discard', kind: 'danger' },
      { key: 'save', label: 'Save', kind: 'primary', autofocus: true },
    ]);
    if (choice === 'save') return this.save();
    return choice === 'discard';
  }

  /** Keeps the breadcrumb in sync after the open skill is renamed or moved. */
  updateMeta(node) {
    if (!this.skill || node?.id !== this.skill.id) return;
    this.skill.name = node.name;
    this.skill.path = node.path;
    this.#renderPath();
    this.#refreshState();
  }

  #renderPath() {
    const parts = this.skill.path.split('/');
    this.pathEl.replaceChildren(...parts.flatMap((p, i) => [
      i ? el('span', { class: 'sep', text: '/', 'aria-hidden': 'true' }) : null,
      el('span', { class: i === parts.length - 1 ? 'current' : '', text: p }),
    ]).filter(Boolean));
  }

  // ---------- save

  async save({ force = false } = {}) {
    if (!this.skill || this.saving) return false;
    if (!force && !this.isDirty()) return true;
    this.saving = true;
    this.btnSave.disabled = true;
    this.#setStatus('Saving…', 'saving');
    const generation = this.cm.changeGeneration();
    const content = this.cm.getValue();
    try {
      const saved = await api('PUT', `/api/skills/${this.skill.id}`, { content, version: this.skill.version });
      this.skill = { ...this.skill, ...saved };
      this.cleanGeneration = generation;
      this.saving = false;
      this.statusEl.dataset.kind = '';
      this.#refreshState();
      this.onSaved?.(saved);
      toast(`Saved '${saved.name}' (v${saved.version})`, 'success', 2000);
      return true;
    } catch (e) {
      this.saving = false;
      if (e.status === 409) return this.#resolveConflict();
      this.#setStatus('Save failed', 'error');
      this.#refreshState();
      toast(e.message, 'error', 6000);
      return false;
    }
  }

  async #resolveConflict() {
    this.#setStatus('Conflict', 'conflict');
    const choice = await choiceDialog('This skill changed elsewhere',
      'Someone (or another tab) saved a newer version since you opened it.', [
        { key: 'keep', label: 'Keep editing' },
        { key: 'reload', label: 'Load theirs (lose mine)', kind: 'danger' },
        { key: 'overwrite', label: 'Overwrite with mine', kind: 'primary' },
      ]);
    const latest = await api('GET', `/api/skills/${this.skill.id}`);
    if (choice === 'reload') {
      this.#show(latest);
      return true;
    }
    if (choice === 'overwrite') {
      this.skill.version = latest.version;
      this.statusEl.dataset.kind = '';
      return this.save({ force: true });
    }
    this.statusEl.dataset.kind = '';
    this.#refreshState();
    return false;
  }

  // ---------- menus

  #toggleMenu(menu, btn, build) {
    if (!menu.hidden) {
      this.#closeMenu(menu, btn);
      return;
    }
    build();
    menu.hidden = false;
    btn.setAttribute('aria-expanded', 'true');
    menu.querySelector('button')?.focus();
  }

  #closeMenu(menu, btn) {
    menu.hidden = true;
    btn.setAttribute('aria-expanded', 'false');
  }

  #buildSecretMenu() {
    const names = this.getSecretNames() ?? [];
    const insert = (name) => {
      this.#closeMenu(this.secretMenu, this.btnSecret);
      this.cm.replaceSelection(`\${{ secrets.${name} }}`);
      this.cm.focus();
    };
    this.secretMenu.replaceChildren(
      ...(names.length
        ? names.map((n) => el('button', { type: 'button', role: 'menuitem', class: 'mono', text: n, onclick: () => insert(n) }))
        : [el('p', { class: 'muted small menu-note', text: 'No secrets in this tree yet.' })]),
      el('div', { class: 'menu-sep' }),
      el('button', {
        type: 'button', role: 'menuitem', text: 'Manage secrets…',
        onclick: () => {
          this.#closeMenu(this.secretMenu, this.btnSecret);
          this.onManageSecrets();
        },
      }));
  }

  async #buildHistoryMenu() {
    this.historyMenu.replaceChildren(el('p', { class: 'muted small menu-note', text: 'Loading…' }));
    let revisions;
    try {
      revisions = await api('GET', `/api/skills/${this.skill.id}/revisions`);
    } catch (e) {
      this.historyMenu.replaceChildren(el('p', { class: 'menu-note', text: e.message }));
      return;
    }
    const fmt = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
    this.historyMenu.replaceChildren(
      el('p', { class: 'muted small menu-note', text: 'Loading a revision replaces the editor text. Undo reverses it; Save keeps it.' }),
      ...revisions.map((r) => {
        const current = r.revision === this.skill.version;
        return el('div', { class: 'revision' },
          el('button', {
            type: 'button', role: 'menuitem', disabled: this.readOnly || (current && !this.isDirty()),
            onclick: () => this.#loadRevision(r.revision),
          },
          el('span', { text: `v${r.revision}${current ? ' (current)' : ''}` }),
          el('span', { class: 'muted small', text: `${fmt.format(new Date(r.createdAt))} · ${r.createdBy}` })),
          current ? null : el('button', {
            type: 'button', role: 'menuitem', class: 'revision-diff', text: 'Diff',
            'aria-label': `Compare v${r.revision} with current`, onclick: () => this.#showDiff(r.revision),
          }));
      }));
  }

  /** Shows what changed since a revision, with the option to restore it as a new version. */
  async #showDiff(revision) {
    this.#closeMenu(this.historyMenu, this.btnHistory);
    try {
      const lines = await api('GET', `/api/skills/${this.skill.id}/revisions/${revision}/diff`);
      const restore = await diffDialog(`Changes since v${revision}`, lines, !this.readOnly);
      if (!restore || !await this.confirmLeave()) return;
      const restored = await api('POST', `/api/skills/${this.skill.id}/revisions/${revision}/restore`,
        { version: this.skill.version });
      this.#show({ ...this.skill, ...restored });
      toast(`Restored v${revision} as v${restored.version}`, 'success');
    } catch (e) {
      toast(e.message, 'error', 6000);
    }
  }

  async #loadRevision(revision) {
    this.#closeMenu(this.historyMenu, this.btnHistory);
    try {
      const { content } = await api('GET', `/api/skills/${this.skill.id}/revisions/${revision}`);
      const cursor = this.cm.getCursor();
      this.cm.operation(() => {
        const last = this.cm.lastLine();
        this.cm.replaceRange(content, { line: 0, ch: 0 }, { line: last, ch: this.cm.getLine(last).length });
        this.cm.setCursor(cursor);
      });
      this.cm.focus();
      toast(`Loaded v${revision} into the editor. Save to keep it, or Undo.`, 'info', 5000);
    } catch (e) {
      toast(e.message, 'error');
    }
  }
}
