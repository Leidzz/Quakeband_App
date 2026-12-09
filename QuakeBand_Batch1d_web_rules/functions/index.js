/**
 * QuakeBand Cloud Function (contract v8): push to the rescue team when the head responder assigns an incident.
 *
 * Trigger: any write to incidents/{id} where assignedSquad becomes a (new) squad id, or assignedAt changes
 * (re-assigning the same team). Sends a data-only, high-priority FCM message to every active responder of that
 * squad who has a token in fcmTokens/{uid}, except whoever made the assignment. The app draws the notification
 * (QuakeBandMessagingService). Dead tokens are deleted.
 *
 * Needs the Blaze (pay-as-you-go) plan: Cloud Functions cannot be deployed on the free Spark plan.
 * Deploy from this folder's parent:  firebase deploy --only functions
 * Uses the Admin SDK's built-in credentials on Google's servers: no service account key file is needed or allowed here.
 */
const { onDocumentWritten } = require('firebase-functions/v2/firestore');
const { setGlobalOptions, logger } = require('firebase-functions/v2');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { getMessaging } = require('firebase-admin/messaging');

initializeApp();
// Region: a Firestore trigger must run in (or match) the database's location. If deploy says the region does not
// match, add  region: '<your Firestore location, e.g. asia-southeast1>'  below.
setGlobalOptions({ maxInstances: 5 });

const CLOSED = new Set(['RESCUED', 'FALSE_ALARM']);
const ms = (ts) => (ts && typeof ts.toMillis === 'function' ? ts.toMillis() : 0);

exports.notifyTeamOnAssign = onDocumentWritten('incidents/{incidentId}', async (event) => {
  const before = event.data?.before?.exists ? event.data.before.data() : null;
  const after = event.data?.after?.exists ? event.data.after.data() : null;
  if (!after) return;
  const squad = typeof after.assignedSquad === 'string' ? after.assignedSquad : '';
  if (!squad || squad.includes('/')) return;
  const changed = !before || before.assignedSquad !== squad || ms(before.assignedAt) !== ms(after.assignedAt);
  if (!changed) return;
  if (CLOSED.has(String(after.status || '').toUpperCase())) return;

  const db = getFirestore();
  const incidentId = event.params.incidentId;
  // A beacon incident is auto-assigned to the detecting responder's team; skip that responder.
  const skip = new Set([after.assignedBy, after.detectedBy].filter(Boolean));

  const team = await db.collection('responders').where('squad_id', '==', squad).get();
  const uids = team.docs
    .filter((d) => d.get('role') === 'responder' && d.get('active') !== false && !skip.has(d.id))
    .map((d) => d.id);
  if (!uids.length) return;

  const tokenDocs = await db.getAll(...uids.map((u) => db.collection('fcmTokens').doc(u)));
  const targets = tokenDocs
    .filter((d) => d.exists && typeof d.get('token') === 'string' && d.get('token'))
    .map((d) => ({ uid: d.id, token: d.get('token') }));
  if (!targets.length) return;

  const beacon = after.sourceType === 'beacon';
  const title = beacon ? 'New SOS assigned to your team' : 'New report assigned to your team';
  const where = after.landmark || after.barangay || (after.deviceId ? `Watch ${after.deviceId}` : '');
  const what = after.incidentType || after.triggerReason || '';
  const body = [what, where].filter(Boolean).join(' · ') || 'Open Team incidents in QuakeBand.';

  const results = await Promise.all(targets.map(({ uid, token }) =>
    getMessaging().send({
      token,
      data: { type: 'assignment', incidentId, uid, title: title.slice(0, 120), body: String(body).slice(0, 300) },
      android: { priority: 'high', ttl: 6 * 3600 * 1000 },
    }).then(() => null).catch((err) => ({ uid, code: err?.errorInfo?.code || err?.code || 'unknown' }))));

  const dead = results.filter((r) => r && (r.code === 'messaging/registration-token-not-registered'
    || r.code === 'messaging/invalid-registration-token'));
  await Promise.all(dead.map((r) => db.collection('fcmTokens').doc(r.uid).delete().catch(() => null)));
  logger.info('assignment push', { incidentId, squad, sent: targets.length - results.filter(Boolean).length,
    failed: results.filter(Boolean).length, removed: dead.length });
});
