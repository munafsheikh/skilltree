// Dialogs, toasts and small DOM helpers shared by the workspace modules.

export function el(tag, attrs = {}, ...children) {
  const node = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === undefined || v === null || v === false) continue;
    if (k === 'class') node.className = v;
    else if (k === 'text') node.textContent = v;
    else if (k.startsWith('on')) node.addEventListener(k.slice(2), v);
    else node.setAttribute(k, v === true ? '' : v);
  }
  for (const c of children.flat()) if (c != null) node.append(c);
  return node;
}

export function toast(message, kind = 'info', ms = 3500) {
  const box = document.getElementById('toasts');
  if (!box) return;
  const t = el('div', { class: `toast ${kind}`, role: kind === 'error' ? 'alert' : 'status', text: message });
  box.append(t);
  setTimeout(() => t.classList.add('leaving'), ms);
  setTimeout(() => t.remove(), ms + 400);
}

function openDialog(build) {
  return new Promise((resolve) => {
    const dialog = el('dialog', { class: 'dialog' });
    const done = (value) => {
      dialog.close();
      dialog.remove();
      resolve(value);
    };
    dialog.append(build(done));
    dialog.addEventListener('cancel', (e) => {
      e.preventDefault();
      done(null);
    });
    document.body.append(dialog);
    dialog.showModal();
    dialog.querySelector('[autofocus]')?.focus();
  });
}

/** Resolves with the entered text, or null when cancelled. */
export function promptDialog(title, { label = 'Name', value = '', confirmText = 'OK', hint = '' } = {}) {
  return openDialog((done) => {
    const input = el('input', { value, autofocus: true, maxlength: 100, required: true, 'aria-label': label });
    const form = el('form', { method: 'dialog', class: 'stack' },
      el('h2', { text: title }),
      el('label', {}, label, input),
      hint ? el('p', { class: 'muted small', text: hint }) : null,
      el('div', { class: 'dialog-actions' },
        el('button', { type: 'button', text: 'Cancel', onclick: () => done(null) }),
        el('button', { type: 'submit', class: 'primary', text: confirmText })));
    form.addEventListener('submit', (e) => {
      e.preventDefault();
      const v = input.value.trim();
      if (v) done(v);
    });
    setTimeout(() => {
      input.select();
    });
    return form;
  });
}

export function confirmDialog(title, message, { confirmText = 'OK', danger = false } = {}) {
  return choiceDialog(title, message, [
    { key: false, label: 'Cancel' },
    { key: true, label: confirmText, kind: danger ? 'danger' : 'primary', autofocus: true },
  ]).then((v) => v === true);
}

/** choices: [{key, label, kind?, autofocus?}] — resolves with the chosen key, or null on Escape. */
export function choiceDialog(title, message, choices) {
  return openDialog((done) => el('div', { class: 'stack' },
    el('h2', { text: title }),
    el('p', { text: message }),
    el('div', { class: 'dialog-actions' },
      choices.map((c) => el('button', {
        type: 'button', class: c.kind || '', text: c.label, autofocus: c.autofocus,
        onclick: () => done(c.key),
      })))));
}

/** Folder picker for "Move to…" — options: [{id, label}] with id null for the root. */
export function selectDialog(title, label, options, current) {
  return openDialog((done) => {
    const select = el('select', { autofocus: true, 'aria-label': label },
      options.map((o) => el('option', { value: o.id ?? '', selected: o.id === current, text: o.label })));
    const form = el('form', { method: 'dialog', class: 'stack' },
      el('h2', { text: title }),
      el('label', {}, label, select),
      el('div', { class: 'dialog-actions' },
        el('button', { type: 'button', text: 'Cancel', onclick: () => done(undefined) }),
        el('button', { type: 'submit', class: 'primary', text: 'Move' })));
    form.addEventListener('submit', (e) => {
      e.preventDefault();
      done(select.value === '' ? null : Number(select.value));
    });
    return form;
  });
}

/** Resolves true if the user chooses to restore the older version. */
export function diffDialog(title, lines, canRestore) {
  return openDialog((done) => el('div', { class: 'stack' },
    el('h2', { text: title }),
    el('pre', { class: 'code diff' }, lines.map((l) => el('div', {
      class: `diff-${l.op.toLowerCase()}`,
      text: `${{ ADD: '+', REMOVE: '-', SAME: ' ' }[l.op]} ${l.text}`,
    }))),
    el('div', { class: 'dialog-actions' },
      el('button', { type: 'button', text: 'Close', autofocus: true, onclick: () => done(false) }),
      canRestore ? el('button', { type: 'button', class: 'primary', text: 'Restore this version', onclick: () => done(true) }) : null)));
}

export function wireCopyButtons(root = document) {
  root.querySelectorAll('[data-copy]').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const target = document.querySelector(btn.dataset.copy);
      const text = target.value ?? target.textContent;
      try {
        await navigator.clipboard.writeText(text);
        toast('Copied to clipboard', 'success');
      } catch {
        if (target.select) target.select();
        toast('Press Ctrl+C to copy', 'info');
      }
    });
  });
}
