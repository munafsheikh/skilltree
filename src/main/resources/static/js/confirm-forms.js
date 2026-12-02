// Classic script for server-rendered pages: confirm destructive forms and copy buttons.
document.querySelectorAll('form[data-confirm]').forEach((form) => {
  form.addEventListener('submit', (e) => {
    if (!window.confirm(form.dataset.confirm)) e.preventDefault();
  });
});
document.querySelectorAll('[data-copy]').forEach((btn) => {
  btn.addEventListener('click', async () => {
    const target = document.querySelector(btn.dataset.copy);
    try {
      await navigator.clipboard.writeText(target.value ?? target.textContent);
      btn.textContent = 'Copied';
    } catch {
      target.select?.();
    }
  });
});
