/* QuakeBand: light / dark theme for every page.
   Loaded in <head> (not deferred) so the page never flashes the wrong colours.
   Any element with data-theme-toggle switches the theme; the choice is remembered on this browser. */
(function () {
  var KEY = 'qb-theme';
  var root = document.documentElement;
  function saved() { try { return localStorage.getItem(KEY); } catch (e) { return null; } }
  function apply(theme) {
    root.setAttribute('data-theme', theme);
    root.setAttribute('data-bs-theme', theme);          // Bootstrap 5.3 components follow too
    var buttons = document.querySelectorAll('[data-theme-toggle]');
    for (var i = 0; i < buttons.length; i++) {
      buttons[i].setAttribute('aria-pressed', theme === 'dark' ? 'true' : 'false');
      buttons[i].setAttribute('aria-label', theme === 'dark' ? 'Switch to light mode' : 'Switch to dark mode');
      buttons[i].title = theme === 'dark' ? 'Light mode' : 'Dark mode';
    }
  }
  var prefersDark = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches;
  apply(saved() || (prefersDark ? 'dark' : 'light'));
  document.addEventListener('DOMContentLoaded', function () { apply(root.getAttribute('data-theme')); });
  document.addEventListener('click', function (e) {
    var btn = e.target.closest && e.target.closest('[data-theme-toggle]');
    if (!btn) return;
    var next = root.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
    try { localStorage.setItem(KEY, next); } catch (err) { /* private mode: still switches for this visit */ }
    apply(next);
  });
})();
