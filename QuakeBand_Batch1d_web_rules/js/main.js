/* ==========================================================================
   QuakeBand — Shared JavaScript
   Two features, written with beginners in mind:
   1. Mobile navigation toggle (hamburger menu)
   2. Responder login form with placeholder (demo) authentication
   ========================================================================== */

/* ---------- 1. Mobile navigation toggle ---------- */
// Works on both pages — every page has the same header markup.
const navToggle = document.getElementById('navToggle');
const siteNav = document.getElementById('siteNav');

if (navToggle && siteNav) {
  navToggle.addEventListener('click', function () {
    const isOpen = siteNav.classList.toggle('open');
    navToggle.setAttribute('aria-expanded', isOpen ? 'true' : 'false');
    navToggle.setAttribute('aria-label', isOpen ? 'Close navigation menu' : 'Open navigation menu');
  });

  // Close the menu when any link inside it is clicked (mobile UX)
  siteNav.querySelectorAll('a').forEach(function (link) {
    link.addEventListener('click', function () {
      siteNav.classList.remove('open');
      navToggle.setAttribute('aria-expanded', 'false');
    });
  });
}

/* ---------- 2. Login is now handled by js/auth.js (Firebase module) ---------- */

/* ---------- 3. Show which section you are in ---------- */
// Highlights the menu link of the section on screen (System, How it works, Specs, About).
(function () {
  if (!siteNav) return;
  var items = Array.prototype.slice.call(siteNav.querySelectorAll('a[href^="#"]'))
    .map(function (link) { return { link: link, section: document.querySelector(link.getAttribute('href')) }; })
    .filter(function (item) { return item.section; });
  if (!items.length) return;

  var ticking = false;
  function update() {
    ticking = false;
    var line = window.innerHeight * 0.35;          // a section counts once its top passes this line
    var current = null;
    items.forEach(function (item) { if (item.section.getBoundingClientRect().top <= line) current = item; });
    var atBottom = window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 2;
    if (atBottom) current = items[items.length - 1];
    items.forEach(function (item) {
      var on = item === current;
      item.link.classList.toggle('active', on);
      if (on) item.link.setAttribute('aria-current', 'location');
      else item.link.removeAttribute('aria-current');
    });
  }
  function onScroll() {
    if (!ticking) { ticking = true; window.requestAnimationFrame(update); }
  }
  window.addEventListener('scroll', onScroll, { passive: true });
  window.addEventListener('resize', onScroll);
  update();
})();
