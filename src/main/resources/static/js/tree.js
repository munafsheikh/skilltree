// Interactive skill tree: expand/collapse, select, keyboard navigation, inline rename, drag-and-drop moves,
// context menu, filtering and create/delete. State lives on the server; every mutation reloads the node list.
import { api } from './api.js';
import { el, toast, promptDialog, confirmDialog, selectDialog } from './ui.js';

export class SkillTreeView {
  /**
   * @param {object} opts
   * @param {number} opts.treeId
   * @param {HTMLElement} opts.container   element with role="tree"
   * @param {(node) => Promise<boolean>} opts.onOpen  called when a skill is opened; return false to refuse
   * @param {(node) => void} opts.onRenamed
   * @param {(ids: Set<number>) => void} opts.onDeleted
   */
  constructor({ treeId, container, onOpen, onRenamed, onDeleted, stats, readOnly = false }) {
    this.readOnly = readOnly;
    this.treeId = treeId;
    this.root = container;
    this.onOpen = onOpen;
    this.onRenamed = onRenamed;
    this.onDeleted = onDeleted;
    this.stats = stats;
    this.nodes = new Map();
    this.expanded = this.#loadExpanded();
    this.selectedId = null;
    this.openSkillId = null;
    this.filter = '';
    this.dragId = null;
    this.menu = document.getElementById('context-menu');
    this.#bindEvents();
  }

  // ---------- data

  async load() {
    const list = await api('GET', `/api/trees/${this.treeId}/nodes`);
    this.nodes = new Map(list.map((n) => [n.id, n]));
    for (const id of [...this.expanded]) if (!this.nodes.has(id)) this.expanded.delete(id);
    this.render();
  }

  children(parentId) {
    return [...this.nodes.values()]
      .filter((n) => (n.parentId ?? null) === (parentId ?? null))
      .sort((a, b) => a.position - b.position || a.name.localeCompare(b.name));
  }

  get(id) {
    return this.nodes.get(Number(id));
  }

  ancestors(node) {
    const out = [];
    for (let p = this.get(node.parentId); p; p = this.get(p.parentId)) out.unshift(p);
    return out;
  }

  descendants(id) {
    const out = new Set([id]);
    let grew = true;
    while (grew) {
      grew = false;
      for (const n of this.nodes.values()) {
        if (n.parentId != null && out.has(n.parentId) && !out.has(n.id)) {
          out.add(n.id);
          grew = true;
        }
      }
    }
    return out;
  }

  /** The folder new items go into: the selected folder, or the selected skill's folder. */
  targetFolderId() {
    const sel = this.get(this.selectedId);
    if (!sel) return null;
    return sel.kind === 'FOLDER' ? sel.id : sel.parentId ?? null;
  }

  // ---------- rendering

  render() {
    const focusId = this.selectedId;
    const visible = this.#matchingIds();
    const ul = el('ul', { role: 'group', class: 'tree-root' });
    this.#renderLevel(ul, null, 1, visible);
    this.root.replaceChildren(ul);
    if (this.nodes.size === 0) {
      this.root.append(el('div', { class: 'tree-empty muted', text: 'Empty tree. Use the buttons above to add a folder or skill.' }));
    } else if (visible && visible.size === 0) {
      this.root.append(el('div', { class: 'tree-empty muted', text: 'No skills match the filter.' }));
    }
    const skills = [...this.nodes.values()].filter((n) => n.kind === 'SKILL').length;
    if (this.stats) this.stats.textContent = `${skills} skill${skills === 1 ? '' : 's'}, ${this.nodes.size - skills} folder${this.nodes.size - skills === 1 ? '' : 's'}`;
    if (focusId) this.#markSelected(focusId, false);
  }

  #renderLevel(parentEl, parentId, level, visible) {
    for (const node of this.children(parentId)) {
      if (visible && !visible.has(node.id)) continue;
      const isFolder = node.kind === 'FOLDER';
      const open = isFolder && (this.expanded.has(node.id) || (visible && this.filter));
      const li = el('li', {
        role: 'treeitem',
        'data-id': node.id,
        'aria-level': level,
        'aria-expanded': isFolder ? String(!!open) : undefined,
        'aria-selected': String(node.id === this.selectedId),
        class: `tree-item ${isFolder ? 'folder' : 'skill'}${node.id === this.openSkillId ? ' is-open' : ''}`,
      });
      const row = el('div', { class: 'tree-row', draggable: String(!this.readOnly), title: node.description || node.path },
        el('span', { class: `twisty${isFolder ? '' : ' leaf'}`, 'aria-hidden': 'true' }),
        el('span', { class: `i ${isFolder ? (open ? 'i-folder-open' : 'i-folder') : 'i-file'}`, 'aria-hidden': 'true' }),
        this.#label(node.name));
      if (isFolder && !this.readOnly) {
        row.append(el('button', {
          type: 'button', class: 'row-btn', tabindex: '-1', title: `New skill in ${node.name}`,
          'data-action': 'add-skill', 'aria-label': `New skill in ${node.name}`,
        }, el('span', { class: 'i i-plus', 'aria-hidden': 'true' })));
      }
      if (!this.readOnly) row.append(el('button', {
        type: 'button', class: 'row-btn', tabindex: '-1', title: 'More actions',
        'data-action': 'menu', 'aria-label': `Actions for ${node.name}`,
      }, el('span', { class: 'i i-dots', 'aria-hidden': 'true' })));
      li.append(row);
      if (isFolder && open) {
        const group = el('ul', { role: 'group' });
        this.#renderLevel(group, node.id, level + 1, visible);
        li.append(group);
      }
      parentEl.append(li);
    }
  }

  #label(name) {
    const span = el('span', { class: 'label' });
    const q = this.filter.toLowerCase();
    const i = q ? name.toLowerCase().indexOf(q) : -1;
    if (i < 0) {
      span.textContent = name;
    } else {
      span.append(name.slice(0, i), el('mark', { text: name.slice(i, i + q.length) }), name.slice(i + q.length));
    }
    return span;
  }

  /** With a filter: matching nodes plus their ancestors. Without: null (show everything). */
  #matchingIds() {
    if (!this.filter) return null;
    const q = this.filter.toLowerCase();
    const ids = new Set();
    for (const n of this.nodes.values()) {
      const hay = `${n.path} ${n.description ?? ''}`.toLowerCase();
      if (hay.includes(q)) {
        ids.add(n.id);
        this.ancestors(n).forEach((a) => ids.add(a.id));
      }
    }
    return ids;
  }

  setFilter(text) {
    this.filter = text.trim();
    this.render();
  }

  // ---------- selection & expansion

  #rowOf(id) {
    return this.root.querySelector(`li[data-id="${id}"]`);
  }

  #visibleItems() {
    return [...this.root.querySelectorAll('li[role="treeitem"]')];
  }

  #markSelected(id, focus = true) {
    this.selectedId = id;
    for (const li of this.root.querySelectorAll('li[aria-selected="true"]')) li.setAttribute('aria-selected', 'false');
    const li = this.#rowOf(id);
    if (li) {
      li.setAttribute('aria-selected', 'true');
      this.root.setAttribute('aria-activedescendant', '');
      if (focus) {
        li.querySelector('.tree-row').scrollIntoView({ block: 'nearest' });
        this.root.focus({ preventScroll: true });
      }
    }
  }

  select(id, { focus = true } = {}) {
    const node = this.get(id);
    if (!node) return;
    let changed = false;
    for (const a of this.ancestors(node)) {
      if (!this.expanded.has(a.id)) {
        this.expanded.add(a.id);
        changed = true;
      }
    }
    if (changed) {
      this.#saveExpanded();
      this.render();
    }
    this.#markSelected(id, focus);
  }

  setOpenSkill(id) {
    this.openSkillId = id;
    for (const li of this.root.querySelectorAll('li.is-open')) li.classList.remove('is-open');
    if (id) this.#rowOf(id)?.classList.add('is-open');
  }

  async activate(id) {
    const node = this.get(id);
    if (!node) return;
    this.select(id);
    if (node.kind === 'FOLDER') {
      this.toggle(id);
    } else if (await this.onOpen(node)) {
      this.setOpenSkill(id);
    }
  }

  toggle(id, force) {
    const open = force ?? !this.expanded.has(id);
    if (open) this.expanded.add(id);
    else this.expanded.delete(id);
    this.#saveExpanded();
    this.render();
  }

  expandAll() {
    for (const n of this.nodes.values()) if (n.kind === 'FOLDER') this.expanded.add(n.id);
    this.#saveExpanded();
    this.render();
  }

  collapseAll() {
    this.expanded.clear();
    this.#saveExpanded();
    this.render();
  }

  #storageKey() {
    return `skilltree:expanded:${this.treeId}`;
  }

  #loadExpanded() {
    try {
      return new Set(JSON.parse(localStorage.getItem(this.#storageKey()) || '[]'));
    } catch {
      return new Set();
    }
  }

  #saveExpanded() {
    try {
      localStorage.setItem(this.#storageKey(), JSON.stringify([...this.expanded]));
    } catch {
      /* storage unavailable: expansion just won't persist */
    }
  }

  // ---------- mutations

  async create(kind, parentId = this.targetFolderId()) {
    if (this.readOnly) return;
    const parent = this.get(parentId);
    const what = kind === 'FOLDER' ? 'folder' : 'skill';
    const name = await promptDialog(`New ${what}${parent ? ` in ${parent.name}` : ''}`, {
      label: `${what[0].toUpperCase()}${what.slice(1)} name`,
      confirmText: 'Create',
      hint: kind === 'SKILL' ? 'A starter SKILL.md with frontmatter is created for you.' : '',
    });
    if (!name) return;
    try {
      const node = await api('POST', `/api/trees/${this.treeId}/nodes`, { parentId, kind, name });
      if (parentId) this.expanded.add(parentId);
      this.#saveExpanded();
      await this.load();
      if (kind === 'SKILL') await this.activate(node.id);
      else this.select(node.id);
      toast(`Created ${what} '${node.name}'`, 'success');
    } catch (e) {
      toast(e.message, 'error');
    }
  }

  startRename(id) {
    if (this.readOnly) return;
    const li = this.#rowOf(id);
    const node = this.get(id);
    if (!li || !node) return;
    const label = li.querySelector(':scope > .tree-row > .label');
    const input = el('input', { class: 'rename-input', value: node.name, maxlength: 100, 'aria-label': 'New name' });
    label.replaceWith(input);
    input.focus();
    input.select();
    let finished = false;
    const finish = async (commit) => {
      if (finished) return;
      finished = true;
      const name = input.value.trim();
      if (!commit || !name || name === node.name) {
        this.render();
        this.select(id);
        return;
      }
      try {
        const updated = await api('PATCH', `/api/nodes/${id}`, { name });
        await this.load();
        this.select(id);
        this.onRenamed?.(updated);
      } catch (e) {
        toast(e.message, 'error');
        this.render();
        this.select(id);
      }
    };
    input.addEventListener('keydown', (e) => {
      e.stopPropagation();
      if (e.key === 'Enter') finish(true);
      if (e.key === 'Escape') finish(false);
    });
    input.addEventListener('blur', () => finish(true));
    input.addEventListener('click', (e) => e.stopPropagation());
  }

  async remove(id) {
    if (this.readOnly) return;
    const node = this.get(id);
    if (!node) return;
    const doomed = this.descendants(id);
    const skills = [...doomed].filter((d) => this.get(d)?.kind === 'SKILL').length;
    const detail = node.kind === 'FOLDER'
      ? `This deletes the folder and everything in it (${skills} skill${skills === 1 ? '' : 's'}).`
      : 'This deletes the skill and its revision history.';
    if (!await confirmDialog(`Delete '${node.name}'?`, detail, { confirmText: 'Delete', danger: true })) return;
    try {
      await api('DELETE', `/api/nodes/${id}`);
      const siblings = this.children(node.parentId);
      const idx = siblings.findIndex((s) => s.id === id);
      const next = siblings[idx + 1] ?? siblings[idx - 1] ?? this.get(node.parentId);
      await this.load();
      this.onDeleted?.(doomed);
      if (next) this.select(next.id);
      toast(`Deleted '${node.name}'`, 'success');
    } catch (e) {
      toast(e.message, 'error');
    }
  }

  async move(id, parentId, position) {
    if (this.readOnly) return;
    const node = this.get(id);
    if (!node) return;
    try {
      await api('POST', `/api/nodes/${id}/move`, { parentId, position });
      if (parentId) this.expanded.add(parentId);
      this.#saveExpanded();
      await this.load();
      this.select(id);
      this.onRenamed?.(this.get(id));
    } catch (e) {
      toast(e.message, 'error');
    }
  }

  async moveDialog(id) {
    const node = this.get(id);
    const banned = this.descendants(id);
    const folders = [...this.nodes.values()]
      .filter((n) => n.kind === 'FOLDER' && !banned.has(n.id))
      .sort((a, b) => a.path.localeCompare(b.path));
    const options = [{ id: null, label: '/ (top level)' }, ...folders.map((f) => ({ id: f.id, label: `/${f.path}` }))];
    const target = await selectDialog(`Move '${node.name}'`, 'Destination folder', options, node.parentId ?? null);
    if (target === undefined || target === (node.parentId ?? null)) return;
    await this.move(id, target, null);
  }

  async nudge(id, delta) {
    const node = this.get(id);
    const siblings = this.children(node.parentId);
    const idx = siblings.findIndex((s) => s.id === id);
    const to = idx + delta;
    if (to < 0 || to >= siblings.length) return;
    await this.move(id, node.parentId ?? null, to);
  }

  // ---------- events

  #bindEvents() {
    this.root.addEventListener('click', (e) => {
      const li = e.target.closest('li[role="treeitem"]');
      if (!li) return;
      const id = Number(li.dataset.id);
      const action = e.target.closest('[data-action]')?.dataset.action;
      if (action === 'add-skill') {
        e.stopPropagation();
        this.select(id);
        this.create('SKILL', id);
      } else if (action === 'menu') {
        e.stopPropagation();
        this.select(id);
        const r = e.target.closest('button').getBoundingClientRect();
        this.#showMenu(id, r.left, r.bottom);
      } else if (e.target.closest('.twisty') && this.get(id)?.kind === 'FOLDER') {
        this.select(id);
        this.toggle(id);
      } else {
        this.activate(id);
      }
    });
    this.root.addEventListener('dblclick', (e) => {
      const li = e.target.closest('li[role="treeitem"]');
      if (li && this.get(li.dataset.id)?.kind === 'FOLDER') return; // click already toggled
      if (li && e.target.closest('.label')) this.startRename(Number(li.dataset.id));
    });
    this.root.addEventListener('contextmenu', (e) => {
      const li = e.target.closest('li[role="treeitem"]');
      e.preventDefault();
      if (li) {
        this.select(Number(li.dataset.id));
        this.#showMenu(Number(li.dataset.id), e.clientX, e.clientY);
      } else {
        this.selectedId = null;
        this.#showMenu(null, e.clientX, e.clientY);
      }
    });
    this.root.addEventListener('keydown', (e) => this.#onKey(e));
    this.root.addEventListener('focus', () => {
      if (!this.selectedId) {
        const first = this.#visibleItems()[0];
        if (first) this.#markSelected(Number(first.dataset.id), false);
      }
    });

    // drag and drop
    this.root.addEventListener('dragstart', (e) => {
      const li = e.target.closest('li[role="treeitem"]');
      if (!li) return;
      this.dragId = Number(li.dataset.id);
      e.dataTransfer.effectAllowed = 'move';
      e.dataTransfer.setData('text/plain', String(this.dragId));
      li.classList.add('dragging');
    });
    this.root.addEventListener('dragend', () => {
      this.dragId = null;
      this.#clearDropMarks();
      this.root.querySelector('.dragging')?.classList.remove('dragging');
    });
    this.root.addEventListener('dragover', (e) => {
      if (this.dragId == null) return;
      const drop = this.#dropTarget(e);
      this.#clearDropMarks();
      if (!drop) return;
      e.preventDefault();
      e.dataTransfer.dropEffect = 'move';
      if (drop.row) drop.row.classList.add(`drop-${drop.zone}`);
      else this.root.classList.add('drop-root');
    });
    this.root.addEventListener('dragleave', (e) => {
      if (!this.root.contains(e.relatedTarget)) this.#clearDropMarks();
    });
    this.root.addEventListener('drop', (e) => {
      if (this.dragId == null) return;
      e.preventDefault();
      const drop = this.#dropTarget(e);
      const id = this.dragId;
      this.#clearDropMarks();
      if (drop) this.move(id, drop.parentId, drop.position);
    });

    document.addEventListener('click', (e) => {
      if (!this.menu.contains(e.target)) this.#hideMenu();
    });
    document.addEventListener('keydown', (e) => {
      if (e.key === 'Escape') this.#hideMenu();
    });
    window.addEventListener('blur', () => this.#hideMenu());
  }

  /** Works out where a drop lands: before/after a row, inside a folder, or at the end of the top level. */
  #dropTarget(e) {
    const li = e.target.closest('li[role="treeitem"]');
    const dragged = this.get(this.dragId);
    if (!li) {
      return { row: null, zone: 'root', parentId: null, position: null };
    }
    const target = this.get(li.dataset.id);
    if (!target || this.descendants(dragged.id).has(target.id)) return null;
    const row = li.querySelector(':scope > .tree-row');
    const rect = row.getBoundingClientRect();
    const y = (e.clientY - rect.top) / rect.height;
    let zone;
    if (target.kind === 'FOLDER') zone = y < 0.25 ? 'before' : y > 0.75 ? 'after' : 'inside';
    else zone = y < 0.5 ? 'before' : 'after';
    if (zone === 'inside') return { row, zone, parentId: target.id, position: null };
    const parentId = target.parentId ?? null;
    const siblings = this.children(parentId).filter((s) => s.id !== dragged.id);
    let position = siblings.findIndex((s) => s.id === target.id);
    if (zone === 'after') position += 1;
    return { row, zone, parentId, position };
  }

  #clearDropMarks() {
    this.root.classList.remove('drop-root');
    for (const r of this.root.querySelectorAll('.drop-before, .drop-after, .drop-inside')) {
      r.classList.remove('drop-before', 'drop-after', 'drop-inside');
    }
  }

  #onKey(e) {
    if (e.target !== this.root) return;
    const items = this.#visibleItems();
    if (!items.length) return;
    let idx = items.findIndex((li) => Number(li.dataset.id) === this.selectedId);
    const id = this.selectedId;
    const node = this.get(id);
    const go = (i) => {
      const li = items[Math.max(0, Math.min(items.length - 1, i))];
      this.#markSelected(Number(li.dataset.id));
    };
    switch (e.key) {
      case 'ArrowDown':
        if (e.altKey && node) this.nudge(id, 1);
        else go(idx + 1);
        break;
      case 'ArrowUp':
        if (e.altKey && node) this.nudge(id, -1);
        else go(idx < 0 ? 0 : idx - 1);
        break;
      case 'Home': go(0); break;
      case 'End': go(items.length - 1); break;
      case 'ArrowRight':
        if (node?.kind === 'FOLDER') {
          if (!this.expanded.has(id)) this.toggle(id, true);
          else go(idx + 1);
        }
        break;
      case 'ArrowLeft':
        if (node?.kind === 'FOLDER' && this.expanded.has(id)) this.toggle(id, false);
        else if (node?.parentId) this.#markSelected(node.parentId);
        break;
      case 'Enter':
      case ' ':
        if (node) this.activate(id);
        break;
      case 'F2':
        if (node) this.startRename(id);
        break;
      case 'Delete':
        if (node) this.remove(id);
        break;
      case 'ContextMenu': {
        if (!node) return;
        const r = this.#rowOf(id).getBoundingClientRect();
        this.#showMenu(id, r.left + 24, r.bottom);
        break;
      }
      default:
        return;
    }
    e.preventDefault();
  }

  #showMenu(id, x, y) {
    if (this.readOnly) return;
    const node = this.get(id);
    const items = [];
    const folderId = node ? (node.kind === 'FOLDER' ? node.id : node.parentId ?? null) : null;
    if (node?.kind === 'SKILL') items.push(['Open', () => this.activate(id)]);
    items.push([folderId ? 'New skill here' : 'New skill', () => this.create('SKILL', folderId)]);
    items.push([folderId ? 'New folder here' : 'New folder', () => this.create('FOLDER', folderId)]);
    if (node) {
      items.push(null);
      items.push(['Rename', () => this.startRename(id), 'F2']);
      items.push(['Move to…', () => this.moveDialog(id)]);
      items.push(['Move up', () => this.nudge(id, -1), 'Alt+↑']);
      items.push(['Move down', () => this.nudge(id, 1), 'Alt+↓']);
      if (node.kind === 'SKILL') {
        items.push(['Copy MCP path', async () => {
          try {
            await navigator.clipboard.writeText(node.path);
            toast('Path copied', 'success');
          } catch {
            toast(node.path, 'info', 6000);
          }
        }]);
      }
      items.push(null);
      items.push(['Delete', () => this.remove(id), 'Del', 'danger']);
    }
    this.menu.replaceChildren(...items.map((it) => it === null
      ? el('div', { class: 'menu-sep', role: 'separator' })
      : el('button', {
        type: 'button', role: 'menuitem', class: it[3] || '',
        onclick: () => {
          this.#hideMenu();
          it[1]();
        },
      }, el('span', { text: it[0] }), it[2] ? el('kbd', { text: it[2] }) : null)));
    this.menu.hidden = false;
    const { innerWidth: w, innerHeight: h } = window;
    const r = this.menu.getBoundingClientRect();
    this.menu.style.left = `${Math.min(x, w - r.width - 8)}px`;
    this.menu.style.top = `${Math.min(y, h - r.height - 8)}px`;
    this.menu.querySelector('button')?.focus();
    this.menu.onkeydown = (e) => {
      const buttons = [...this.menu.querySelectorAll('button')];
      const i = buttons.indexOf(document.activeElement);
      if (e.key === 'ArrowDown') buttons[(i + 1) % buttons.length].focus();
      else if (e.key === 'ArrowUp') buttons[(i - 1 + buttons.length) % buttons.length].focus();
      else if (e.key === 'Escape' || e.key === 'Tab') {
        this.#hideMenu();
        this.root.focus();
      } else return;
      e.preventDefault();
    };
  }

  #hideMenu() {
    this.menu.hidden = true;
  }
}
