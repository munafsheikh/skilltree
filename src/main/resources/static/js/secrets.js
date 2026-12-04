// Secrets tab: list names (never values), add or replace, delete.
import { api } from './api.js';
import { el, toast, confirmDialog } from './ui.js';

export class SecretsPanel {
  constructor({ treeId, onChange }) {
    this.treeId = treeId;
    this.onChange = onChange;
    this.secrets = [];
    this.tbody = document.querySelector('#secrets-table tbody');
    this.table = document.getElementById('secrets-table');
    this.emptyMsg = document.getElementById('secrets-empty');
    this.form = document.getElementById('secret-form');
    this.nameInput = document.getElementById('secret-name');
    this.valueInput = document.getElementById('secret-value');
    this.title = document.getElementById('secret-form-title');
    const reveal = document.getElementById('secret-reveal');

    reveal.addEventListener('click', () => {
      const show = this.valueInput.type === 'password';
      this.valueInput.type = show ? 'text' : 'password';
      reveal.textContent = show ? 'Hide' : 'Show';
      reveal.setAttribute('aria-pressed', String(show));
    });
    this.nameInput.addEventListener('input', () => {
      const pos = this.nameInput.selectionStart;
      this.nameInput.value = this.nameInput.value.toUpperCase().replace(/[^A-Z0-9_]/g, '_');
      this.nameInput.setSelectionRange(pos, pos);
      const exists = this.names().includes(this.nameInput.value);
      this.title.textContent = exists ? `Replace ${this.nameInput.value}` : 'Add a secret';
    });
    this.form.addEventListener('reset', () => {
      this.title.textContent = 'Add a secret';
      this.valueInput.type = 'password';
      reveal.textContent = 'Show';
    });
    this.form.addEventListener('submit', (e) => {
      e.preventDefault();
      this.#save();
    });
  }

  names() {
    return this.secrets.map((s) => s.name);
  }

  async load() {
    try {
      this.secrets = await api('GET', `/api/trees/${this.treeId}/secrets`);
    } catch (e) {
      toast(e.message, 'error');
      return;
    }
    this.#render();
    this.onChange?.();
  }

  /** Prefills the form, e.g. from the editor's "missing secret" warning. */
  focusNew(name = '') {
    this.form.reset();
    this.nameInput.value = name;
    this.nameInput.dispatchEvent(new Event('input'));
    (name ? this.valueInput : this.nameInput).focus();
  }

  #render() {
    const fmt = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });
    this.table.hidden = this.secrets.length === 0;
    this.emptyMsg.hidden = this.secrets.length > 0;
    this.tbody.replaceChildren(...this.secrets.map((s) => el('tr', {},
      el('td', {}, el('code', { text: s.name })),
      el('td', { class: 'small', text: s.usedBy.length ? s.usedBy.join(', ') : '—' }),
      el('td', { class: 'small', text: fmt.format(new Date(s.updatedAt)) }),
      el('td', { class: 'actions' },
        el('button', { type: 'button', class: 'small', text: 'Replace', onclick: () => this.focusNew(s.name) }),
        el('button', { type: 'button', class: 'small danger', text: 'Delete', onclick: () => this.#delete(s) })))));
  }

  async #save() {
    const name = this.nameInput.value.trim();
    const value = this.valueInput.value;
    if (!this.form.reportValidity()) return;
    try {
      await api('PUT', `/api/trees/${this.treeId}/secrets/${encodeURIComponent(name)}`, { value });
      this.form.reset();
      toast(`Secret ${name} saved`, 'success');
      await this.load();
    } catch (e) {
      toast(e.message, 'error');
    }
  }

  async #delete(secret) {
    const used = secret.usedBy.length ? ` It is referenced by: ${secret.usedBy.join(', ')}.` : '';
    if (!await confirmDialog(`Delete ${secret.name}?`, `Skills that reference it will show the placeholder instead.${used}`,
      { confirmText: 'Delete', danger: true })) return;
    try {
      await api('DELETE', `/api/trees/${this.treeId}/secrets/${encodeURIComponent(secret.name)}`);
      toast(`Deleted ${secret.name}`, 'success');
      await this.load();
    } catch (e) {
      toast(e.message, 'error');
    }
  }
}
