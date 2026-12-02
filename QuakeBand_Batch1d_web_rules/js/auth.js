/**
 * QuakeBand — Login Authentication
 * Uses Firebase Authentication (email + password).
 * Loaded as type="module" on login.html only.
 */

import { auth, db } from './firebase.js?v=2';
import {
  signInWithEmailAndPassword,
  onAuthStateChanged,
  signOut
} from 'https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js';
import {
  doc,
  getDoc
} from 'https://www.gstatic.com/firebasejs/10.12.2/firebase-firestore.js';

/* ── DOM references ─────────────────────────────────────────────── */
const loginForm    = document.getElementById('loginForm');
const idInput      = document.getElementById('responderId');
const pinInput     = document.getElementById('pin');
const pinToggle    = document.getElementById('pinToggle');
const formMessage  = document.getElementById('formMessage');
const loginButton  = document.getElementById('loginButton');

/* ── Helpers ────────────────────────────────────────────────────── */
function showMessage(text, type) {
  if (!formMessage) return;
  formMessage.textContent = text;
  formMessage.className   = 'form-message ' + type;
}

/* ── Responder ID: "BFP-" is shown in front of the box; only the 4 digits are typed ── */
function formatResponderId(raw, pad) {
  const digits = String(raw).toUpperCase().replace(/^BFP-?/, '').replace(/\D/g, '').slice(0, 4);
  if (!digits) return '';
  return pad ? digits.padStart(4, '0') : digits;
}
if (idInput) {
  idInput.addEventListener('input', () => {
    idInput.value = formatResponderId(idInput.value, false);
  });
  idInput.addEventListener('blur', () => {
    idInput.value = formatResponderId(idInput.value, true);
  });
}

/* ── PIN: numbers only (strip anything else and tell the user) ───── */
if (pinInput) {
  pinInput.addEventListener('input', () => {
    const cleaned = pinInput.value.replace(/\D/g, '');
    if (cleaned !== pinInput.value) {
      pinInput.value = cleaned;
      showMessage('PIN can only contain numbers (0–9).', 'error');
    } else if (formMessage && formMessage.textContent === 'PIN can only contain numbers (0–9).') {
      showMessage('', '');
    }
  });
}

/* ── PIN show / hide toggle ─────────────────────────────────────── */
if (pinToggle && pinInput) {
  pinToggle.addEventListener('click', () => {
    const hidden  = pinInput.type === 'password';
    pinInput.type = hidden ? 'text' : 'password';
    pinToggle.setAttribute('aria-label', hidden ? 'Hide PIN' : 'Show PIN');
  });
}

/* ── Auto-redirect if already signed in with correct role ───────── */
onAuthStateChanged(auth, async (user) => {
  if (!user) return;                       // not signed in — stay on login page
  try {
    const snap = await getDoc(doc(db, 'responders', user.uid));
    if (snap.exists() && snap.data().role === 'head_responder' && snap.data().active !== false) {
      window.location.href = 'dashboard.html';
    } else {
      // signed in but wrong role — sign out silently
      await signOut(auth);
    }
  } catch (e) {
    console.warn('Could not verify responder role on page load:', e.message);
  }
});

/* ── Login form submit ──────────────────────────────────────────── */
if (loginForm) {
  loginForm.addEventListener('submit', async (e) => {
    e.preventDefault();

    const digits      = formatResponderId(idInput.value, true);
    const responderId = digits ? 'BFP-' + digits : '';
    const pin         = pinInput.value.trim();

    /* client-side validation */
    if (!responderId) {
      showMessage('Please enter your Responder ID.', 'error');
      idInput.focus();
      return;
    }
    if (!/^\d{6}$/.test(pin)) {
      showMessage('PIN must be exactly 6 digits.', 'error');
      pinInput.focus();
      return;
    }

    /* Signing in needs Firebase Auth, which needs the internet */
    if (!navigator.onLine) {
      showMessage('No internet connection. Connect and try again.', 'error');
      return;
    }

    loginButton.disabled    = true;
    loginButton.textContent = 'Signing in…';
    showMessage('', '');

    /* convert ID → email (lowercase) */
    const email = responderId.toLowerCase() + '@quakeband.local';

    try {
      const cred = await signInWithEmailAndPassword(auth, email, pin);

      /* read responders/{uid} to verify role */
      const snap = await getDoc(doc(db, 'responders', cred.user.uid));

      if (snap.exists() && snap.data().active === false) {
        await signOut(auth);
        showMessage('This account has been deactivated. Contact your administrator.', 'error');
        loginButton.disabled    = false;
        loginButton.textContent = 'Login';
        return;
      }

      if (!snap.exists() || snap.data().role !== 'head_responder') {
        await signOut(auth);
        showMessage('This dashboard is for BFP head responders.', 'error');
        loginButton.disabled    = false;
        loginButton.textContent = 'Login';
        return;
      }

      showMessage('Login successful! Redirecting…', 'success');
      setTimeout(() => { window.location.href = 'dashboard.html'; }, 400);

    } catch (err) {
      console.error('Login error:', err.code, err.message);
      const noNet = !navigator.onLine || err.code === 'auth/network-request-failed' || err.code === 'unavailable';
      showMessage(noNet ? 'No internet connection. Connect and try again.' : 'Invalid Responder ID or PIN.', 'error');
      loginButton.disabled    = false;
      loginButton.textContent = 'Login';
    }
  });
}
