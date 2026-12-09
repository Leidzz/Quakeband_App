/**
 * QuakeBand dashboard notifications: bell with unread count, dropdown list, toast and a short beep.
 * Fed by the existing incidents onSnapshot listener (dashboard.js -> notifier.ingest(snap)), so it adds
 * no extra Firestore reads. Notifies about:
 *   - a new SOS beacon incident or a new civilian report
 *   - a status change, "I'm responding" claim or false alarm done by someone else (a responder's phone)
 *   - the team being assigned or changed by another head responder
 * The head responder's own writes are skipped. Read state lives in this browser only (localStorage).
 */

const STORE_SEEN = 'qbNotifSeenAt';     // ms: items older than this count as read
const STORE_MUTE = 'qbNotifMuted';
const MAX_ITEMS = 50;

function escHtml(str) {
  const d = document.createElement('div');
  d.textContent = str == null ? '' : String(str);
  return d.innerHTML;
}

function ms(ts) {
  return ts?.toMillis?.() ?? (ts instanceof Date ? ts.getTime() : 0);
}

/**
 * @param {object} o
 * @param {() => string|null} o.myUid       signed-in head responder UID
 * @param {(id:string) => string} o.squadLabel
 * @param {(uid:string) => string} o.responderName
 * @param {(id:string) => void} o.openIncident
 * @param {(msg:string, type:string) => void} o.toast
 */
export function createNotifier(o) {
  const bell = document.getElementById('qbNotifBell');
  const badge = document.getElementById('qbNotifCount');
  const panel = document.getElementById('qbNotifPanel');
  const list = document.getElementById('qbNotifList');
  const markAll = document.getElementById('qbNotifMarkAll');
  const muteBtn = document.getElementById('qbNotifMute');
  const baseTitle = document.title;

  let items = [];               // { key, incidentId, title, body, kind, at, read }
  let prev = new Map();         // incidentId -> snapshot of fields we compare
  let baselined = false;
  let muted = localStorage.getItem(STORE_MUTE) === '1';
  let audio = null;

  const seenAt = () => Number(localStorage.getItem(STORE_SEEN) || 0);

  function fields(d) {
    return {
      status: typeof d.status === 'string' ? d.status.toUpperCase() : '',
      assignedSquad: d.assignedSquad || '',
      respondingUid: d.respondingUid || '',
    };
  }

  function label(id, d) {
    if (d.sourceType === 'beacon') return `Watch ${d.deviceId || id}`;
    const where = d.landmark || d.barangay || '';
    return `${d.incidentType || 'Report'}${where ? ' · ' + where : ''}`;
  }

  function beep(urgent) {
    if (muted) return;
    try {
      audio = audio || new (window.AudioContext || window.webkitAudioContext)();
      // Browsers only allow sound after the user has clicked the page once.
      if (audio.state === 'suspended') audio.resume();
      const tones = urgent ? [880, 660, 880] : [740];
      tones.forEach((f, i) => {
        const osc = audio.createOscillator();
        const gain = audio.createGain();
        osc.frequency.value = f;
        osc.type = 'sine';
        const t = audio.currentTime + i * 0.22;
        gain.gain.setValueAtTime(0.0001, t);
        gain.gain.exponentialRampToValueAtTime(0.25, t + 0.02);
        gain.gain.exponentialRampToValueAtTime(0.0001, t + 0.2);
        osc.connect(gain).connect(audio.destination);
        osc.start(t);
        osc.stop(t + 0.21);
      });
    } catch { /* no audio support */ }
  }

  function push(item, { silent = false } = {}) {
    if (items.some(i => i.key === item.key)) return;
    items.unshift(item);
    items.sort((a, b) => b.at - a.at);
    if (items.length > MAX_ITEMS) items = items.slice(0, MAX_ITEMS);
    render();
    if (!silent) {
      o.toast(`${item.title}: ${item.body}`, item.kind === 'sos' ? 'error' : item.kind === 'report' ? 'warning' : 'info');
      beep(item.kind === 'sos' || item.kind === 'report');
    }
  }

  function unread() { return items.filter(i => !i.read).length; }

  function render() {
    const n = unread();
    if (badge) { badge.textContent = n > 99 ? '99+' : String(n); badge.hidden = n === 0; }
    if (bell) bell.setAttribute('aria-label', n ? `Notifications, ${n} unread` : 'Notifications');
    document.title = n ? `(${n}) ${baseTitle}` : baseTitle;
    if (muteBtn) {
      muteBtn.innerHTML = muted ? '<i class="bi bi-volume-mute"></i> Sound off' : '<i class="bi bi-volume-up"></i> Sound on';
      muteBtn.setAttribute('aria-pressed', muted ? 'true' : 'false');
    }
    if (!list) return;
    if (!items.length) { list.innerHTML = '<li class="qb-notif-empty">No notifications yet.</li>'; return; }
    list.innerHTML = items.map(i => `
      <li>
        <button type="button" class="qb-notif-item ${i.read ? '' : 'unread'} kind-${i.kind}" data-key="${escHtml(i.key)}">
          <span class="qb-notif-dot" aria-hidden="true"></span>
          <span class="qb-notif-text">
            <span class="qb-notif-title">${escHtml(i.title)}</span>
            <span class="qb-notif-body">${escHtml(i.body)}</span>
            <span class="qb-notif-time">${escHtml(new Date(i.at).toLocaleString('en-PH', { dateStyle: 'medium', timeStyle: 'short' }))}</span>
          </span>
        </button>
      </li>`).join('');
  }

  function setOpen(open) {
    if (!panel || !bell) return;
    panel.hidden = !open;
    bell.setAttribute('aria-expanded', open ? 'true' : 'false');
  }

  function markAllRead() {
    items.forEach(i => { i.read = true; });
    localStorage.setItem(STORE_SEEN, String(Date.now()));
    render();
  }

  bell?.addEventListener('click', (e) => { e.stopPropagation(); setOpen(panel.hidden); });
  markAll?.addEventListener('click', (e) => { e.stopPropagation(); markAllRead(); });
  muteBtn?.addEventListener('click', (e) => {
    e.stopPropagation();
    muted = !muted;
    localStorage.setItem(STORE_MUTE, muted ? '1' : '0');
    render();
  });
  list?.addEventListener('click', (e) => {
    const btn = e.target.closest('.qb-notif-item');
    if (!btn) return;
    const item = items.find(i => i.key === btn.dataset.key);
    if (!item) return;
    item.read = true;
    render();
    setOpen(false);
    o.openIncident(item.incidentId);
  });
  document.addEventListener('click', (e) => { if (panel && !panel.hidden && !panel.contains(e.target)) setOpen(false); });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && panel && !panel.hidden) { setOpen(false); bell?.focus(); } });

  /** Called with every incidents snapshot (includeMetadataChanges is fine). */
  function ingest(snap) {
    const me = o.myUid();
    if (!baselined) {
      // Wait for the first server answer before notifying, so a cold cache does not flood the list.
      prev = new Map();
      snap.docs.forEach(d => prev.set(d.id, fields(d.data())));
      if (snap.metadata.fromCache) return;
      baselined = true;
      // Catch up quietly: what arrived since this browser last marked everything read (max 24 h back).
      const since = Math.max(seenAt(), Date.now() - 24 * 3600 * 1000);
      snap.docs.forEach(d => {
        const data = d.data({ serverTimestamps: 'estimate' });
        const at = ms(data.createdAt) || ms(data.detectedAt) || ms(data.date_reported);
        if (at > since) push(newItem(d.id, data, at), { silent: true });
      });
      return;
    }
    snap.docChanges().forEach(ch => {
      const d = ch.doc;
      if (ch.type === 'removed') { prev.delete(d.id); return; }
      const data = d.data({ serverTimestamps: 'estimate' });
      const now = fields(data);
      const before = prev.get(d.id);
      prev.set(d.id, now);
      if (d.metadata.hasPendingWrites) return;   // our own queued write
      if (ch.type === 'added' && !before) {
        push(newItem(d.id, data, ms(data.createdAt) || ms(data.detectedAt) || Date.now()));
        return;
      }
      if (!before) return;
      const name = label(d.id, data);
      const at = Date.now();
      if (now.respondingUid && now.respondingUid !== before.respondingUid && now.respondingUid !== me) {
        push({ key: `${d.id}:resp:${now.respondingUid}`, incidentId: d.id, kind: 'update', at, read: false,
          title: 'Responder on the way', body: `${o.responderName(now.respondingUid)} is responding · ${name}` });
      }
      if (now.status && now.status !== before.status && data.status_updated_by !== me) {
        const who = data.status_updated_by ? ` by ${o.responderName(data.status_updated_by)}` : '';
        const title = now.status === 'FALSE_ALARM' ? 'Closed as false alarm' : `Now ${now.status}`;
        push({ key: `${d.id}:status:${now.status}:${ms(data.status_updated_at) || at}`, incidentId: d.id, kind: 'update', at, read: false,
          title, body: `${name}${who}` });
      }
      if (now.assignedSquad !== before.assignedSquad && data.assignedBy !== me) {
        push({ key: `${d.id}:team:${now.assignedSquad}:${ms(data.assignedAt) || at}`, incidentId: d.id, kind: 'update', at, read: false,
          title: now.assignedSquad ? 'Team assigned' : 'Team removed',
          body: `${now.assignedSquad ? o.squadLabel(now.assignedSquad) + ' · ' : ''}${name}` });
      }
    });
  }

  function newItem(id, data, at) {
    const beacon = data.sourceType === 'beacon';
    const read = at <= seenAt();
    return beacon
      ? { key: `${id}:new`, incidentId: id, kind: 'sos', at, read,
          title: 'SOS from a watch', body: `${label(id, data)}${data.triggerReason ? ' · ' + data.triggerReason : ''}` }
      : { key: `${id}:new`, incidentId: id, kind: 'report', at, read,
          title: data.reporterUid ? 'New civilian report' : 'New incident', body: label(id, data) };
  }

  /** The listener restarts on Refresh: re-baseline quietly, keep the list. */
  function reset() { baselined = false; }

  render();
  return { ingest, reset };
}
