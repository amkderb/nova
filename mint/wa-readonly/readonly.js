(function () {
  function lock() {
    document.querySelectorAll('[contenteditable="true"]').forEach(function (el) {
      el.setAttribute('contenteditable', 'false');
      el.setAttribute('data-readonly', '1');
    });
    document.querySelectorAll('button[aria-label="Send"], button[data-testid="send"], span[data-icon="send"]').forEach(function (el) {
      var b = el.closest('button') || el;
      b.style.opacity = '0.35';
      b.style.pointerEvents = 'none';
      b.setAttribute('aria-disabled', 'true');
    });
    document.querySelectorAll('footer').forEach(function (f) { f.setAttribute('data-wa-readonly', '1'); });
  }
  function blockKeys(e) {
    if (e.key === 'Enter' && !e.shiftKey) {
      var t = e.target;
      if (t && t.closest && (t.closest('footer') || t.closest('[contenteditable], [data-testid="conversation-compose-box-input"]'))) {
        e.preventDefault();
        e.stopPropagation();
        return false;
      }
    }
  }
  document.addEventListener('keydown', blockKeys, true);
  setInterval(lock, 1000);
  lock();
  var banner = document.createElement('div');
  banner.textContent = 'READ ONLY: sending is blocked in this Mint browser';
  banner.style.cssText = 'position:fixed;bottom:6px;left:6px;z-index:99999;background:#1b1b1b;color:#ffcc66;font:12px sans-serif;padding:4px 8px;border-radius:6px;opacity:.85';
  document.documentElement.appendChild(banner);
})();
