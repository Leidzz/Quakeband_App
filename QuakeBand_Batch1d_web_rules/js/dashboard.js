/**
 * QuakeBand — BFP Head Responder SAR Dashboard (Firebase-connected)
 * Reads all data from Cloud Firestore. Never invents data.
 */

import { auth, db, secondaryAuth } from './firebase.js?v=2';
import { createNotifier } from './notifications.js?v=1';
import {
  onAuthStateChanged,
  signOut,
  createUserWithEmailAndPassword,
  signInWithEmailAndPassword,
  sendPasswordResetEmail
} from 'https://www.gstatic.com/firebasejs/10.12.2/firebase-auth.js';
import {
  collection, collectionGroup, doc, getDoc, getDocs, getDocFromCache, getDocsFromCache,
  query, orderBy, limit, where, onSnapshot,
  runTransaction, updateDoc, addDoc, writeBatch, setDoc, deleteDoc,
  serverTimestamp, Timestamp, waitForPendingWrites, disableNetwork, enableNetwork
} from 'https://www.gstatic.com/firebasejs/10.12.2/firebase-firestore.js';

/* ====================================================================
   STATE
   ==================================================================== */
const S = {
  user: null,
  responder: null,          // { id, first_name, last_name, role, responder_code, squad_id }

  // Reference caches (loaded once)
  locations: {},             // { [id]: { location_name, barangay, type } }
  squads: {},                // { [id]: { station_id, squad_label } }
  stations: {},              // { [id]: { station_name, address, contact_number } }
  responders: {},            // { [id]: { first_name, last_name, role, responder_code, squad_id } }

  // Live data
  incidents: [],             // { id, ...fields }
  activityFeed: [],          // statusHistory entries
  lastSyncTime: null,

  // Listeners to unsubscribe on sign-out
  _unsubs: [],

  // View filters
  overviewStatus: 'ALL',
  currentView: 'viewOverview',
};

/* ====================================================================
   DOM REFERENCES
   ==================================================================== */
const $ = (id) => document.getElementById(id);

const DOM = {
  authOverlay:         $('authLoadingOverlay'),
  // Topbar
  headerResponderName: $('headerResponderName'),
  headerResponderId:   $('headerResponderId'),
  dropdownName:        $('dropdownResponderName'),
  dropdownRole:        $('dropdownResponderRole'),
  mobileResponderName: $('mobileResponderName'),
  mobileResponderId:   $('mobileResponderId'),
  responderBox:        $('responderBox'),
  responderDropdown:   $('responderDropdown'),
  btnRefreshData:      $('btnRefreshData'),
  btnSignOut:          $('btnSignOut'),
  btnMobileRefresh:    $('btnMobileRefresh'),
  btnMobileSignOut:    $('btnMobileSignOut'),
  // Sub-bar
  subBarSquadLabel:    $('subBarSquadLabel'),
  subBarResponderInfo: $('subBarResponderInfo'),
  lastSyncedGlobal:    $('lastSyncedGlobal'),
  subBar:              $('qbSubBar'),
  // Tabs
  allTabButtons:       document.querySelectorAll('.qb-tab-link'),
  allViewPanels:       document.querySelectorAll('.qb-view-panel'),
  allMobileTabLinks:   document.querySelectorAll('.qb-mobile-tab-link'),
  // Mobile nav
  mobileNavToggle:     $('qbMobileNavToggle'),
  mobileMenu:          $('qbMobileMenu'),
  mobileMenuClose:     $('qbMobileMenuClose'),
  mobileBackdrop:      $('qbMobileBackdrop'),
  mobileActiveCountBadge: $('mobileActiveCountBadge'),
  // Overview
  incidentListContainer:   $('incidentListContainer'),
  filterStatusSelect:      $('filterStatusSelect'),
  overviewLastSyncedText:  $('overviewLastSyncedText'),
  activeIncidentsCountLabel: $('activeIncidentsCountLabel'),
  // Activity
  activityFeedList:    $('activityFeedList'),
  activityCountLabel:  $('activityCountLabel'),
  // Reports
  reportsListContainer: $('reportsListContainer'),
  reportsCountLabel:   $('reportsCountLabel'),
  reportDateFrom:      $('reportDateFrom'),
  reportDateTo:        $('reportDateTo'),
  reportStatusSelect:  $('reportStatusSelect'),
  reportLocationSelect: $('reportLocationSelect'),
  btnApplyReportFilters: $('btnApplyReportFilters'),
  btnExportCSV:        $('btnExportCSV'),
  // Incident detail modal
  incidentDetailModal: $('incidentDetailModal'),
  modalIncidentTitle:  $('modalIncidentTitle'),
  modalIncidentBody:   $('modalIncidentBody'),
  btnDetailModalClose: $('btnDetailModalClose'),
  btnDetailModalCloseBottom: $('btnDetailModalCloseBottom'),
  // Report modal
  reportModal:         $('reportModal'),
  modalReportTitle:    $('modalReportTitle'),
  modalReportBody:     $('modalReportBody'),
  btnReportModalClose: $('btnReportModalClose'),
  btnReportModalCloseBottom: $('btnReportModalCloseBottom'),
  // Toast
  toastContainer:      $('qbToastContainer'),
};

/* ====================================================================
   UTILITIES
   ==================================================================== */
function formatTs(ts) {
  if (!ts) return '—';
  const d = ts.toDate ? ts.toDate() : new Date(ts);
  return d.toLocaleString('en-PH', {
    year: 'numeric', month: 'short', day: 'numeric',
    hour: 'numeric', minute: '2-digit', hour12: true
  });
}

// v8: "Taken Dec 9, 2:32 PM" (camera or EXIF time) or "Added ... (no camera time)" for a picked photo.
function photoTimeCaption(ts, source) {
  return source === 'picked' ? `Added ${formatTsShort(ts)} (no camera time)` : `Taken ${formatTsShort(ts)}`;
}
function formatTsShort(ts) {
  if (!ts) return '—';
  const d = ts.toDate ? ts.toDate() : new Date(ts);
  return d.toLocaleString('en-PH', {
    month: 'short', day: 'numeric',
    hour: 'numeric', minute: '2-digit', hour12: true
  });
}

function categoryLabel(desc) {
  const map = {
    person_trapped: 'Person Trapped',
    structural_collapse: 'Structural Collapse',
    injury_assistance: 'Injury Assistance',
    other_earthquake: 'Other Earthquake',
    Trapped: 'Person Trapped',
    Collapse: 'Structural Collapse',
    Injured: 'Injury Assistance',
    Missing: 'Missing Person',
    MANUAL: 'Manual SOS',
    FALL: 'Fall Detected',
    QUAKE: 'Quake, No Motion'
  };
  return map[desc] || desc || 'Unknown';
}

// One spelling for every stage inside the dashboard: reported / located / attended / rescued.
// The app writes uppercase (DETECTED, LOCATED...); old records are lowercase.
function normStatus(s) {
  const v = typeof s === 'string' ? s.toLowerCase() : '';
  return v === 'detected' ? 'reported' : v;
}
// The stage as it must be WRITTEN back for this incident's format.
function storedStatus(inc, s) {
  const upper = inc && (inc._upperStatus || inc.reporterUid || inc.source_type === 'beacon');
  if (!upper) return s;
  return s === 'reported' ? 'DETECTED' : s.toUpperCase();
}

function statusLabel(status, sourceType) {
  if (status === 'reported') {
    return sourceType === 'beacon' ? 'Detected' : 'Reported';
  }
  const map = { located: 'Located', attended: 'Attended', rescued: 'Rescued', false_alarm: 'False alarm' };
  return map[status] || status || 'Unknown';
}

// RESCUED and (v6) FALSE_ALARM are closed: off the active list, in Reports.
function isIncidentClosed(inc) {
  const s = inc?.status?.toLowerCase();
  return s === 'rescued' || s === 'false_alarm';
}
// v6: a beacon incident closed as a false alarm. Only the head responder can reopen it.
function isFalseAlarm(inc) {
  return inc?.status?.toLowerCase() === 'false_alarm';
}
function statusBadgeClass(status) {
  return status === 'rescued' ? 'bg-success' : status === 'false_alarm' ? 'bg-secondary' : 'bg-primary';
}

function statusAccent(status) {
  const map = { reported: 'red', located: 'blue', attended: 'slate', rescued: 'green' };
  return map[status] || 'slate';
}

function statusPillClass(status) {
  const map = {
    reported: 'qb-tag-status-reported',
    located: 'qb-tag-status-located',
    attended: 'qb-tag-status-attended',
    rescued: 'qb-tag-status-rescued'
  };
  return map[status] || 'qb-tag-status-pill';
}

function sourceLabel(sourceType) {
  return sourceType === 'beacon' ? 'Beacon detection' : 'Civilian report';
}

// The area (barangay) an incident belongs to: the new `area` field, else older fields.
function incidentAreaId(inc) {
  return inc.area || inc.location_id || '';
}
function areaName(areaId) {
  return S.locations[areaId]?.location_name || areaId || 'No area yet';
}
function incidentBarangay(inc) {
  if (inc.area) return areaName(inc.area);
  return inc.barangay || S.locations[inc.location_id]?.barangay || '—';
}
function incidentLocation(inc) {
  if (inc.source_type === 'beacon') return `Watch ${inc.deviceId || ''}`.trim();
  const known = S.locations[inc.location_id];
  if (known) return known.location_name;
  return inc.barangay || inc.location_id || 'Unknown location';
}
function squadLabel(squadId) {
  return S.squads[squadId]?.squad_label || squadId || '—';
}
// "BFP Special Rescue Force" or '' when no team is assigned yet.
function assignedTeam(inc) {
  return inc.assignedSquad ? squadLabel(inc.assignedSquad) : '';
}
// Exact phone location sent with an app report, or null.
function reportCoords(inc) {
  const lat = Number(inc.lat), lng = Number(inc.lng);
  return Number.isFinite(lat) && Number.isFinite(lng) && (lat !== 0 || lng !== 0) ? { lat, lng } : null;
}
// Firestore Bytes (photos saved by the app) -> image data URL.
function photoUrl(bytes) {
  try { return bytes && typeof bytes.toBase64 === 'function' ? 'data:image/jpeg;base64,' + bytes.toBase64() : ''; }
  catch { return ''; }
}
// Full-screen photo viewer inside the dashboard (instead of a tiny image in a new tab).
// Click the photo to zoom 2x (click again to fit), Esc / X / click outside to close.
function openPhoto(url) {
  if (!url) return;
  document.getElementById('qbLightbox')?.remove();
  const box = document.createElement('div');
  box.id = 'qbLightbox';
  box.className = 'qb-lightbox';
  box.setAttribute('role', 'dialog');
  box.setAttribute('aria-modal', 'true');
  box.setAttribute('aria-label', 'Photo');
  box.innerHTML = `
    <button type="button" class="qb-lightbox-close" aria-label="Close photo"><i class="bi bi-x-lg"></i></button>
    <div class="qb-lightbox-stage"><img src="${url}" alt="Incident photo"></div>
    <p class="qb-lightbox-hint">Click the photo to zoom &middot; Esc to close</p>`;
  const img = box.querySelector('img');
  const close = () => { box.remove(); document.removeEventListener('keydown', onKey); last?.focus?.(); };
  const onKey = (e) => { if (e.key === 'Escape') close(); };
  const last = document.activeElement;
  box.addEventListener('click', (e) => { if (e.target === box || e.target.classList.contains('qb-lightbox-stage')) close(); });
  box.querySelector('.qb-lightbox-close').addEventListener('click', close);
  img.addEventListener('click', () => box.classList.toggle('zoomed'));
  document.addEventListener('keydown', onKey);
  document.body.appendChild(box);
  box.querySelector('.qb-lightbox-close').focus();
}

// "Pulse 72 bpm · Battery 80% · Signal -62 dBm" for beacon incidents, '' otherwise.
function beaconReading(inc) {
  if (inc.source_type !== 'beacon') return '';
  const parts = [];
  if (Number.isInteger(inc.heartRate)) parts.push(`Pulse ${inc.heartRate} bpm`);
  if (Number.isInteger(inc.batteryPercent)) parts.push(`Battery ${inc.batteryPercent}%`);
  if (Number.isInteger(inc.rssi)) parts.push(`Signal ${inc.rssi} dBm`);
  return parts.join(' · ');
}
function locationName(locationId) {
  const loc = S.locations[locationId];
  return loc ? loc.location_name : (locationId || 'Unknown location');
}

function responderName(uid) {
  if (!uid) return '—';
  const r = S.responders[uid];
  return r ? `${r.first_name} ${r.last_name}` : uid;
}

function responderCode(uid) {
  if (!uid) return '';
  const r = S.responders[uid];
  return r ? r.responder_code : '';
}

function escHtml(str) {
  const div = document.createElement('div');
  div.textContent = str || '';
  return div.innerHTML;
}

/* ====================================================================
   TOAST
   ==================================================================== */
function showToast(message, type = 'info') {
  if (!DOM.toastContainer) return;
  const t = document.createElement('div');
  t.className = `qb-toast ${type}`;
  const icon = type === 'success' ? 'bi-check-circle-fill text-success'
             : type === 'error'   ? 'bi-exclamation-circle-fill text-danger'
             : type === 'warning' ? 'bi-exclamation-triangle-fill text-warning'
             :                      'bi-info-circle-fill text-info';
  t.innerHTML = `<i class="bi ${icon}"></i> <span>${escHtml(message)}</span>`;
  DOM.toastContainer.appendChild(t);
  setTimeout(() => {
    t.style.opacity = '0'; t.style.transform = 'translateY(8px)';
    t.style.transition = 'all 0.25s ease';
    setTimeout(() => t.remove(), 300);
  }, 4000);
}

/* ====================================================================
   OFFLINE SUPPORT
   Firestore keeps a local cache (js/firebase.js). Offline, reads come from
   that cache and writes are queued and sync when the connection returns.
   A queued write's promise only resolves when the SERVER confirms, so we
   must not await it offline, or the button would hang.
   ==================================================================== */
const NEEDS_INTERNET = 'Needs internet';
const WRITE_WAIT_MS = 5000;   // online but no server answer by then = treat as queued

/* Network state. `cacheOffline` covers "Wi-Fi connected but no internet": the
   browser still says online (navigator.onLine is often true on Windows when
   there are virtual network adapters), but Firestore can only give cached data. */
const NET = {
  fromCache: {},          // { incidents: bool, activity: bool }
  cacheOffline: false,
  cacheTimer: null,
  hideTimer: null,
  retryTimer: null,
  lastDown: null,
};
const isOffline = () => !navigator.onLine || NET.cacheOffline;

/**
 * Run a Firestore write. Online: wait for the server like before (returns 'synced').
 * Offline, or no answer within WRITE_WAIT_MS: do not block; the write stays queued
 * in the cache (returns 'queued'). A later rejection is still shown as an error.
 */
async function commitWrite(promise, label) {
  const report = (err) => {
    console.error(label + ' failed:', err);
    showToast(label + ' failed: ' + (err && err.message), 'error');
  };
  if (isOffline()) { promise.catch(report); return 'queued'; }
  let timer;
  const timeout = new Promise(res => { timer = setTimeout(() => res('queued'), WRITE_WAIT_MS); });
  const result = await Promise.race([promise.then(() => 'synced'), timeout]).finally(() => clearTimeout(timer));
  if (result === 'queued') promise.catch(report);
  return result;
}
function toastWrite(result, successMsg) {
  if (result === 'queued') showToast('Saved offline, will sync. ' + successMsg, 'warning');
  else showToast(successMsg, 'success');
}

/* Reads: offline, answer from the cache at once instead of waiting ~10 s for
   Firestore to give up on the server. Online, same as before (with a timeout). */
async function withCacheFallback(serverRead, cacheRead, isUsable) {
  if (isOffline()) {
    try { const c = await cacheRead(); if (isUsable(c)) return c; } catch { /* not cached */ }
  }
  const timeout = new Promise(res => setTimeout(() => res(null), 4000));
  const server = serverRead();
  server.catch(() => {});   // if we answer from the cache, a late server error is not "unhandled"
  const first = await Promise.race([server, timeout]);
  if (first) return first;
  try { const c = await cacheRead(); if (isUsable(c)) return c; } catch { /* not cached */ }
  return server;
}
const readDoc  = (ref) => withCacheFallback(() => getDoc(ref),  () => getDocFromCache(ref),  s => s.exists());
const readDocs = (q)   => withCacheFallback(() => getDocs(q),   () => getDocsFromCache(q),   s => !s.empty);

/* Banner: "Offline. Showing saved data..." / "Back online. All changes synced." */
const OFFLINE_TEXT = 'Offline. Showing saved data. Your changes will sync when you reconnect.';
function netBannerEl() { return document.getElementById('qbNetBanner'); }
function setNetBanner(state, text) {
  const el = netBannerEl();
  if (!el) return;
  clearTimeout(NET.hideTimer);
  setSyncPill(state);
  if (!state) { el.hidden = true; el.className = 'qb-net-banner'; return; }
  el.className = 'qb-net-banner is-' + state;
  el.querySelector('.qb-net-banner-icon').className = 'qb-net-banner-icon bi ' +
    (state === 'offline' ? 'bi-wifi-off' : state === 'syncing' ? 'bi-arrow-repeat' : 'bi-cloud-check');
  el.querySelector('.qb-net-banner-text').textContent = text;
  el.hidden = false;
}
/* Top-bar status pill: SYNCED / SYNCING / OFFLINE (was always "SYNCED"). */
function setSyncPill(state) {
  const mode = state === 'offline' ? 'offline' : state === 'syncing' ? 'syncing' : 'synced';
  const label = mode === 'offline' ? 'OFFLINE' : mode === 'syncing' ? 'SYNCING' : 'SYNCED';
  [['statusDutyPill', label], ['mobileStatusPill', 'BFP SAR • ' + label]].forEach(([id, text]) => {
    const pill = document.getElementById(id);
    if (!pill) return;
    pill.classList.toggle('is-offline', mode === 'offline');
    pill.classList.toggle('is-syncing', mode === 'syncing');
    const t = pill.querySelector('[data-sync-text]');
    if (t) t.textContent = text;
  });
}

/* Quick internet check every 5 s while the browser claims to be online.
   Windows often keeps navigator.onLine true after the internet drops, and
   Firestore can take 10+ s to notice. gstatic is the host the Firebase SDK
   loads from, so if it is unreachable the dashboard is offline anyway.
   Sends nothing but an empty request. */
const PROBE_URL = 'https://www.gstatic.com/generate_204';
let probing = false;
async function probeInternet() {
  if (probing || !navigator.onLine || document.hidden) return;
  probing = true;
  const ctl = new AbortController();
  const timer = setTimeout(() => ctl.abort(), 4000);
  try {
    await fetch(PROBE_URL, { mode: 'no-cors', cache: 'no-store', signal: ctl.signal });
    if (NET.cacheOffline) {
      if (showingCacheOnly()) reconnectFirestore();          // internet is back: reconnect now
      else { NET.cacheOffline = false; updateNetBanner(); }
    }
  } catch {
    if (!NET.cacheOffline) { NET.cacheOffline = true; updateNetBanner(); }
  } finally {
    clearTimeout(timer);
    probing = false;
  }
}
setInterval(probeInternet, 5000);
document.addEventListener('visibilitychange', () => { if (!document.hidden) probeInternet(); });

function showingCacheOnly() {
  return Object.values(NET.fromCache).some(Boolean);
}
/* Make Firestore try the server now instead of waiting out its retry backoff
   (it can wait up to a minute between attempts). */
let reconnecting = false;
function reconnectFirestore() {
  if (reconnecting || !navigator.onLine) return;
  reconnecting = true;
  disableNetwork(db).then(() => enableNetwork(db))
    .catch(err => console.warn('Firestore reconnect failed:', err && err.message))
    .finally(() => { reconnecting = false; });
}
/* Back-online sequence. Every offline -> online change starts a new run:
   "Syncing your changes..." until queued writes are confirmed and the server has
   answered, then "All changes synced." for 4 s. Going offline again cancels the
   run, and the next reconnect starts a fresh one, so the message never gets lost. */
let backOnlineRun = 0;
const serverWaiters = [];
function waitForServer(ms) {
  return new Promise(resolve => {
    if (!showingCacheOnly()) return resolve(true);
    const done = () => { clearTimeout(timer); resolve(true); };
    const timer = setTimeout(() => {
      const i = serverWaiters.indexOf(done);
      if (i >= 0) serverWaiters.splice(i, 1);
      resolve(false);
    }, ms);
    serverWaiters.push(done);
  });
}
function startBackOnline() {
  const run = ++backOnlineRun;
  setNetBanner('syncing', 'Back online. Syncing your changes…');
  (async () => {
    try { await waitForPendingWrites(db); }
    catch (err) { console.warn('waitForPendingWrites failed:', err && err.message); }
    await waitForServer(10000);
    if (run !== backOnlineRun || isOffline()) return;   // went offline again meanwhile
    setNetBanner('online', 'Back online. All changes synced.');
    NET.hideTimer = setTimeout(() => { if (run === backOnlineRun) setNetBanner(null); }, 4000);
  })();
}

function updateNetBanner() {
  const down = isOffline();
  const cameBack = NET.lastDown === true && !down;
  if (down !== NET.lastDown) { NET.lastDown = down; applyNetworkToAccounts(); }

  // While we think we are offline but the browser says online, retry every 15 s.
  if (NET.cacheOffline && navigator.onLine) {
    if (!NET.retryTimer) NET.retryTimer = setInterval(reconnectFirestore, 15000);
  } else if (NET.retryTimer) { clearInterval(NET.retryTimer); NET.retryTimer = null; }

  if (down) {
    backOnlineRun++;                       // cancel a running back-online sequence
    setNetBanner('offline', OFFLINE_TEXT);
    return;
  }
  if (showingCacheOnly()) {
    // A cached snapshot comes first on every normal load; only call it offline
    // if the server has not answered after a few seconds.
    if (!NET.cacheTimer) {
      NET.cacheTimer = setTimeout(() => {
        NET.cacheTimer = null;
        if (showingCacheOnly() && navigator.onLine) { NET.cacheOffline = true; updateNetBanner(); }
      }, 6000);
    }
  } else if (NET.cacheTimer) { clearTimeout(NET.cacheTimer); NET.cacheTimer = null; }

  if (cameBack) startBackOnline();
}
function setListenerCache(name, fromCache) {
  // Server data, then cache-only: Firestore itself has already noticed the lost
  // connection, so call it offline now (the 6 s wait is only for the first load).
  if (fromCache === true && NET.fromCache[name] === false && !reconnecting) NET.cacheOffline = true;
  if (fromCache === null) delete NET.fromCache[name];   // listener stopped (error)
  else NET.fromCache[name] = fromCache;
  if (!showingCacheOnly()) {
    NET.cacheOffline = false;                            // the server answered
    serverWaiters.splice(0).forEach(fn => fn());
  }
  updateNetBanner();
}
window.addEventListener('online', () => {
  NET.cacheOffline = false;
  reconnectFirestore();
  updateNetBanner();
});
window.addEventListener('offline', updateNetBanner);

const PENDING_TAG = '<span class="qb-tag-pending" title="Saved on this computer. Not on the server yet."><i class="bi bi-cloud-arrow-up"></i> Pending sync</span>';

/* ====================================================================
   LAST SYNCED INDICATOR
   ==================================================================== */
function updateLastSynced() {
  S.lastSyncTime = new Date();
  const str = S.lastSyncTime.toLocaleTimeString('en-PH', { hour: '2-digit', minute: '2-digit', second: '2-digit' });
  const txt = `LAST SYNCED: ${str}`;
  if (DOM.overviewLastSyncedText) DOM.overviewLastSyncedText.textContent = txt;
  if (DOM.lastSyncedGlobal)      DOM.lastSyncedGlobal.textContent = `Last synced: ${str}`;
}

/* ====================================================================
   AUTH STATE CHECK
   ==================================================================== */
onAuthStateChanged(auth, async (user) => {
  if (!user) {
    window.location.href = 'login.html';
    return;
  }

  try {
    const snap = await readDoc(doc(db, 'responders', user.uid));
    if (!snap.exists() || snap.data().role !== 'head_responder' || snap.data().active === false) {
      await signOut(auth);
      window.location.href = 'login.html';
      return;
    }
    S.user = user;
    S.responder = { id: snap.id, ...snap.data() };

    updateResponderUI();
    await loadReferenceData();
    populateFilterDropdowns();
    startIncidentListener();
    startActivityFeedListener();

    // hide overlay
    if (DOM.authOverlay) DOM.authOverlay.style.display = 'none';
  } catch (err) {
    console.error('Auth verification failed:', err);
    showToast('Session verification failed: ' + err.message, 'error');
    const msg = document.getElementById('authLoadingMsg');
    if (msg) msg.textContent = 'Could not verify your session.';
    const retry = document.getElementById('authRetryBtn');
    if (retry) retry.hidden = false;
  }
});

// Failsafe: never trap the user on the auth loading overlay
setTimeout(() => {
  if (!DOM.authOverlay || DOM.authOverlay.style.display === 'none') return;
  DOM.authOverlay.classList.add('is-slow');
  const msg = document.getElementById('authLoadingMsg');
  if (msg) msg.textContent = 'This is taking longer than expected. Check your connection.';
  const retry = document.getElementById('authRetryBtn');
  if (retry) retry.hidden = false;
}, 10000);

/* ====================================================================
   RESPONDER UI
   ==================================================================== */
function updateResponderUI() {
  const r = S.responder;
  if (!r) return;
  const fullName = `${r.first_name || ''} ${r.last_name || ''}`.trim() || 'Head Responder';
  const code = r.responder_code || 'N/A';

  if (DOM.headerResponderName) DOM.headerResponderName.textContent = fullName;
  if (DOM.headerResponderId)   DOM.headerResponderId.textContent   = `RESPONDER ID • ${code}`;
  if (DOM.dropdownName)        DOM.dropdownName.textContent        = fullName;
  if (DOM.dropdownRole)        DOM.dropdownRole.textContent        = 'BFP Head Responder';
  if (DOM.mobileResponderName) DOM.mobileResponderName.textContent = fullName;
  if (DOM.mobileResponderId)   DOM.mobileResponderId.textContent   = `Head Responder • ${code}`;

  // Sub-bar
  if (r.squad_id && S.squads[r.squad_id]) {
    const sq = S.squads[r.squad_id];
    if (DOM.subBarSquadLabel) DOM.subBarSquadLabel.textContent = sq.squad_label || r.squad_id;
  } else {
    if (DOM.subBarSquadLabel) DOM.subBarSquadLabel.textContent = 'BFP SAR Operations';
  }
  if (DOM.subBarResponderInfo) {
    DOM.subBarResponderInfo.textContent = `Commander: ${fullName} (${code})`;
  }
}

/* ====================================================================
   LOAD REFERENCE DATA (cached after first read)
   ==================================================================== */
async function loadReferenceData() {
  try {
    const [locSnap, squadSnap, stationSnap, respSnap] = await Promise.all([
      readDocs(collection(db, 'locations')),
      readDocs(collection(db, 'squads')),
      readDocs(collection(db, 'stations')),
      readDocs(collection(db, 'responders')),
    ]);
    locSnap.forEach(d     => { S.locations[d.id]   = d.data(); });
    squadSnap.forEach(d   => { S.squads[d.id]      = d.data(); });
    stationSnap.forEach(d => { S.stations[d.id]    = d.data(); });
    respSnap.forEach(d    => { S.responders[d.id]   = d.data(); });

    // Re-update sub-bar now that squads are loaded
    updateResponderUI();
    return true;
  } catch (err) {
    console.error('Failed to load reference data:', err);
    showToast('Could not load reference data: ' + err.message, 'error');
    return false;
  }
}

/* ====================================================================
   POPULATE FILTER DROPDOWNS
   ==================================================================== */
function populateFilterDropdowns() {
  const locOpts = Object.entries(S.locations)
    .map(([id, l]) => `<option value="${id}">${escHtml(l.location_name)}</option>`)
    .join('');
  if (DOM.reportLocationSelect) {
    DOM.reportLocationSelect.innerHTML =
      '<option value="ALL">All</option>' + locOpts;
  }
}

/* ====================================================================
   INCIDENT LISTENER (onSnapshot — synced, not "live")
   ==================================================================== */
// Bell, unread count, toast and beep for new SOS/reports and changes made from the phones.
let notifier = null;
function startIncidentListener() {
  if (!notifier) notifier = createNotifier({
    myUid: () => S.user?.uid || null,
    squadLabel, responderName,
    openIncident: (id) => openIncidentDetail(id),
    toast: (msg, type) => showToast(msg, type),
  });
  else notifier.reset();
  // Ordering by either schema's timestamp on the server excludes the other schema.
  const unsub = onSnapshot(collection(db, 'incidents'), { includeMetadataChanges: true }, (snap) => {
    S.incidents = snap.docs.map(doc => {
      // 'estimate' shows a local time for a queued serverTimestamp instead of a blank
      const data = doc.data({ serverTimestamps: 'estimate' });
      const rawStatus = typeof data.status === 'string' ? data.status : '';
      const norm = normStatus(rawStatus);
      // _upperStatus remembers how the doc stores status so writes keep the same format
      const base = { ...data, id: doc.id, status: norm, _upperStatus: rawStatus !== '' && rawStatus === rawStatus.toUpperCase(),
        _pending: doc.metadata.hasPendingWrites };
      if (data.sourceType === 'beacon') {
        return {
          ...base,
          source_type: 'beacon',
          date_reported: data.createdAt ?? data.detectedAt,
          status_updated_at: data.updatedAt ?? data.status_updated_at,
          description: data.triggerReason
        };
      }
      if (!data.reporterUid) return base;
      return {
        ...base,
        source_type: 'civilian_report',
        date_reported: data.createdAt ?? data.date_reported,
        status_updated_at: data.updatedAt ?? data.status_updated_at,
        description: data.incidentType ?? data.description,
        location_note: data.landmark || data.location_note,
        people_count: data.peopleCount ?? data.people_count
      };
    }).sort((a, b) => (b.date_reported?.toMillis?.() ?? 0) - (a.date_reported?.toMillis?.() ?? 0));
    // Only a server answer counts as "synced"; cached data keeps the old time.
    if (!snap.metadata.fromCache) updateLastSynced();
    setListenerCache('incidents', snap.metadata.fromCache);
    renderIncidentOverview();
    renderReports();
    refreshOpenDetailModal();
    try { notifier.ingest(snap); } catch (e) { console.error('Notifications error:', e); }
  }, (err) => {
    console.error('Incidents listener error:', err);
    setListenerCache('incidents', null);
    showToast('Incident data error: ' + err.message, 'error');
    if (err.message && err.message.includes('index')) {
      console.error('Index required — follow the link above to create it.');
    }
  });
  S._unsubs.push(unsub);
}

/* ====================================================================
   ACTIVITY FEED LISTENER (collection-group on statusHistory)
   ==================================================================== */
function startActivityFeedListener() {
  const q = query(
    collectionGroup(db, 'statusHistory'),
    orderBy('synced_at', 'desc'),
    limit(50)
  );
  const unsub = onSnapshot(q, { includeMetadataChanges: true }, (snap) => {
    S.activityFeed = [];
    snap.forEach(d => {
      const incidentId = d.ref.parent.parent ? d.ref.parent.parent.id : '?';
      const data = d.data({ serverTimestamps: 'estimate' });
      S.activityFeed.push({ id: d.id, incidentId, ...data, status: normStatus(data.status), _pending: d.metadata.hasPendingWrites });
    });
    if (!snap.metadata.fromCache) updateLastSynced();
    setListenerCache('activity', snap.metadata.fromCache);
    renderActivityFeed();
  }, (err) => {
    console.error('Activity feed error:', err);
    setListenerCache('activity', null);
    if (err.message && err.message.includes('requires an index')) {
      console.error('▶ Firestore index required. Follow the link in the error above.');
    }
    showToast('Activity feed error: ' + err.message, 'error');
  });
  S._unsubs.push(unsub);
}

/* ====================================================================
   VIEW 1: SYNCED INCIDENT OVERVIEW
   ==================================================================== */
function renderIncidentOverview() {
  if (!DOM.incidentListContainer) return;

  // Apply filters
  let filtered = S.incidents.filter(inc => {
    if (isIncidentClosed(inc)) return false;
    if (S.overviewStatus !== 'ALL' && inc.status !== S.overviewStatus) return false;
    return true;
  });

  // Count
  if (DOM.activeIncidentsCountLabel) {
    DOM.activeIncidentsCountLabel.textContent =
      `Displaying ${filtered.length} Incident${filtered.length === 1 ? '' : 's'}`;
  }
  if (DOM.mobileActiveCountBadge) {
      DOM.mobileActiveCountBadge.textContent =
      S.incidents.filter(i => !isIncidentClosed(i)).length;
  }

  // Empty state
  if (filtered.length === 0) {
    DOM.incidentListContainer.innerHTML = `
      <div class="qb-card p-4 text-center" style="color:var(--qb-text-light);">
        <i class="bi bi-inbox fs-1"></i>
        <p class="mt-2 mb-0">${S.incidents.length === 0
          ? 'No incidents have been synced yet. Incidents will appear here once reported through QuakeBand.'
          : 'No active incidents — all synced incidents have been rescued. See the Reports view for the full record.'}</p>
      </div>`;
    return;
  }

  // Newest first (S.incidents is already sorted by date_reported desc)
  const html = filtered.map(renderIncidentCard).join('');

  DOM.incidentListContainer.innerHTML = html;

  // Attach click handlers
  DOM.incidentListContainer.querySelectorAll('.qb-incident-card').forEach(card => {
    card.addEventListener('click', () => openIncidentDetail(card.dataset.incidentId));
  });
  DOM.incidentListContainer.querySelectorAll('.btn-review-trigger').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.stopPropagation();
      openIncidentDetail(btn.dataset.id);
    });
  });
}

function renderIncidentCard(inc) {
  const isBeacon = inc.source_type === 'beacon';
  const sLabel = statusLabel(inc.status, inc.source_type);
  const accent = statusAccent(inc.status);
  const pillCls = statusPillClass(inc.status);
  const loc = incidentLocation(inc);
  const locNote = inc.location_note || '';
  const cat = categoryLabel(inc.description);
  const lastUpdater = inc.status_updated_by ? responderName(inc.status_updated_by) : '';
  const responding = inc.respondingUid ? responderName(inc.respondingUid) : '';
  const reading = beaconReading(inc);
  const lastUpdate = inc.status_updated_at ? formatTsShort(inc.status_updated_at) : '';

  return `
    <article class="qb-incident-card accent-${accent}" data-incident-id="${escHtml(inc.id)}" style="cursor:pointer;">
      <div class="qb-card-top-row">
        <div class="qb-card-left-tags">
          <span class="qb-incident-id">${escHtml(inc.id)}</span>
          <span class="qb-tag-category">${escHtml(cat)}</span>
          ${inc._pending ? PENDING_TAG : ''}
        </div>
        <div class="qb-card-right-tags">
          <span class="qb-tag-source">
            <i class="bi ${isBeacon ? 'bi-broadcast-pin' : 'bi-people'}"></i>
            ${escHtml(sourceLabel(inc.source_type))}
          </span>
          <span class="qb-tag-status-pill ${pillCls}">${escHtml(sLabel)}</span>
        </div>
      </div>
      <div class="qb-card-main-content">
        <div class="qb-card-info-col">
          <div class="qb-card-meta-line">
            <span><i class="bi bi-clock"></i> ${formatTs(inc.date_reported)}</span>
            <span><i class="bi bi-geo-alt"></i> ${escHtml(loc)}</span>
          </div>
          <h2 class="qb-card-incident-heading">
            <i class="bi bi-send text-red"></i> ${escHtml(loc)}${locNote ? ' — ' + escHtml(locNote) : ''}
          </h2>
          <p class="qb-card-incident-desc">${assignedTeam(inc)
            ? `Team: <strong>${escHtml(assignedTeam(inc))}</strong> · `
            : '<strong class="text-red">No team assigned</strong> · '}${responding
            ? `Responding: <strong>${escHtml(responding)}</strong>`
            : 'Nobody responding yet'}${lastUpdater
            ? ` · Last update: ${escHtml(sLabel)} by ${escHtml(lastUpdater)} — ${lastUpdate}`
            : (inc.people_count ? ` · ${escHtml(inc.people_count)} person(s) reported` : '')}</p>
          ${reading ? `<p class="qb-card-incident-desc"><i class="bi bi-heart-pulse"></i> ${escHtml(reading)}${inc.lastDetectedAt ? ' · last detected ' + formatTsShort(inc.lastDetectedAt) : ''}</p>` : ''}
        </div>
        <div class="qb-card-action-block">
          <span class="qb-incident-info-label">BARANGAY</span>
          <span class="qb-incident-info-highlight">${escHtml(incidentBarangay(inc))}</span>
          <button type="button" class="qb-btn-review-incident btn-review-trigger" data-id="${escHtml(inc.id)}">
            View Details &rarr;
          </button>
        </div>
      </div>
    </article>`;
}

// Filter event listeners
if (DOM.filterStatusSelect) {
  DOM.filterStatusSelect.addEventListener('change', function () {
    S.overviewStatus = this.value;
    renderIncidentOverview();
  });
}

/* ====================================================================
   VIEW 2: ACTIVITY FEED
   ==================================================================== */
function renderActivityFeed() {
  if (!DOM.activityFeedList) return;

  if (S.activityFeed.length === 0) {
    DOM.activityFeedList.innerHTML = `
      <div class="qb-card p-4 text-center" style="color:var(--qb-text-light);">
        <i class="bi bi-clock-history fs-1"></i>
        <p class="mt-2 mb-0">No status updates have been synced yet. Updates will appear here as responders change incident statuses.</p>
      </div>`;
    if (DOM.activityCountLabel) DOM.activityCountLabel.textContent = '0 Synced Updates';
    return;
  }

  if (DOM.activityCountLabel) DOM.activityCountLabel.textContent = `${S.activityFeed.length} Synced Updates`;

  let html = '';
  S.activityFeed.forEach(entry => {
    // Look up the parent incident to get source_type
    const parentInc = S.incidents.find(i => i.id === entry.incidentId);
    const sourceType = parentInc ? parentInc.source_type : 'civilian_report';
    const sLabel = statusLabel(entry.status, sourceType);
    const rName = responderName(entry.changed_by);
    const dotCls = entry.status === 'reported' ? 'dot-red'
                 : entry.status === 'located'  ? 'dot-blue'
                 : entry.status === 'attended'  ? 'dot-yellow'
                 : entry.status === 'rescued'   ? 'dot-green'
                 : 'dot-blue';
    const typeCls = entry.status === 'reported' ? 'type-red'
                  : entry.status === 'located'  ? 'type-blue'
                  : entry.status === 'attended'  ? 'type-yellow'
                  : entry.status === 'rescued'   ? 'type-cyan'
                  : 'type-blue';
    // Opens the same incident detail as the Overview (read-only when closed), with photo proof and history.
    const canOpen = !!parentInc;
    const openAttrs = canOpen
      ? ` is-link" role="button" tabindex="0" data-incident-id="${escHtml(entry.incidentId)}" aria-label="Open incident ${escHtml(entry.incidentId)}`
      : '';

    html += `
      <div class="qb-activity-item">
        <div class="qb-activity-dot ${dotCls}"></div>
        <div class="qb-activity-card${openAttrs}">
          <div class="qb-activity-header">
            <div class="qb-activity-type-tags">
              <span class="qb-tag-activity-type ${typeCls}">STATUS UPDATE</span>
              <span class="qb-activity-ref">REF: ${escHtml(entry.incidentId)}</span>
              ${entry._pending ? PENDING_TAG : ''}
            </div>
            <span class="qb-activity-timestamp">${formatTsShort(entry.synced_at)}</span>
          </div>
          <h3 class="qb-activity-title">Status changed to ${escHtml(sLabel)}</h3>
          <p class="qb-activity-body-text">
            Updated by <strong>${escHtml(rName)}</strong>
            ${entry.event_time ? ` — Event time: ${formatTs(entry.event_time)}` : ''}
          </p>
          <div class="qb-activity-meta-footer">
            <span><i class="bi bi-person-fill"></i> ${escHtml(rName)}</span>
            ${entry.synced_at && !entry._pending ? ` • <span><i class="bi bi-cloud-check"></i> Synced: ${formatTsShort(entry.synced_at)}</span>` : ''}
            ${canOpen ? '<span class="qb-activity-open">View incident</span>' : ''}
          </div>
        </div>
      </div>`;
  });

  DOM.activityFeedList.innerHTML = html;
}

// One listener for the whole feed (items are re-rendered on every snapshot).
if (DOM.activityFeedList) {
  const openFromFeed = (card) => { if (card) openIncidentDetail(card.dataset.incidentId); };
  DOM.activityFeedList.addEventListener('click', (e) => openFromFeed(e.target.closest('.qb-activity-card.is-link')));
  DOM.activityFeedList.addEventListener('keydown', (e) => {
    if (e.key !== 'Enter' && e.key !== ' ') return;
    const card = e.target.closest('.qb-activity-card.is-link');
    if (card) { e.preventDefault(); openFromFeed(card); }
  });
}

/* ====================================================================
   VIEW 3: REPORTS (with filters + CSV export)
   ==================================================================== */
function getFilteredReports() {
  return S.incidents.filter(inc => {
    // Date range
    if (DOM.reportDateFrom && DOM.reportDateFrom.value) {
      const from = new Date(DOM.reportDateFrom.value + 'T00:00:00');
      const reported = inc.date_reported ? (inc.date_reported.toDate ? inc.date_reported.toDate() : new Date(inc.date_reported)) : null;
      if (reported && reported < from) return false;
    }
    if (DOM.reportDateTo && DOM.reportDateTo.value) {
      const to = new Date(DOM.reportDateTo.value + 'T00:00:00');
      to.setHours(23, 59, 59, 999);
      const reported = inc.date_reported ? (inc.date_reported.toDate ? inc.date_reported.toDate() : new Date(inc.date_reported)) : null;
      if (reported && reported > to) return false;
    }
    // Status
    const sVal = DOM.reportStatusSelect ? DOM.reportStatusSelect.value : 'ALL';
    if (sVal !== 'ALL' && inc.status !== sVal) return false;
    // Location
    const lVal = DOM.reportLocationSelect ? DOM.reportLocationSelect.value : 'ALL';
    if (lVal !== 'ALL' && incidentAreaId(inc) !== lVal &&
        (inc.barangay || '').trim().toLowerCase() !== (S.locations[lVal]?.location_name || '').toLowerCase()) return false;

    return true;
  });
}

function renderReports() {
  if (!DOM.reportsListContainer) return;

  const filtered = getFilteredReports();
  if (DOM.reportsCountLabel) DOM.reportsCountLabel.textContent = `${filtered.length} Incident${filtered.length === 1 ? '' : 's'}`;

  if (filtered.length === 0) {
    DOM.reportsListContainer.innerHTML = `
      <div class="qb-card p-4 text-center" style="color:var(--qb-text-light);">
        <i class="bi bi-file-earmark-x fs-1"></i>
        <p class="mt-2 mb-0">${S.incidents.length === 0
          ? 'No incidents have been synced yet.'
          : 'No incidents match the selected filters.'}</p>
      </div>`;
    return;
  }

  let html = '';
  filtered.forEach((inc, index) => {
    const sLabel = statusLabel(inc.status, inc.source_type);
    const badgeCls = inc.status === 'rescued' ? 'qb-badge-rescued' : 'qb-tag-status-pill ' + statusPillClass(inc.status);
    const dotCls = inc.status === 'rescued' ? 'qb-dot-green' : '';

    html += `
      <div class="qb-report-card" data-report-id="${escHtml(inc.id)}">
        <div class="qb-report-header">
          <div class="qb-report-header-left">
            <span>${escHtml(inc.id)}</span>
            <span>•</span>
            <span class="${badgeCls}">${dotCls ? '<span class="' + dotCls + '"></span> ' : ''}${escHtml(sLabel)}</span>
            ${inc._pending ? PENDING_TAG : ''}
          </div>
          <span class="qb-report-time"><i class="bi bi-clock"></i> ${formatTs(inc.date_reported)}</span>
        </div>
        <div class="qb-report-body">
          <div class="qb-report-info-col">
            <div class="qb-report-nature">
              <i class="bi ${inc.source_type === 'beacon' ? 'bi-broadcast-pin' : 'bi-people'}"></i>
              ${escHtml(categoryLabel(inc.description))} — ${escHtml(sourceLabel(inc.source_type))}
            </div>
            <p class="qb-report-desc">${escHtml(incidentLocation(inc))}${inc.location_note ? ' — ' + escHtml(inc.location_note) : ''}</p>
            <div class="qb-report-squad-tag">
              <i class="bi bi-person-fill"></i> Last update by: <strong>${escHtml(responderName(inc.status_updated_by))}</strong>
            </div>
          </div>
          <div class="qb-report-result-col">
            <div class="qb-result-header">
              <span>STATUS</span>
            </div>
            <div class="qb-result-number">${escHtml(sLabel)}</div>
            <button type="button" class="qb-btn-view-report btn-view-report-detail" data-id="${escHtml(inc.id)}">
              <i class="bi bi-file-earmark-text"></i> View Details
            </button>
          </div>
        </div>
      </div>`;
  });

  DOM.reportsListContainer.innerHTML = html;

  // Attach listeners
  DOM.reportsListContainer.querySelectorAll('.btn-view-report-detail').forEach(btn => {
    btn.addEventListener('click', () => openIncidentDetail(btn.dataset.id));
  });
}

// Apply filters button
if (DOM.btnApplyReportFilters) {
  DOM.btnApplyReportFilters.addEventListener('click', renderReports);
}

// Quote a CSV cell; prefix a quote if it would be read as a formula by Excel/Sheets
// (location notes come from civilian reports, so they are untrusted text).
function csvCell(value) {
  let str = String(value ?? '');
  if (/^[=+\-@\t\r]/.test(str)) str = "'" + str;
  return `"${str.replace(/"/g, '""')}"`;
}

// CSV Export
if (DOM.btnExportCSV) {
  DOM.btnExportCSV.addEventListener('click', () => {
    const filtered = getFilteredReports();
    if (filtered.length === 0) {
      showToast('No data to export.', 'info');
      return;
    }

    const headers = ['Report Code','Source','Category','Barangay','Location','Location Note','Team','Responding','Status','Date Reported','Last Updated By','Last Updated At'];
    const rows = filtered.map(inc => [
      inc.id,
      sourceLabel(inc.source_type),
      categoryLabel(inc.description),
      incidentBarangay(inc),
      incidentLocation(inc),
      inc.location_note || '',
      assignedTeam(inc),
      inc.respondingUid ? responderName(inc.respondingUid) : '',
      statusLabel(inc.status, inc.source_type),
      inc.date_reported ? (inc.date_reported.toDate ? inc.date_reported.toDate().toISOString() : '') : '',
      responderName(inc.status_updated_by),
      inc.status_updated_at ? (inc.status_updated_at.toDate ? inc.status_updated_at.toDate().toISOString() : '') : ''
    ]);

    const csvContent = [headers, ...rows]
      .map(row => row.map(csvCell).join(','))
      .join('\n');

    const blob = new Blob(['\uFEFF' + csvContent], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `quakeband_incidents_${new Date().toISOString().slice(0, 10)}.csv`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    showToast(`Exported ${filtered.length} incident(s) to CSV.`, 'success');
  });
}


/* ====================================================================
   INCIDENT DETAIL MODAL (with actions)
   ==================================================================== */
async function openIncidentDetail(incidentId) {
  const inc = S.incidents.find(i => i.id === incidentId);
  if (!inc) return;

  const sLabel = statusLabel(inc.status, inc.source_type);

  if (DOM.modalIncidentTitle) DOM.modalIncidentTitle.textContent = `${inc.id} — ${categoryLabel(inc.description)}`;

  const reading = beaconReading(inc);
  const coords = reportCoords(inc);
  // v8: photoTakenAt / photoTimeSource are parallel to photos (time the photo was taken, or picked).
  const photoEntries = Array.isArray(inc.photos)
    ? inc.photos.map((b, i) => ({ u: photoUrl(b), t: inc.photoTakenAt?.[i], s: inc.photoTimeSource?.[i] })).filter(e => e.u) : [];
  const photos = photoEntries.map(e => e.u);
  const squadIds = Object.keys(S.squads).sort((a, b) => squadLabel(a).localeCompare(squadLabel(b)));
  const teamOptions = (inc.assignedSquad ? '' : '<option value="">Select a team…</option>') + squadIds
    .map(id => `<option value="${escHtml(id)}" ${id === inc.assignedSquad || (!inc.assignedSquad && squadIds.length === 1) ? 'selected' : ''}>${escHtml(squadLabel(id))}</option>`).join('');
  const teamInfo = inc.assignedSquad
    ? `Assigned ${formatTsShort(inc.assignedAt)} by ${escHtml(responderName(inc.assignedBy))}`
    : 'Not assigned to a team yet';

  // Build status options. v6: a beacon incident can be closed as a false alarm, and a false alarm reopened.
  const falseAlarm = isFalseAlarm(inc);
  const choices = falseAlarm ? ['false_alarm', 'reported', 'located', 'attended']
    : ['reported', 'located', 'attended', 'rescued'].concat(inc.source_type === 'beacon' ? ['false_alarm'] : []);
  let statusOptions = '';
  choices.forEach(s => {
    const lbl = falseAlarm && s !== 'false_alarm' ? 'Reopen as ' + statusLabel(s, inc.source_type) : statusLabel(s, inc.source_type);
    const sel = inc.status === s ? 'selected' : '';
    statusOptions += `<option value="${s}" ${sel}>${escHtml(lbl)}</option>`;
  });

  const closed = isIncidentClosed(inc) && !falseAlarm;   // a false alarm stays editable (reopen only)

  const body = `
    <div class="p-2">
      <!-- Incident Info -->
      <div class="d-flex justify-content-between align-items-center pb-2 mb-3 border-bottom">
        <div>
          <h5 class="mb-0 fw-bold">${escHtml(inc.id)}</h5>
          <small class="text-muted">${escHtml(sourceLabel(inc.source_type))} • ${escHtml(categoryLabel(inc.description))}</small>
        </div>
        <span class="badge ${statusBadgeClass(inc.status)} px-3 py-2">${escHtml(sLabel)}</span>
      </div>

      ${falseAlarm ? `
      <div class="alert alert-secondary d-flex align-items-center gap-2 mb-3" role="alert">
        <i class="bi bi-slash-circle"></i>
        <div>
          <strong>Closed as a false alarm.</strong>
          ${inc.falseAlarmReason ? 'Reason: ' + escHtml(inc.falseAlarmReason) + '. ' : ''}If this was a mistake, reopen it below with Correct Status.
        </div>
      </div>` : ''}

      ${closed ? `
      <div class="alert alert-success d-flex align-items-center gap-2 mb-3" role="alert">
        <i class="bi bi-check-circle-fill"></i>
        <div>
          <strong>Incident closed — rescued.</strong>
          This record is read-only. The rescued status has been preserved in the system
          and is available in the Reports view and status history.
        </div>
      </div>` : ''}

      <div class="row g-3 mb-3">
        <div class="col-sm-6">
          <div class="bg-light p-3 rounded">
            <small class="text-muted d-block fw-bold">LOCATION</small>
            <span>${escHtml(inc.location_note || incidentLocation(inc))}</span>
            <div class="small text-muted mt-1">${escHtml(incidentBarangay(inc))}${coords ? ` · ${coords.lat.toFixed(5)}, ${coords.lng.toFixed(5)}` : (inc.source_type === 'civilian_report' ? ' · no GPS sent' : '')}</div>
          </div>
        </div>
        <div class="col-sm-6">
          <div class="bg-light p-3 rounded">
            <small class="text-muted d-block fw-bold">DATE REPORTED</small>
            <span>${formatTs(inc.date_reported)}</span>
            ${inc.reported_event_time ? '<div class="small text-muted mt-1">Event time: ' + formatTs(inc.reported_event_time) + '</div>' : ''}
          </div>
        </div>
      </div>
      ${coords ? `
      <div class="qb-map-box mb-3">
        <iframe title="Reporter location map" loading="lazy" referrerpolicy="no-referrer"
          src="https://www.openstreetmap.org/export/embed.html?bbox=${coords.lng - 0.004},${coords.lat - 0.0025},${coords.lng + 0.004},${coords.lat + 0.0025}&amp;layer=mapnik&amp;marker=${coords.lat},${coords.lng}"></iframe>
        <a class="qb-map-link" href="https://www.google.com/maps/search/?api=1&amp;query=${coords.lat},${coords.lng}" target="_blank" rel="noopener">
          <i class="bi bi-box-arrow-up-right"></i> Open in Google Maps</a>
      </div>` : ''}
      ${photos.length || inc.notes || inc.reporterUid ? `
      <div class="bg-light p-3 rounded mb-3">
        <small class="text-muted d-block fw-bold mb-2">FROM THE REPORTER</small>
        ${photos.length ? `<div class="qb-photo-row">${photos.map((u, i) =>
          `<figure class="qb-proof"><button type="button" class="qb-photo" data-photo="${i}" aria-label="Open photo ${i + 1}"><img src="${u}" alt="Photo ${i + 1} from the reporter"></button>${photoEntries[i].t ? `<figcaption>${photoTimeCaption(photoEntries[i].t, photoEntries[i].s)}</figcaption>` : ''}</figure>`).join('')}</div>` : '<div class="small text-muted">No photos sent.</div>'}
        ${inc.notes ? `<p class="mb-1 mt-2">${escHtml(inc.notes)}</p>` : ''}
        ${inc.people_count ? `<div class="small text-muted mt-1">People who need help: ${escHtml(inc.people_count)}</div>` : ''}
        <div class="small mt-2" id="incidentReporterInfo">${inc.reporterUid ? 'Loading reporter…' : ''}</div>
      </div>` : ''}
      <div class="row g-3 mb-3">
        <div class="col-sm-6">
          <div class="bg-light p-3 rounded">
            <small class="text-muted d-block fw-bold">TEAM</small>
            <span>${assignedTeam(inc) ? escHtml(assignedTeam(inc)) : 'Not assigned yet'}</span>
            <div class="small text-muted mt-1">${inc.assignedSquad ? teamInfo : 'Assign the team under Actions'}</div>
          </div>
        </div>
        <div class="col-sm-6">
          <div class="bg-light p-3 rounded">
            <small class="text-muted d-block fw-bold">RESPONDING</small>
            <span>${inc.respondingUid ? escHtml(responderName(inc.respondingUid)) : 'Nobody yet'}</span>
            <div class="small text-muted mt-1">${inc.respondingAt ? 'Since ' + formatTsShort(inc.respondingAt) : 'A responder claims it in the app'}</div>
          </div>
        </div>
      </div>
      ${reading ? `
      <div class="row g-3 mb-3">
        <div class="col-12">
          <div class="bg-light p-3 rounded">
            <small class="text-muted d-block fw-bold">LATEST BEACON READING</small>
            <span>${escHtml(reading)}</span>
            <div class="small text-muted mt-1">Last detected ${formatTs(inc.lastDetectedAt)} · pulse is supplementary information, not a medical reading</div>
          </div>
        </div>
      </div>` : ''}
      <div class="row g-3 mb-3">
        <div class="col-12">
          <div class="bg-light p-3 rounded">
            <small class="text-muted d-block fw-bold">LAST STATUS UPDATE</small>
            <span>${formatTs(inc.status_updated_at)}</span>
            <div class="small text-muted mt-1">By: ${escHtml(responderName(inc.status_updated_by))}</div>
          </div>
        </div>
      </div>

      <hr>

      <!-- ACTIONS -->
      <h6 class="qb-actions-title"><i class="bi bi-gear"></i> Actions</h6>
      ${closed ? `
      <div class="qb-actions-locked">
        <i class="bi bi-lock-fill"></i>
        <span>No further actions are available. This incident is closed and its rescued status is permanently recorded.</span>
      </div>` : `
      <div class="qb-actions-grid">
        ${falseAlarm ? '' : `<div class="qb-action-card">
          <label class="qb-action-label" for="actionTeamSelect"><i class="bi bi-people"></i> Assign Team</label>
          <div class="qb-action-row">
            <select class="qb-action-select" id="actionTeamSelect">${teamOptions}</select>
            <small class="text-muted">${teamInfo}</small>
            <button type="button" class="qb-action-btn qb-action-btn-blue" id="btnAssignTeam">${inc.assignedSquad ? 'Change team' : 'Assign team'}</button>
          </div>
        </div>`}
        <div class="qb-action-card">
          <label class="qb-action-label" for="actionStatusSelect"><i class="bi bi-pencil-square"></i> Correct Status</label>
          <div class="qb-action-row">
            <select class="qb-action-select" id="actionStatusSelect">${statusOptions}</select>
            <button type="button" class="qb-action-btn qb-action-btn-amber" id="btnCorrectStatus">Update</button>
          </div>
        </div>
      </div>`}

      <!-- Status History -->
      <h6 class="fw-bold mb-2 mt-3"><i class="bi bi-camera"></i> Photo Proof</h6>
      <div id="incidentProofContainer" class="mb-3"><p class="text-muted small mb-0">Loading…</p></div>
      <h6 class="fw-bold mb-2"><i class="bi bi-clock-history"></i> Status History</h6>
      <div id="incidentStatusHistoryContainer" style="max-height:200px;overflow-y:auto;">
        <p class="text-muted small">Loading status history…</p>
      </div>
    </div>`;

  if (DOM.modalIncidentBody) DOM.modalIncidentBody.innerHTML = body;
  openDetailId = incidentId;
  openDetailState = detailState(inc);
  if (DOM.incidentDetailModal) DOM.incidentDetailModal.classList.add('show');

  // Load status history for this incident
  loadIncidentStatusHistory(incidentId);

  // Bind action buttons
  const btnCorrectS = document.getElementById('btnCorrectStatus');

  const btnTeam = document.getElementById('btnAssignTeam');
  if (btnTeam) btnTeam.onclick = () => actionAssignTeam(incidentId);
  DOM.modalIncidentBody.querySelectorAll('.qb-photo').forEach(b => {
    b.addEventListener('click', () => { const u = photos[Number(b.dataset.photo)]; if (u) openPhoto(u); });
  });
  loadIncidentExtras(inc);
  if (btnCorrectS) btnCorrectS.onclick = () => actionCorrectStatus(incidentId);
}

let openDetailId = null;
let openDetailState = null;
// 'open', 'rescued' or 'false_alarm': the modal re-renders when an incident is closed or reopened elsewhere.
function detailState(inc) { return inc && isIncidentClosed(inc) ? inc.status : 'open'; }
function refreshOpenDetailModal() {
  if (!openDetailId || !DOM.incidentDetailModal.classList.contains('show')) return;
  const inc = S.incidents.find(i => i.id === openDetailId);
  if (inc && detailState(inc) !== openDetailState) {
    openIncidentDetail(openDetailId); // re-render (read-only when rescued)
  }
}

async function loadIncidentStatusHistory(incidentId) {
  const container = document.getElementById('incidentStatusHistoryContainer');
  if (!container) return;
  try {
    const q = query(
      collection(db, 'incidents', incidentId, 'statusHistory'),
      orderBy('synced_at', 'desc')
    );
    const snap = await readDocs(q);
    if (snap.empty) {
      container.innerHTML = '<p class="text-muted small mb-0">No status history entries yet.</p>';
      return;
    }
    let html = '<div class="list-group list-group-flush">';
    snap.forEach(d => {
      const data = d.data();
      const parentInc = S.incidents.find(i => i.id === incidentId);
      const st = parentInc ? parentInc.source_type : 'civilian_report';
      html += `
        <div class="list-group-item px-0 py-2" style="background:transparent;border-color:var(--qb-border);">
          <div class="d-flex justify-content-between">
            <strong class="small">${escHtml(statusLabel(normStatus(data.status), st))}</strong>
            <small class="text-muted">${formatTsShort(data.synced_at)}</small>
          </div>
          <small class="text-muted">By: ${escHtml(responderName(data.changed_by))}</small>
          ${data.event_time ? '<br><small class="text-muted">Event: ' + formatTsShort(data.event_time) + '</small>' : ''}
        </div>`;
    });
    html += '</div>';
    container.innerHTML = html;
  } catch (err) {
    console.error('Status history load error:', err);
    container.innerHTML = `<p class="text-danger small mb-0">Failed to load: ${escHtml(err.message)}</p>`;
  }
}

/* ====================================================================
   ACTIONS
   ==================================================================== */

// Re-read the incident from Firestore so a stale screen can never edit a rescued record.
// allowFalseAlarm: Correct Status may reopen a false alarm (v6); everything else stays read-only once closed.
async function assertIncidentEditable(incidentId, allowFalseAlarm = false) {
  const local = S.incidents.find(i => i.id === incidentId);
  const locked = (x) => isIncidentClosed(x) && !(allowFalseAlarm && isFalseAlarm(x));
  if (locked(local)) return blockClosed();
  if (isOffline()) return true;   // the cached copy above is all we have; don't wait for the server
  try {
    const timeout = new Promise(res => setTimeout(() => res(null), 5000));
    const snap = await Promise.race([getDoc(doc(db, 'incidents', incidentId)), timeout]);
    if (snap && snap.exists() && locked(snap.data())) return blockClosed();
  } catch (e) { console.warn('Freshness check failed:', e.message); }
  return true;
}
function blockClosed() {
  showToast('This incident is closed and read-only.', 'warning');
  closeDetailModal();
  renderIncidentOverview();
  return false;
}

// Assign the rescue team to this incident. The team decides in the field who goes.
async function actionAssignTeam(incidentId) {
  if (!(await assertIncidentEditable(incidentId))) return;
  const inc = S.incidents.find(i => i.id === incidentId);
  const squad = document.getElementById('actionTeamSelect')?.value || '';
  if (!squad) { showToast('Please select a team.', 'info'); return; }
  if (squad === inc?.assignedSquad) { showToast('This team is already assigned.', 'info'); return; }
  try {
    const result = await commitWrite(updateDoc(doc(db, 'incidents', incidentId), {
      assignedSquad: squad, assignedAt: serverTimestamp(), assignedBy: S.user.uid
    }), 'Assign team');
    toastWrite(result, `${squadLabel(squad)} assigned.`);
    closeDetailModal();
  } catch (err) {
    console.error('Assign team failed:', err);
    showToast('Failed to assign team: ' + err.message, 'error');
  }
}

// Reporter name and number, and the responders' photo proof, read when the detail opens.
async function loadIncidentExtras(inc) {
  const who = document.getElementById('incidentReporterInfo');
  if (who && inc.reporterUid) {
    try {
      const u = (await readDoc(doc(db, 'users', inc.reporterUid))).data() || {};
      const name = [u.first_name, u.last_name].filter(Boolean).join(' ') || u.displayName || 'Anonymous reporter';
      const phone = u.contact_number || '';
      who.innerHTML = `<i class="bi bi-person"></i> <strong>${escHtml(name)}</strong>` +
        (phone ? ` · <a href="tel:${escHtml(phone)}">${escHtml(phone)}</a>` : ' · no contact number given');
    } catch (err) {
      console.error('Reporter lookup failed:', err);
      who.textContent = 'Reporter details unavailable.';
    }
  }
  const box = document.getElementById('incidentProofContainer');
  if (!box) return;
  try {
    const snap = await readDocs(collection(db, 'incidents', inc.id, 'statusProofs'));
    const proofs = snap.docs.map(d => d.data()).sort((a, b) => (a.createdAt?.toMillis?.() ?? 0) - (b.createdAt?.toMillis?.() ?? 0));
    if (proofs.length === 0) { box.innerHTML = '<p class="text-muted small mb-0">No photo proof yet. Attended and Rescued need one.</p>'; return; }
    const urls = proofs.map(p => photoUrl(p.photo));
    box.innerHTML = `<div class="qb-photo-row">${proofs.map((p, i) => urls[i] ? `
      <figure class="qb-proof"><button type="button" class="qb-photo" data-proof="${i}" aria-label="Open ${escHtml(p.stage)} proof">
        <img src="${urls[i]}" alt="${escHtml(p.stage)} proof photo"></button>
        <figcaption>${escHtml(statusLabel(normStatus(p.stage), inc.source_type))} · ${escHtml(responderName(p.responderUid))} · ${p.takenAt ? photoTimeCaption(p.takenAt, p.takenAtSource) : formatTsShort(p.createdAt)}</figcaption>
      </figure>` : '').join('')}</div>`;
    box.querySelectorAll('[data-proof]').forEach(b => b.addEventListener('click', () => openPhoto(urls[Number(b.dataset.proof)])));
  } catch (err) {
    console.error('Photo proof load failed:', err);
    box.innerHTML = '<p class="text-muted small mb-0">Photo proof could not be loaded.</p>';
  }
}

// Correct status (writeBatch)
async function actionCorrectStatus(incidentId) {
  if (!(await assertIncidentEditable(incidentId, true))) return;
  const sel = document.getElementById('actionStatusSelect');
  if (!sel) return;
  const newStatus = sel.value;
  const inc = S.incidents.find(i => i.id === incidentId);
  if (inc && inc.status === newStatus) {
    showToast('Status is already ' + statusLabel(newStatus, inc.source_type) + '.', 'info');
    return;
  }

  if (newStatus === 'rescued' && !(await qbConfirm({
      kicker: 'CORRECT STATUS', title: 'Mark as Rescued?', icon: 'bi-check-circle', confirmText: 'Mark rescued',
      message: 'This incident will be removed from the active list and locked from further edits.\n\nThe record stays in Reports and the Activity Feed.' }))) {
    return;
  }
  // v6: false alarm (beacon only) with an optional reason; reopening a false alarm asks first.
  let reason = '';
  if (newStatus === 'false_alarm') {
    if (!inc || inc.source_type !== 'beacon') { showToast('Only a beacon SOS can be closed as a false alarm.', 'warning'); return; }
    const answer = await qbConfirm({
      kicker: 'CORRECT STATUS', title: 'Mark as false alarm?', icon: 'bi-slash-circle', danger: true, confirmText: 'Yes, false alarm',
      message: 'This beacon SOS moves to Reports and stays in the Activity Feed.\n\nYou can reopen it later if this was a mistake.',
      input: { label: 'Reason (optional)', placeholder: 'e.g. pressed by a child' } });
    if (answer === null) return;
    reason = answer.trim().slice(0, 300);
  } else if (inc && isFalseAlarm(inc) && !(await qbConfirm({
      kicker: 'CORRECT STATUS', title: 'Reopen as ' + statusLabel(newStatus, inc.source_type) + '?', icon: 'bi-arrow-counterclockwise',
      confirmText: 'Reopen', message: 'This incident returns to the active list for its team.' }))) {
    return;
  }

  try {
    const batch = writeBatch(db);
    const now = Timestamp.now();

    // (a) Update incident doc
    // Uppercase records (app reports and beacon incidents) also need updatedAt; old lowercase ones do not.
    const stored = storedStatus(inc, newStatus);
    batch.update(doc(db, 'incidents', incidentId), {
      status: stored,
      ...(stored !== newStatus ? { updatedAt: serverTimestamp() } : {}),
      status_updated_by: S.user.uid,
      status_updated_at: serverTimestamp(),
      status_event_time: now,
      ...(reason ? { falseAlarmReason: reason } : {})
    });

    // (b) Add statusHistory doc
    const histRef = doc(collection(db, 'incidents', incidentId, 'statusHistory'));
    batch.set(histRef, {
      status: stored,
      changed_by: S.user.uid,
      event_time: now,
      synced_at: serverTimestamp(),
      ...(reason ? { reason } : {})
    });

    const result = await commitWrite(batch.commit(), 'Correct status');
    toastWrite(result, newStatus === 'rescued'
      ? 'Incident marked Rescued and moved to Reports.'
      : newStatus === 'false_alarm' ? 'Closed as a false alarm and moved to Reports.'
      : 'Status corrected to ' + statusLabel(newStatus, inc ? inc.source_type : 'civilian_report') + '.');
    closeDetailModal();
  } catch (err) {
    console.error('Correct status failed:', err);
    showToast('Failed to correct status: ' + err.message, 'error');
    console.error('Query that failed: writeBatch on incidents/' + incidentId + ' + statusHistory');
  }
}

/* ====================================================================
   QUAKEBAND CONFIRM DIALOG (replaces window.confirm / window.prompt)
   Resolves true / false, or with `input` the typed text / null on cancel.
   ==================================================================== */
function qbConfirm({ title, message, confirmText = 'Confirm', kicker = 'PLEASE CONFIRM', danger = false,
    icon = null, input = null }) {
  const ov = document.getElementById('qbConfirmModal');
  if (!ov) return Promise.resolve(input ? (window.prompt(message, '') ?? null) : window.confirm(message));
  const $id = (x) => document.getElementById(x);
  const ok = $id('qbConfirmOk'), cancel = $id('qbConfirmCancel'), close = $id('qbConfirmClose');
  const field = $id('qbConfirmField'), box = $id('qbConfirmInput');
  $id('qbConfirmKicker').textContent = kicker;
  $id('qbConfirmTitle').textContent = title;
  const msg = $id('qbConfirmMessage');
  msg.replaceChildren(...String(message).split('\n\n').map(t => { const p = document.createElement('p'); p.textContent = t; return p; }));
  const ic = $id('qbConfirmIcon');
  ic.className = 'qb-confirm-icon' + (danger ? ' is-danger' : '');
  ic.innerHTML = `<i class="bi ${icon || (danger ? 'bi-exclamation-triangle' : 'bi-question-lg')}"></i>`;
  ok.textContent = confirmText;
  ok.classList.toggle('is-blue', !danger);
  field.hidden = !input;
  if (input) {
    $id('qbConfirmInputLabel').textContent = input.label || 'Reason (optional)';
    box.placeholder = input.placeholder || '';
    box.value = '';
  }
  const before = document.activeElement;
  ov.classList.add('show');
  (input ? box : ok).focus();
  return new Promise(resolve => {
    const finish = (yes) => {
      ov.classList.remove('show');
      ok.onclick = cancel.onclick = close.onclick = ov.onclick = null;
      document.removeEventListener('keydown', onKey, true);
      if (before && typeof before.focus === 'function') before.focus();
      resolve(input ? (yes ? box.value.trim() : null) : yes);
    };
    const onKey = (e) => {
      if (e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); finish(false); }
      else if (e.key === 'Enter' && !(input && e.target === box && e.shiftKey)) {
        if (e.target === cancel || e.target === close) return;
        e.preventDefault(); finish(true);
      }
    };
    ok.onclick = () => finish(true);
    cancel.onclick = close.onclick = () => finish(false);
    ov.onclick = (e) => { if (e.target === ov) finish(false); };
    document.addEventListener('keydown', onKey, true);
  });
}

/* ====================================================================
   MODAL HELPERS
   ==================================================================== */
function closeDetailModal() {
  if (DOM.incidentDetailModal) DOM.incidentDetailModal.classList.remove('show');
}
function closeReportModal() {
  if (DOM.reportModal) DOM.reportModal.classList.remove('show');
}

if (DOM.btnDetailModalClose)       DOM.btnDetailModalClose.addEventListener('click', closeDetailModal);
if (DOM.btnDetailModalCloseBottom) DOM.btnDetailModalCloseBottom.addEventListener('click', closeDetailModal);
if (DOM.incidentDetailModal) {
  DOM.incidentDetailModal.addEventListener('click', e => { if (e.target === DOM.incidentDetailModal) closeDetailModal(); });
}
if (DOM.btnReportModalClose)       DOM.btnReportModalClose.addEventListener('click', closeReportModal);
if (DOM.btnReportModalCloseBottom) DOM.btnReportModalCloseBottom.addEventListener('click', closeReportModal);
if (DOM.reportModal) {
  DOM.reportModal.addEventListener('click', e => { if (e.target === DOM.reportModal) closeReportModal(); });
}
document.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') { closeDetailModal(); closeReportModal(); closeMobileMenu(); }
});

/* ====================================================================
   VIEW SWITCHING & NAVIGATION
   ==================================================================== */
function switchView(viewId) {
  S.currentView = viewId;
  DOM.allTabButtons.forEach(btn => {
    btn.classList.toggle('active', btn.getAttribute('data-view') === viewId);
  });
  DOM.allMobileTabLinks.forEach(link => {
    link.classList.toggle('active', link.getAttribute('data-view') === viewId);
  });
  closeMobileMenu();
  DOM.allViewPanels.forEach(panel => {
    panel.classList.toggle('active', panel.id === viewId);
  });
  window.scrollTo({ top: 0, behavior: 'smooth' });
  if (viewId === 'viewAccounts') loadAccounts();
}

DOM.allTabButtons.forEach(btn => {
  btn.addEventListener('click', () => switchView(btn.getAttribute('data-view')));
});
DOM.allMobileTabLinks.forEach(link => {
  link.addEventListener('click', () => switchView(link.getAttribute('data-view')));
});

/* ====================================================================
   MOBILE MENU
   ==================================================================== */
function openMobileMenu() {
  if (DOM.mobileMenu) DOM.mobileMenu.classList.add('open');
  if (DOM.mobileBackdrop) DOM.mobileBackdrop.classList.add('open');
  document.body.style.overflow = 'hidden';
  if (DOM.mobileNavToggle) DOM.mobileNavToggle.setAttribute('aria-expanded', 'true');
}
function closeMobileMenu() {
  if (DOM.mobileMenu) DOM.mobileMenu.classList.remove('open');
  if (DOM.mobileBackdrop) DOM.mobileBackdrop.classList.remove('open');
  document.body.style.overflow = '';
  if (DOM.mobileNavToggle) DOM.mobileNavToggle.setAttribute('aria-expanded', 'false');
}

if (DOM.mobileNavToggle) DOM.mobileNavToggle.addEventListener('click', (e) => { e.stopPropagation(); openMobileMenu(); });
if (DOM.mobileMenuClose) DOM.mobileMenuClose.addEventListener('click', closeMobileMenu);
if (DOM.mobileBackdrop)  DOM.mobileBackdrop.addEventListener('click', closeMobileMenu);

/* ====================================================================
   RESPONDER DROPDOWN & SIGN-OUT
   ==================================================================== */
if (DOM.responderBox && DOM.responderDropdown) {
  DOM.responderBox.addEventListener('click', (e) => {
    e.stopPropagation();
    const open = DOM.responderDropdown.classList.toggle('show');
    DOM.responderBox.setAttribute('aria-expanded', String(open));
  });
  document.addEventListener('click', () => {
    DOM.responderDropdown.classList.remove('show');
    DOM.responderBox.setAttribute('aria-expanded', 'false');
  });
}

async function doSignOut() {
  // Unsubscribe all listeners
  S._unsubs.forEach(fn => fn());
  S._unsubs = [];
  try {
    await signOut(auth);
  } catch (e) {
    console.error('Sign-out error:', e);
  }
  window.location.href = 'login.html';
}

if (DOM.btnSignOut)       DOM.btnSignOut.addEventListener('click', doSignOut);
if (DOM.btnMobileSignOut) DOM.btnMobileSignOut.addEventListener('click', () => { closeMobileMenu(); doSignOut(); });

// Refresh data button: reloads reference tables, restarts the incident and
// activity listeners (a fresh server read), and reloads Accounts if it was opened.
let refreshing = false;
function setRefreshBusy(busy) {
  [DOM.btnRefreshData, DOM.btnMobileRefresh].forEach(btn => {
    if (!btn) return;
    btn.disabled = busy;
    btn.classList.toggle('is-refreshing', busy);
    const label = btn.lastChild;
    if (label && label.nodeType === Node.TEXT_NODE) {
      label.textContent = busy ? ' Refreshing…' : ' Refresh Synced Data';
    }
  });
}
async function doRefresh() {
  if (refreshing) return;
  refreshing = true;
  closeMobileMenu();
  setRefreshBusy(true);
  try {
    const ok = await loadReferenceData();
    if (!ok) throw new Error('Reference data could not be reloaded.');
    populateFilterDropdowns();

    // Restart live listeners so the lists are re-read from Firestore
    S._unsubs.forEach(fn => fn());
    S._unsubs = [];
    startIncidentListener();
    startActivityFeedListener();

    if (S.currentView === 'viewAccounts') await loadAccounts();
    updateLastSynced();
    showToast('Synced data refreshed at ' + S.lastSyncTime.toLocaleTimeString('en-PH'), 'success');
  } catch (e) {
    console.error('Refresh failed:', e);
    showToast('Refresh failed: ' + e.message, 'error');
  } finally {
    refreshing = false;
    setRefreshBusy(false);
    if (DOM.responderDropdown) DOM.responderDropdown.classList.remove('show');
  }
}
if (DOM.btnRefreshData)   DOM.btnRefreshData.addEventListener('click', (e) => { e.stopPropagation(); doRefresh(); });
if (DOM.btnMobileRefresh) DOM.btnMobileRefresh.addEventListener('click', doRefresh);


/* ====================================================================
   ACCOUNT MANAGEMENT  (Responders · Watch Owners · No Watch)
   --------------------------------------------------------------------
   responders/{uid}  first_name, last_name, responder_code, role,
                     squad_id, active, created_at
   users/{uid}       role:'civilian', displayName, email, createdAt
                     (same keys the Android app writes, which Firestore
                     rules require for filing reports) plus first_name,
                     last_name, barangay, contact_number,
                     emergency_contact_name, emergency_contact_number,
                     has_watch, active
   devices/{watchId} linkedUserId, linkedAt, pairingCode — written when a Watch ID is assigned. A user with a device
                     linked to them counts as a Watch Owner automatically.

   • Responder login  = <responder_code>@quakeband.local + 6-digit PIN
   • Watch owner login = admin-issued email + password. The owner types
     their own watch code in the mobile app after signing in, so the
     dashboard does NOT collect it.
   • "No Watch" residents: login is optional. Without an email they are
     saved as a profile-only record.
   • Watch Owner = a device in `devices` has linkedUserId == their uid,
     OR has_watch is true. Everyone else is "No Watch".
   • Accounts are created on a SECONDARY Firebase Auth instance so the
     head responder stays signed in.
   ==================================================================== */
const ACC = {
  tab: 'responders',      // 'responders' | 'watch' | 'nowatch'
  responders: [],
  users: [],
  deviceByUser: {},       // { [uid]: [mac, ...] } from devices.linkedUserId
  search: '',
  editing: null,          // null = creating, else { id }
  saving: false,
  loaded: false,
};

const ACC_DOM = {
  tabBtns:     document.querySelectorAll('[data-acc-tab]'),
  search:      $('accSearch'),
  addBtn:      $('btnAddAccount'),
  addLabel:    $('btnAddAccountLabel'),
  table:       $('accTableContainer'),
  countLabel:  $('accountsCountLabel'),
  modal:       $('accountModal'),
  modalKicker: $('accModalKicker'),
  modalTitle:  $('accModalTitle'),
  fields:      $('accFormFields'),
  error:       $('accFormError'),
  btnSave:     $('btnAccSave'),
  btnSaveLbl:  $('btnAccSaveLabel'),
  btnCancel:   $('btnAccCancel'),
  btnClose:    $('btnAccModalClose'),
};

const TAB_META = {
  responders: { add: 'Add Responder',        one: 'Responder',                 many: 'Responders',                kicker: 'RESPONDER ACCOUNT',        coll: 'responders' },
  watch:      { add: 'Add Watch Owner',      one: 'Watch Owner',               many: 'Watch Owners',              kicker: 'WATCH OWNER ACCOUNT',      coll: 'users' },
  nowatch:    { add: 'Add Resident (No Watch)', one: 'Resident without a watch', many: 'Residents without a watch', kicker: 'RESIDENT — NO WATCH',      coll: 'users' },
};

function escAttr(v) {
  return String(v ?? '').replace(/&/g, '&amp;').replace(/"/g, '&quot;')
    .replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

/* A user "has a watch" if a device is linked to them, or they were flagged. */
function userDevices(u) { return ACC.deviceByUser[u.id] || []; }
function userHasWatch(u) {
  return userDevices(u).length > 0 || u.has_watch === true;
}

/* ---------- Load ---------- */
async function loadAccounts() {
  if (!ACC_DOM.table) return;
  if (!ACC.loaded) ACC_DOM.table.innerHTML = '<div class="qb-acc-empty"><i class="bi bi-hourglass-split"></i> Loading accounts…</div>';
  try {
    const [rSnap, uSnap] = await Promise.all([
      readDocs(collection(db, 'responders')),
      readDocs(collection(db, 'users')),
    ]);
    ACC.responders = rSnap.docs.map(d => ({ id: d.id, ...d.data() }));
    ACC.users      = uSnap.docs.map(d => ({ id: d.id, ...d.data() }));
    ACC.deviceByUser = {};
    try {
      const dSnap = await readDocs(collection(db, 'devices'));
      dSnap.forEach(d => {
        const uid = d.data().linkedUserId;
        if (uid) (ACC.deviceByUser[uid] = ACC.deviceByUser[uid] || []).push(d.id);
      });
    } catch (e) { console.warn('Could not read devices:', e.message); }
    S.responders = {};
    rSnap.forEach(d => { S.responders[d.id] = d.data(); });
    ACC.loaded = true;
    renderAccounts();
  } catch (err) {
    console.error('Load accounts failed:', err);
    ACC_DOM.table.innerHTML = `<div class="qb-acc-empty text-danger"><i class="bi bi-exclamation-triangle"></i> Could not load accounts: ${escHtml(err.message)}</div>`;
  }
}

/* ---------- Render ---------- */
function fullName(a) {
  const n = `${a.first_name || ''} ${a.last_name || ''}`.trim();
  return n || a.displayName || a.email || '(no name)';
}
function activePill(a) {
  return a.active === false
    ? '<span class="qb-acc-pill off">Deactivated</span>'
    : '<span class="qb-acc-pill on">Active</span>';
}
function rolePill(role) {
  return role === 'head_responder'
    ? '<span class="qb-acc-pill role-head">Head Responder</span>'
    : '<span class="qb-acc-pill role">Responder</span>';
}
function squadLabelOf(id) {
  if (!id) return '—';
  const sq = S.squads[id];
  if (!sq) return id;
  const st = sq.station_id && S.stations[sq.station_id];
  return (sq.squad_label || id) + (st && st.station_name ? ` · ${st.station_name}` : '');
}
function accountList() {
  if (ACC.tab === 'responders') return ACC.responders;
  return ACC.users.filter(u => userHasWatch(u) === (ACC.tab === 'watch'));
}

/* Responder and watch-owner accounts always need a Firebase Auth login, and Auth
   needs the internet. */
function addNeedsInternet() { return ACC.tab !== 'nowatch'; }
/* Civilians without a watch have no account: they use anonymous sign-in in the
   app (optional name + contact number). The dashboard only lists them; there is
   no "Add" for that tab. */
function canAddOnTab() { return ACC.tab !== 'nowatch'; }
function applyNetworkToAccounts(rerender = true) {
  const btn = ACC_DOM.addBtn;
  if (btn) btn.hidden = !canAddOnTab();
  if (btn) {
    const block = isOffline() && addNeedsInternet();
    btn.disabled = block;
    btn.classList.toggle('is-offline', block);
    if (block) btn.title = NEEDS_INTERNET; else btn.removeAttribute('title');
  }
  const hint = $('accOfflineHint');
  if (hint) hint.hidden = !(isOffline() && addNeedsInternet() && canAddOnTab());
  if (rerender && ACC.loaded) renderAccounts();
}

function renderAccounts() {
  const meta = TAB_META[ACC.tab];
  const isResp = ACC.tab === 'responders';
  const q = ACC.search.trim().toLowerCase();
  const list = accountList().filter(a => {
    if (!q) return true;
    return [fullName(a), a.responder_code, a.email, a.barangay, a.contact_number]
      .some(v => String(v || '').toLowerCase().includes(q));
  }).sort((a, b) => fullName(a).localeCompare(fullName(b)));

  ACC_DOM.addLabel.textContent = meta.add;
  applyNetworkToAccounts(false);
  ACC_DOM.countLabel.textContent = `${list.length} ${list.length === 1 ? meta.one : meta.many}`;

  if (!list.length) {
    ACC_DOM.table.innerHTML = `<div class="qb-acc-empty"><i class="bi bi-person-x"></i> ${q ? 'No accounts match your search.' : ACC.tab === 'nowatch'
      ? 'No residents yet. Residents without a watch appear here after they use the QuakeBand app.' : 'No accounts yet.'}</div>`;
    return;
  }

  const me = S.user && S.user.uid;
  const rows = list.map(a => {
    const isSelf = isResp && a.id === me;
    const toggle = a.active === false
      ? `<button type="button" class="qb-acc-act" data-act="activate" data-id="${escAttr(a.id)}" title="Reactivate"><i class="bi bi-person-check"></i></button>`
      : `<button type="button" class="qb-acc-act" data-act="deactivate" data-id="${escAttr(a.id)}" title="Deactivate" ${isSelf ? 'disabled' : ''}><i class="bi bi-person-slash"></i></button>`;
    const reset = (!isResp && a.email)
      ? (isOffline()
      ? `<span class="qb-acc-offline-wrap" title="${NEEDS_INTERNET}"><button type="button" class="qb-acc-act" aria-label="Send password reset email (${NEEDS_INTERNET})" disabled><i class="bi bi-key"></i></button></span>`
      : `<button type="button" class="qb-acc-act" data-act="reset" data-id="${escAttr(a.id)}" title="Send password reset email"><i class="bi bi-key"></i></button>`) : '';
    const actions = `
      <div class="qb-acc-actions">
        <button type="button" class="qb-acc-act" data-act="edit" data-id="${escAttr(a.id)}" title="Edit"><i class="bi bi-pencil"></i></button>
        ${reset}
        ${toggle}
        <button type="button" class="qb-acc-act danger" data-act="delete" data-id="${escAttr(a.id)}" title="Delete profile" ${isSelf ? 'disabled' : ''}><i class="bi bi-trash"></i></button>
      </div>`;

    if (isResp) {
      return `<tr class="${a.active === false ? 'is-off' : ''}">
        <td data-label="Name"><strong>${escHtml(fullName(a))}</strong>${isSelf ? ' <span class="qb-acc-you">You</span>' : ''}</td>
        <td data-label="Code" class="qb-acc-mono">${escHtml(a.responder_code || '—')}</td>
        <td data-label="Role">${rolePill(a.role)}</td>
        <td data-label="Squad">${escHtml(squadLabelOf(a.squad_id))}</td>
        <td data-label="Status">${activePill(a)}</td>
        <td class="qb-acc-td-actions">${actions}</td>
      </tr>`;
    }
    return `<tr class="${a.active === false ? 'is-off' : ''}">
      <td data-label="Name"><strong>${escHtml(fullName(a))}</strong></td>
      <td data-label="Email">${a.email ? escHtml(a.email) : '<span class="qb-acc-sub">No login</span>'}</td>
      <td data-label="Barangay">${escHtml(a.barangay || '—')}</td>
      <td data-label="Contact" class="qb-acc-mono">${escHtml(a.contact_number || '—')}</td>
      <td data-label="Emergency Contact">${escHtml(a.emergency_contact_name || '—')}<small class="qb-acc-sub qb-acc-mono">${escHtml(a.emergency_contact_number || '')}</small></td>
      ${ACC.tab === 'watch' ? `<td data-label="Watch ID" class="qb-acc-mono">${userDevices(a).length ? escHtml(userDevices(a).join(', ')) : '<span class="qb-acc-sub">Not linked</span>'}</td>` : ''}
      <td data-label="Status">${activePill(a)}</td>
      <td class="qb-acc-td-actions">${actions}</td>
    </tr>`;
  }).join('');

  const head = isResp
    ? '<th>Name</th><th>Code</th><th>Role</th><th>Squad</th><th>Status</th><th></th>'
    : '<th>Name</th><th>Email</th><th>Barangay</th><th>Contact</th><th>Emergency Contact</th>' + (ACC.tab === 'watch' ? '<th>Watch ID</th>' : '') + '<th>Status</th><th></th>';
  ACC_DOM.table.innerHTML = `<table class="qb-acc-table"><thead><tr>${head}</tr></thead><tbody>${rows}</tbody></table>`;
}

/* ---------- Input helpers (auto-format / numbers only) ---------- */
function nextResponderCode() {
  let max = 0;
  ACC.responders.forEach(r => {
    const m = /^BFP-(\d+)$/i.exec(r.responder_code || '');
    if (m) max = Math.max(max, parseInt(m[1], 10));
  });
  return 'BFP-' + String(max + 1).padStart(4, '0');
}

/** Type digits → BFP-0004 (prefix added automatically, zero-padded on blur). */
function formatCode(raw, pad) {
  const digits = String(raw).replace(/\D/g, '').slice(0, 4);
  if (!digits) return '';
  return 'BFP-' + (pad ? digits.padStart(4, '0') : digits);
}

/** Show a temporary "numbers only" warning under a field. */
const _warnTimers = {};
function warnNumbersOnly(input, label) {
  const hint = input.closest('.qb-acc-field')?.querySelector('small');
  input.classList.add('is-warn');
  if (hint) {
    if (hint.dataset.orig === undefined) hint.dataset.orig = hint.textContent;
    hint.textContent = `${label} can only contain numbers (0–9).`;
    hint.classList.add('warn');
  }
  clearTimeout(_warnTimers[input.id]);
  _warnTimers[input.id] = setTimeout(() => {
    input.classList.remove('is-warn');
    if (hint) { hint.textContent = hint.dataset.orig || ''; hint.classList.remove('warn'); }
  }, 2500);
}

const NUMERIC_FIELDS = { accPin: 'PIN', accContact: 'Contact number', accEcNum: 'Emergency contact number' };

function onFormInput(e) {
  const el = e.target;
  if (el.id === 'accCode') {
    el.value = formatCode(el.value, false);
  } else if (NUMERIC_FIELDS[el.id]) {
    const cleaned = el.value.replace(/\D/g, '');
    if (cleaned !== el.value) { el.value = cleaned; warnNumbersOnly(el, NUMERIC_FIELDS[el.id]); }
  }
}
function onFormFocusOut(e) {
  if (e.target.id === 'accCode') e.target.value = formatCode(e.target.value, true);
}

/* ---------- Form ---------- */
function field(id, label, value = '', opts = {}) {
  const { type = 'text', placeholder = '', readonly = false, hint = '', full = false, inputmode = '', maxlength = '' } = opts;
  return `<div class="qb-acc-field ${full ? 'full' : ''}">
    <label for="${id}">${label}</label>
    <input id="${id}" class="qb-acc-input" type="${type}" value="${escAttr(value)}" placeholder="${escAttr(placeholder)}"
      ${readonly ? 'readonly' : ''} ${inputmode ? `inputmode="${inputmode}"` : ''} ${maxlength ? `maxlength="${maxlength}"` : ''} autocomplete="off">
    <small>${hint}</small>
  </div>`;
}

function openAccountModal(id = null) {
  const tab = ACC.tab, meta = TAB_META[tab];
  const isResp = tab === 'responders';
  const rec = id ? accountList().find(a => a.id === id) : null;
  ACC.editing = rec ? { id: rec.id } : null;
  const editing = !!rec;
  const r = rec || {};

  ACC_DOM.modalKicker.textContent = meta.kicker;
  ACC_DOM.modalTitle.textContent  = editing ? `Edit ${fullName(r)}` : meta.add;
  ACC_DOM.btnSaveLbl.textContent  = editing ? 'Save changes' : 'Create account';
  ACC_DOM.error.hidden = true;

  let html = field('accFirst', 'First name', r.first_name) + field('accLast', 'Last name', r.last_name);

  if (isResp) {
    const squadEntries = Object.entries(S.squads);
    const squadOpts = squadEntries.length
      ? '<option value="">— No squad —</option>' + squadEntries
          .map(([sid]) => `<option value="${escAttr(sid)}" ${r.squad_id === sid ? 'selected' : ''}>${escHtml(squadLabelOf(sid))}</option>`).join('')
      : '<option value="">No squads found in Firestore</option>';
    html += field('accCode', 'Responder code', editing ? r.responder_code : nextResponderCode(),
              { readonly: editing, maxlength: 8, hint: editing ? 'Login ID — cannot be changed.' : 'Just type the number — “BFP-” is added for you.' });
    html += `<div class="qb-acc-field"><label for="accRole">Role</label>
      <select id="accRole" class="qb-acc-input">
        <option value="responder" ${r.role !== 'head_responder' ? 'selected' : ''}>Responder (mobile app)</option>
        <option value="head_responder" ${r.role === 'head_responder' ? 'selected' : ''}>Head Responder (dashboard)</option>
      </select><small></small></div>`;
    html += `<div class="qb-acc-field"><label for="accSquad">Squad</label>
      <select id="accSquad" class="qb-acc-input" ${squadEntries.length ? '' : 'disabled'}>${squadOpts}</select>
      <small>${squadEntries.length ? 'From your squads collection.' : 'Add squads in Firestore first.'}</small></div>`;
    if (!editing) {
      html += field('accPin', '6-digit PIN', '', { type: 'password', inputmode: 'numeric', maxlength: 6, placeholder: '••••••', hint: 'Numbers only. They sign in with code + PIN.' });
    }
  } else {
    const needLogin = tab === 'watch';
    if ((needLogin || editing) && !userDevices(r).length) {
      html += field('accWatchId', 'Watch ID', '', { placeholder: 'QB-0123456789ABCDEF', full: true,
        hint: 'Scan the watch label or enter the full ID shown in Diagnostics.' });
    }
    if (needLogin) html += '<button type="button" id="accPrintLabel">Print watch label</button>';

    html += field('accEmail', needLogin ? 'Email address' : 'Email address (optional)', r.email, { type: 'email', readonly: editing && !!r.email, full: true,
              hint: editing && r.email ? 'Login email — cannot be changed here.'
                    : needLogin ? 'The watch owner signs in with this email.' : 'Leave blank for a profile-only record with no app login.' });
    if (!editing) {
      html += field('accPassword', needLogin ? 'Temporary password' : 'Temporary password (only if email is filled)', '', { type: 'password', placeholder: 'At least 6 characters', full: true,
                hint: needLogin ? 'Share it with the owner; they can change it later via “Forgot?”.' : '' });
    }
    html += field('accBarangay', 'Barangay', r.barangay);
    html += field('accContact', 'Contact number', r.contact_number, { inputmode: 'numeric', maxlength: 11, placeholder: '09XXXXXXXXX', hint: 'Numbers only, 11 digits.' });
    html += field('accEcName', 'Emergency contact name', r.emergency_contact_name);
    html += field('accEcNum', 'Emergency contact number', r.emergency_contact_number, { inputmode: 'numeric', maxlength: 11, placeholder: '09XXXXXXXXX', hint: 'Numbers only, 11 digits.' });
    if (editing) {
      const hw = userHasWatch(r), linked = userDevices(r);
      html += `<div class="qb-acc-field full"><label for="accHasWatch">Has a watch?</label>
        <select id="accHasWatch" class="qb-acc-input" ${linked.length ? 'disabled' : ''}>
          <option value="yes" ${hw ? 'selected' : ''}>Yes — Watch Owner</option>
          <option value="no" ${!hw ? 'selected' : ''}>No — Resident without a watch</option>
        </select><small>${linked.length ? `Linked to device ${escHtml(linked.join(', '))} in the devices collection.` : 'Changing this moves them to the other tab.'}</small></div>`;
    }
  }

  ACC_DOM.fields.innerHTML = html;
  if ($('accHasWatch') && $('accWatchId')) {
    const syncWatchField = () => {
      const selected = v('accHasWatch') === 'yes';
      $('accWatchId').disabled = !selected;
      $('accWatchId').closest('.qb-acc-field').hidden = !selected;
    };
    $('accHasWatch').addEventListener('change', syncWatchField);
    syncWatchField();
  }
  if ($('accPrintLabel')) $('accPrintLabel').onclick = async () => {
    const id = ($('accWatchId') ? v('accWatchId') : userDevices(r)[0] || '').trim().toUpperCase();
    if (!/^QB-[A-F0-9]{16}$/.test(id)) return formError('Enter the full Watch ID shown in Diagnostics.');
    const popup = window.open('', '_blank');
    if (!popup) return formError('Allow the print window to open.');
    try {
      const { watchQr } = await import('./watch-qr.js');
      popup.document.body.innerHTML = '<h2>QuakeBand</h2>' + watchQr(id) + '<p>' + id + '</p>';
      popup.document.title = id;
      popup.focus();
      popup.print();
    } catch (error) { popup.close(); formError('Could not prepare the watch label.'); }
  };

  ACC_DOM.modal.classList.add('show');
  setTimeout(() => { const f = $('accFirst'); if (f) f.focus(); }, 50);
}

function closeAccountModal() {
  if (ACC_DOM.modal) ACC_DOM.modal.classList.remove('show');
  ACC.editing = null;
}
function formError(msg) { ACC_DOM.error.textContent = msg; ACC_DOM.error.hidden = false; }

const v = (id) => ($(id) ? $(id).value.trim() : '');
const PH_MOBILE = /^09\d{9}$/;

function authErrorMessage(err) {
  switch (err.code) {
    case 'auth/email-already-in-use': return 'That login already exists in Firebase Authentication.';
    case 'auth/weak-password':        return 'Password/PIN is too weak (minimum 6 characters).';
    case 'auth/invalid-email':        return 'That email address is not valid.';
    case 'permission-denied':         return 'Firestore rules blocked this write. Allow head responders to write this collection.';
    default:                          return err.message || 'Something went wrong.';
  }
}
const partial = (msg) => Object.assign(new Error(msg), { code: 'partial' });

/** Create the Auth login on the secondary instance. If the login already exists
 *  (e.g. leftover from an earlier failed attempt) and the same password/PIN is
 *  supplied, adopt it instead of failing. Returns the uid. */
async function createOrAdoptLogin(coll, email, secret) {
  let uid, adopted = false;
  try {
    uid = (await createUserWithEmailAndPassword(secondaryAuth, email, secret)).user.uid;
  } catch (e) {
    if (e.code !== 'auth/email-already-in-use') throw e;
    try {
      uid = (await signInWithEmailAndPassword(secondaryAuth, email, secret)).user.uid;
      adopted = true;
    } catch {
      throw partial(`A login for ${email} already exists with a different password/PIN. If it is a leftover from a failed attempt, enter the same one you used before, or delete it in Firebase Console → Authentication.`);
    }
  }
  await signOut(secondaryAuth);
  if (adopted) {
    const ex = await getDoc(doc(db, coll, uid));
    if (ex.exists()) throw partial(`${email} already has an account.`);
  }
  return uid;
}

async function assignWatch(watchId, uid, profile, editing) {
  const device = doc(db, 'devices', watchId);
  const user = doc(db, 'users', uid);
  await runTransaction(db, async tx => {
    const registered = await tx.get(device);
    if (registered.data()?.linkedUserId) throw partial('This watch is already assigned. Check its label.');
    if (editing) tx.update(user, profile);
    else tx.set(user, profile);
    tx.set(device, { linkedUserId: uid, linkedAt: serverTimestamp(), pairingCode: watchId.slice(-6) }, { merge: true });
  });
}

async function saveAccount() {
  if (ACC.saving) return;
  const tab = ACC.tab, isResp = tab === 'responders';
  const coll = TAB_META[tab].coll;
  const editing = !!ACC.editing;
  ACC_DOM.error.hidden = true;

  const first = v('accFirst'), last = v('accLast');
  if (!first || !last) return formError('First and last name are required.');

  const assignDevice = $('accWatchId') && !$('accWatchId').disabled;
  const watchId = assignDevice ? v('accWatchId').trim().toUpperCase() : '';
  if (assignDevice && !/^QB-[A-F0-9]{16}$/.test(watchId)) return formError('Enter the full Watch ID shown in Diagnostics.');
  let data, email = '', secret = '';

  if (isResp) {
    const code = (editing ? ACC.responders.find(r => r.id === ACC.editing.id).responder_code : v('accCode')).toUpperCase();
    if (!/^BFP-\d{4}$/.test(code)) return formError('Responder code must look like BFP-0004 (4 digits).');
    const role = v('accRole');
    if (editing && ACC.editing.id === S.user.uid && role !== 'head_responder') {
      return formError('You cannot remove your own Head Responder role.');
    }
    data = { first_name: first, last_name: last, responder_code: code, role, squad_id: v('accSquad') || null };
    if (!editing) {
      if (ACC.responders.some(r => (r.responder_code || '').toUpperCase() === code)) return formError(`Responder code ${code} is already in use.`);
      secret = v('accPin');
      if (/\D/.test(secret)) return formError('PIN can only contain numbers (0–9).');
      if (secret.length !== 6) return formError('PIN must be exactly 6 digits.');
      email = code.toLowerCase() + '@quakeband.local';
    }
  } else {
    const contact = v('accContact'), ecNum = v('accEcNum');
    if (!v('accBarangay')) return formError('Barangay is required.');
    if (/\D/.test(contact) || /\D/.test(ecNum)) return formError('Phone numbers can only contain numbers (0–9).');
    if (!PH_MOBILE.test(contact)) return formError('Contact number must be 11 digits starting with 09.');
    if (!v('accEcName')) return formError('Emergency contact name is required.');
    if (!PH_MOBILE.test(ecNum)) return formError('Emergency contact number must be 11 digits starting with 09.');
    data = {
      first_name: first, last_name: last,
      barangay: v('accBarangay'), contact_number: contact,
      emergency_contact_name: v('accEcName'), emergency_contact_number: ecNum,
    };
    data.displayName = `${first} ${last}`;
    if (editing) {
      if ($('accHasWatch') && !$('accHasWatch').disabled) data.has_watch = v('accHasWatch') === 'yes';
    } else {
      data.role = 'civilian';
      data.has_watch = tab === 'watch';
      email = v('accEmail').toLowerCase();
      secret = v('accPassword');
      if (tab === 'watch' && !email) return formError('Email is required for a watch owner.');
      if (email) {
        if (!/^\S+@\S+\.\S+$/.test(email)) return formError('Enter a valid email address.');
        if (secret.length < 6) return formError('Password must be at least 6 characters.');
        data.email = email;
      }
    }
  }

  if (isOffline()) {
    if (watchId) return formError('Assigning a watch needs internet. Connect and try again.');
    if (!editing && email) return formError('Creating a login needs internet. Connect and try again.');
  }

  ACC.saving = true;
  ACC_DOM.btnSave.disabled = true;
  ACC_DOM.btnSaveLbl.textContent = editing ? 'Saving…' : 'Creating…';

  try {
    if (editing) {
      if (watchId) await assignWatch(watchId, ACC.editing.id, { ...data, has_watch: true }, true);
      else {
        const result = await commitWrite(updateDoc(doc(db, coll, ACC.editing.id), { ...data, updated_at: serverTimestamp() }), 'Update account');
        if (result === 'queued') { toastWrite(result, 'Account updated.'); closeAccountModal(); loadAccounts(); return; }
      }
      showToast('Account updated.', 'success');
    } else if (!email) {
      // No-watch resident with no login → profile-only record
      const result = await commitWrite(addDoc(collection(db, coll), { ...data, active: true, createdAt: serverTimestamp() }), 'Save resident');
      toastWrite(result, 'Resident profile saved.');
      if (result === 'queued') { closeAccountModal(); loadAccounts(); return; }
    } else {
      if (watchId && (await getDoc(doc(db, 'devices', watchId))).data()?.linkedUserId) throw partial('This watch is already assigned. Check its label.');
      const uid = await createOrAdoptLogin(coll, email, secret);
      try {
        if (watchId) await assignWatch(watchId, uid, { ...data, active: true, createdAt: serverTimestamp() }, false);
        else await setDoc(doc(db, coll, uid), { ...data, active: true, ...(isResp ? { created_at: serverTimestamp() } : { createdAt: serverTimestamp() }) });
      } catch (dbErr) {
        console.error('Profile write failed after auth creation:', dbErr);
        throw partial(
          `Login was created (${email}) but its profile could not be saved: ${authErrorMessage(dbErr)} ` +
          'Fix the rules, then press Create again with the same password/PIN — the existing login will be reused.');
      }
      showToast(isResp ? `Responder ${data.responder_code} created.` : 'Account created.', 'success');
    }
    closeAccountModal();
    await loadAccounts();
  } catch (err) {
    console.error('Save account failed:', err);
    formError(err.code === 'partial' ? err.message : authErrorMessage(err));
  } finally {
    ACC.saving = false;
    ACC_DOM.btnSave.disabled = false;
    ACC_DOM.btnSaveLbl.textContent = ACC.editing ? 'Save changes' : 'Create account';
  }
}

/* ---------- Row actions ---------- */
async function accountAction(act, id) {
  const isResp = ACC.tab === 'responders';
  const coll = TAB_META[ACC.tab].coll;
  const rec = accountList().find(a => a.id === id);
  if (!rec) return;
  const name = fullName(rec);

  try {
    if (act === 'edit') {
      openAccountModal(id);

    } else if (act === 'deactivate') {
      if (isResp && id === S.user.uid) return showToast('You cannot deactivate your own account.', 'warning');
      if (!(await qbConfirm({ kicker: 'DEACTIVATE ACCOUNT', title: `Deactivate ${name}?`, danger: true, icon: 'bi-person-slash',
        confirmText: 'Deactivate', message: 'They will be blocked from signing in until you reactivate them.\n\nTheir records and history are kept.' }))) return;
      toastWrite(await commitWrite(updateDoc(doc(db, coll, id), { active: false, updated_at: serverTimestamp() }), 'Deactivate'), `${name} deactivated.`);
      await loadAccounts();

    } else if (act === 'activate') {
      toastWrite(await commitWrite(updateDoc(doc(db, coll, id), { active: true, updated_at: serverTimestamp() }), 'Reactivate'), `${name} reactivated.`);
      await loadAccounts();

    } else if (act === 'reset') {
      if (!rec.email) return showToast('This person has no email on file.', 'warning');
      if (isOffline()) return showToast('Sending a password reset needs internet.', 'warning');
      if (!(await qbConfirm({ kicker: 'PASSWORD RESET', title: 'Send a password reset email?', icon: 'bi-envelope',
        confirmText: 'Send email', message: `A reset link will be sent to ${rec.email}.` }))) return;
      await sendPasswordResetEmail(auth, rec.email);
      showToast(`Password reset email sent to ${rec.email}.`, 'success');

    } else if (act === 'delete') {
      if (isResp && id === S.user.uid) return showToast('You cannot delete your own account.', 'warning');
      if (!(await qbConfirm({ kicker: 'DELETE PROFILE', title: `Delete ${name}?`, danger: true, icon: 'bi-trash3',
        confirmText: 'Delete profile',
        message: 'This removes their record from QuakeBand. It cannot be undone.\n\nIf they have a sign-in, also remove it in Firebase Console → Authentication.\n\nConsider Deactivate instead if you may need the history.' }))) return;
      toastWrite(await commitWrite(deleteDoc(doc(db, coll, id)), 'Delete profile'), `${name} deleted.`);
      await loadAccounts();
    }
  } catch (err) {
    console.error('Account action failed:', err);
    showToast(authErrorMessage(err), 'error');
  }
}

/* ---------- Wiring ---------- */
ACC_DOM.tabBtns.forEach(btn => btn.addEventListener('click', () => {
  ACC.tab = btn.dataset.accTab;
  ACC_DOM.tabBtns.forEach(b => b.classList.toggle('active', b === btn));
  renderAccounts();
}));
if (ACC_DOM.search)  ACC_DOM.search.addEventListener('input', () => { ACC.search = ACC_DOM.search.value; renderAccounts(); });
if (ACC_DOM.addBtn)  ACC_DOM.addBtn.addEventListener('click', () => {
  if (!canAddOnTab()) return;
  if (isOffline() && addNeedsInternet()) return showToast('Creating a login needs internet.', 'warning');
  openAccountModal(null);
});
if (ACC_DOM.btnSave) ACC_DOM.btnSave.addEventListener('click', saveAccount);
if (ACC_DOM.btnCancel) ACC_DOM.btnCancel.addEventListener('click', closeAccountModal);
if (ACC_DOM.btnClose)  ACC_DOM.btnClose.addEventListener('click', closeAccountModal);
if (ACC_DOM.fields) {
  ACC_DOM.fields.addEventListener('input', onFormInput);
  ACC_DOM.fields.addEventListener('focusout', onFormFocusOut);
}
if (ACC_DOM.modal) {
  ACC_DOM.modal.addEventListener('click', e => { if (e.target === ACC_DOM.modal) closeAccountModal(); });
  ACC_DOM.modal.addEventListener('keydown', e => { if (e.key === 'Enter' && e.target.tagName === 'INPUT') { e.preventDefault(); saveAccount(); } });
}
if (ACC_DOM.table) {
  ACC_DOM.table.addEventListener('click', e => {
    const btn = e.target.closest('[data-act]');
    if (btn && !btn.disabled) accountAction(btn.dataset.act, btn.dataset.id);
  });
}
document.addEventListener('keydown', e => { if (e.key === 'Escape') closeAccountModal(); });
applyNetworkToAccounts(false);
updateNetBanner();
