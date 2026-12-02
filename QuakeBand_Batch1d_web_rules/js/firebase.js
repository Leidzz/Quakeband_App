/**
 * QuakeBand — Firebase Configuration (Single Source of Truth)
 * Modular Firebase JS SDK (v9+ style) loaded from gstatic CDN.
 * Every other module imports app, auth, and db from HERE.
 */

import { initializeApp } from 'https://www.gstatic.com/firebasejs/10.12.2/firebase-app.js';
import { getAuth } from 'https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js';
import {
  initializeFirestore,
  getFirestore,
  persistentLocalCache,
  persistentMultipleTabManager
} from 'https://www.gstatic.com/firebasejs/10.12.2/firebase-firestore.js';

const firebaseConfig = {
  apiKey: "AIzaSyACVASjLBtV-dFiGsPTL_QJ7U3rMJnCpqU",
  authDomain: "quakeband.firebaseapp.com",
  projectId: "quakeband",
  storageBucket: "quakeband.firebasestorage.app",
  messagingSenderId: "977725033049",
  appId: "1:977725033049:web:a0b2f6eeca69e70d9c7f48"
};

const app = initializeApp(firebaseConfig);
const auth = getAuth(app);

/**
 * Offline cache: Firestore keeps the last data and any queued writes in
 * IndexedDB, so the dashboard still shows saved data after a refresh offline
 * and queued changes sync when the connection returns. Works across tabs.
 * If IndexedDB is not available (private window, old browser) we fall back to
 * the default in-memory cache: the dashboard still works online. (If IndexedDB
 * fails later while opening, the SDK itself falls back to memory and logs it.)
 */
let db;
try {
  if (typeof indexedDB === 'undefined') throw new Error('IndexedDB is not available');
  db = initializeFirestore(app, {
    localCache: persistentLocalCache({ tabManager: persistentMultipleTabManager() })
  });
} catch (err) {
  console.warn('Offline cache unavailable, using memory cache only:', err && err.message);
  db = getFirestore(app);
}

/**
 * Secondary app/auth instance — used ONLY by the Accounts page to create new
 * responder / watch-owner logins. createUserWithEmailAndPassword() signs the
 * new user in on whichever Auth instance calls it; using a separate instance
 * keeps the head responder signed in on the main one.
 */
const secondaryApp  = initializeApp(firebaseConfig, 'qb-account-admin');
const secondaryAuth = getAuth(secondaryApp);

export { app, auth, db, secondaryAuth };
