import { createHash, timingSafeEqual } from 'node:crypto';
import type { CommandRecord, DeviceDataSource, DeviceRecord, Store } from './types.js';
import { FieldValue, getFirestore, Timestamp } from 'firebase-admin/firestore';

export const hash = (value: string) => createHash('sha256').update(value).digest('hex');
export const equalHash = (a: string, b: string) => {
  const aa = Buffer.from(a, 'hex'); const bb = Buffer.from(b, 'hex');
  return aa.length === bb.length && timingSafeEqual(aa, bb);
};
const millis = (v: unknown) => v instanceof Timestamp ? v.toMillis() : typeof v === 'number' ? v : Date.now();

export class FirestoreStore implements Store {
  private db = getFirestore();
  async ready() { await this.db.doc('_health/ready').get(); return true; }
  async user(uid: string) { const s = await this.db.doc(`users/${uid}`).get(); return s.exists ? s.data()! : { uid }; }
  async devices(uid: string): Promise<DeviceRecord[]> {
    const snap = await this.db.collection('devices').where('ownerUid', '==', uid).get();
    return Promise.all(snap.docs.map(async d => {
      const credential = await d.ref.collection('private').doc('credentials').get();
      return { id: d.id, ...d.data(), credentialHash: credential.get('credentialHash') ?? d.get('credentialHash') } as DeviceRecord;
    }));
  }
  async device(id: string): Promise<DeviceRecord | null> {
    const ref = this.db.doc(`devices/${id}`); const d = await ref.get();
    if (!d.exists) return null;
    const credential = await ref.collection('private').doc('credentials').get();
    return { id: d.id, ...d.data(), credentialHash: credential.get('credentialHash') ?? d.get('credentialHash') } as DeviceRecord;
  }
  async createDevice(device: DeviceRecord) {
    const ref = this.db.doc(`devices/${device.id}`);
    await this.db.runTransaction(async tx => {
      tx.create(ref, {
      ownerUid: device.ownerUid,
      name: device.name,
      deviceKind: 'HARDWARE',
      registeredAt: FieldValue.serverTimestamp(),
      lastSeenAt: null,
      revokedAt: null,
      status: null,
      dataSource: 'HARDWARE',
      protocolVersion: 1,
      configuration: { mode: 'AUTO', pumpOnPct: 25, pumpOffPct: 90, maxRuntimeSeconds: 2700, telemetryIntervalSeconds: 5, heartbeatIntervalSeconds: 15 }
      });
      tx.create(ref.collection('private').doc('credentials'), { credentialHash: device.credentialHash, createdAt: FieldValue.serverTimestamp() });
    });
  }
  async registerDevice(idempotencyHash: string, device: DeviceRecord) {
    const registration = this.db.doc(`users/${device.ownerUid}/deviceRegistrations/${idempotencyHash}`);
    const requested = this.db.doc(`devices/${device.id}`);
    return this.db.runTransaction(async tx => {
      const existing = await tx.get(registration);
      if (existing.exists) {
        const existingId = String(existing.get('deviceId'));
        const existingRef = this.db.doc(`devices/${existingId}`);
        const existingDevice = await tx.get(existingRef);
        if (!existingDevice.exists || existingDevice.get('ownerUid') !== device.ownerUid) throw new Error('Device registration mapping is invalid');
        if (existingDevice.get('revokedAt') != null) throw Object.assign(new Error('Device registration was revoked; start a new registration'), { statusCode: 409 });
        tx.set(existingRef.collection('private').doc('credentials'), { credentialHash: device.credentialHash, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
        tx.set(existingRef, { name: device.name, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
        return { deviceId: existingId, created: false };
      }
      tx.create(requested, {
        ownerUid: device.ownerUid, name: device.name, deviceKind: 'HARDWARE', registeredAt: FieldValue.serverTimestamp(),
        lastSeenAt: null, revokedAt: null, status: null, dataSource: 'HARDWARE', protocolVersion: 1,
        configuration: { mode: 'AUTO', pumpOnPct: 25, pumpOffPct: 90, maxRuntimeSeconds: 2700, telemetryIntervalSeconds: 5, heartbeatIntervalSeconds: 15 }
      });
      tx.create(requested.collection('private').doc('credentials'), { credentialHash: device.credentialHash, createdAt: FieldValue.serverTimestamp() });
      tx.create(registration, { deviceId: device.id, createdAt: FieldValue.serverTimestamp() });
      return { deviceId: device.id, created: true };
    });
  }
  async updateDevice(id: string, fields: Record<string, unknown>) {
    const { credentialHash, ...publicFields } = fields;
    const batch = this.db.batch();
    if (Object.keys(publicFields).length) batch.set(this.db.doc(`devices/${id}`), publicFields, { merge: true });
    if (typeof credentialHash === 'string') batch.set(this.db.doc(`devices/${id}/private/credentials`), { credentialHash, updatedAt: FieldValue.serverTimestamp() }, { merge: true });
    await batch.commit();
  }
  async createCommand(c: CommandRecord) {
    const ref = this.db.doc(`devices/${c.deviceId}/commands/${c.id}`);
    const idem = this.db.doc(`devices/${c.deviceId}/idempotency/${hash(`${c.ownerUid}:${c.idempotencyKey}`)}`);
    return this.db.runTransaction(async tx => {
      const old = await tx.get(idem);
      if (old.exists) {
        const priorRef = this.db.doc(`devices/${c.deviceId}/commands/${old.get('commandId')}`);
        const prior = await tx.get(priorRef);
        if (!prior.exists || hash(JSON.stringify(prior.get('payload'))) !== hash(JSON.stringify(c.payload))) throw Object.assign(new Error('Idempotency key reused with a different payload'), { statusCode: 409 });
        return { command: fromCommand(prior.id, prior.data()!), created: false };
      }
      tx.create(ref, { ...c, createdAt: FieldValue.serverTimestamp(), updatedAt: FieldValue.serverTimestamp(), expiresAt: Timestamp.fromMillis(c.expiresAt) });
      tx.create(idem, { commandId: c.id, payloadHash: hash(JSON.stringify(c.payload)), createdAt: FieldValue.serverTimestamp() });
      return { command: c, created: true };
    });
  }
  async command(deviceId: string, id: string) { const d = await this.db.doc(`devices/${deviceId}/commands/${id}`).get(); return d.exists ? fromCommand(d.id, d.data()!) : null; }
  async nextCommand(deviceId: string, now: number) {
    const snap = await this.db.collection(`devices/${deviceId}/commands`).where('status', '==', 'QUEUED').orderBy('createdAt').limit(1).get();
    if (snap.empty) return null; const doc = snap.docs[0]!;
    return this.db.runTransaction(async tx => {
      const fresh = await tx.get(doc.ref); if (!fresh.exists || fresh.get('status') !== 'QUEUED') return null;
      const c = fromCommand(fresh.id, fresh.data()!);
      if (c.expiresAt <= now) { tx.update(doc.ref, { status: 'EXPIRED', updatedAt: FieldValue.serverTimestamp() }); return null; }
      tx.update(doc.ref, { status: 'SENT', updatedAt: FieldValue.serverTimestamp() }); return { ...c, status: 'SENT' as const };
    });
  }
  async ack(deviceId: string, id: string, status: 'ACKNOWLEDGED'|'COMPLETED'|'REJECTED'|'FAILED', result?: string) {
    const ref = this.db.doc(`devices/${deviceId}/commands/${id}`);
    return this.db.runTransaction(async tx => {
      const s = await tx.get(ref); if (!s.exists) return null; const current = s.get('status') as string;
      if (current === status) return fromCommand(s.id, s.data()!);
      const allowed: Record<string,string[]> = { ACKNOWLEDGED: ['SENT'], COMPLETED: ['ACKNOWLEDGED'], REJECTED: ['SENT','ACKNOWLEDGED'], FAILED: ['SENT','ACKNOWLEDGED'] };
      if (!(allowed[status] ?? []).includes(current)) throw Object.assign(new Error(`Invalid command transition ${current} -> ${status}`), { statusCode: 409 });
      tx.update(ref, { status, result: result ?? null, updatedAt: FieldValue.serverTimestamp() });
      return { ...fromCommand(s.id, s.data()!), status, result };
    });
  }
  async expire(now: number) {
    const snap = await this.db.collectionGroup('commands').where('expiresAt', '<=', Timestamp.fromMillis(now)).limit(400).get();
    const pending = snap.docs.filter(d => ['QUEUED','SENT','ACKNOWLEDGED'].includes(d.get('status')));
    const batch = this.db.batch(); pending.forEach(d => batch.update(d.ref, { status: 'EXPIRED', updatedAt: FieldValue.serverTimestamp() })); await batch.commit(); return pending.length;
  }
  async addReading(deviceId: string, readingId: string, data: Record<string, unknown>, dataSource: DeviceDataSource) {
    const ref = this.db.doc(`devices/${deviceId}/readings/${readingId}`);
    return this.db.runTransaction(async tx => { const old = await tx.get(ref); if (old.exists) return false; tx.create(ref, { ...data, receivedAt: FieldValue.serverTimestamp(), dataSource }); return true; });
  }
  async saveStatus(deviceId: string, data: Record<string, unknown>, dataSource: DeviceDataSource) {
    const ref = this.db.doc(`devices/${deviceId}/status/latest`);
    const deviceRef = this.db.doc(`devices/${deviceId}`);
    const incomingTimestamp = typeof data.timestamp === 'number' ? data.timestamp : 0;
    await this.db.runTransaction(async tx => {
      const old = await tx.get(ref);
      if (old.exists && typeof old.get('timestamp') === 'number' && old.get('timestamp') > incomingTimestamp) return;
      const latest: Record<string, unknown> = { ...data, updatedAt: FieldValue.serverTimestamp(), dataSource };
      if (data.ultrasonicStatus !== 'OK') {
        latest.levelPct = FieldValue.delete();
        if (data.waterDistanceCm === undefined) {
          latest.waterDistanceCm = FieldValue.delete();
        }
        latest.tankVolumeLitres = FieldValue.delete();
      }
      tx.set(ref, latest, { merge: true });
      tx.set(deviceRef, { lastSeenAt: FieldValue.serverTimestamp(), firmwareVersion: data.firmwareVersion ?? null, status: { ...data, dataSource } }, { merge: true });
    });
  }
  async addDeviceEvent(deviceId: string, eventId: string, data: Record<string, unknown>, dataSource: DeviceDataSource) {
    const ref = this.db.doc(`devices/${deviceId}/events/${eventId}`);
    return this.db.runTransaction(async tx => {
      const old = await tx.get(ref); if (old.exists) return false;
      tx.create(ref, { ...data, eventId, createdAt: FieldValue.serverTimestamp(), dataSource });
      if (data.isAlert === true) tx.create(this.db.doc(`devices/${deviceId}/alerts/${eventId}`), { ...data, eventId, createdAt: FieldValue.serverTimestamp(), dataSource, resolved: false });
      return true;
    });
  }
  async addNotification(uid: string, eventId: string, data: Record<string, unknown>) {
    const ref = this.db.doc(`users/${uid}/notifications/${eventId}`);
    return this.db.runTransaction(async tx => { const old = await tx.get(ref); if (old.exists) return old.get('deliveryStatus') === 'PENDING'; tx.create(ref, { ...data, eventId, createdAt: FieldValue.serverTimestamp(), deliveryStatus: 'PENDING', attempts: 0 }); return true; });
  }
  async markNotificationDelivered(uid: string, eventId: string) { await this.db.doc(`users/${uid}/notifications/${eventId}`).set({ deliveryStatus: 'SENT', sentAt: FieldValue.serverTimestamp(), attempts: FieldValue.increment(1) }, { merge: true }); }
  async tokens(uid: string) { const s = await this.db.collection(`users/${uid}/tokens`).get(); return s.docs.map(d => ({ id: d.id, token: d.get('token') as string })); }
  async saveToken(uid: string, token: string) { await this.db.doc(`users/${uid}/tokens/${hash(token)}`).set({ token, updatedAt: FieldValue.serverTimestamp() }, { merge: true }); }
  async deleteToken(uid: string, token: string) { await this.db.doc(`users/${uid}/tokens/${hash(token)}`).delete(); }
}

function fromCommand(id: string, d: Record<string, unknown>): CommandRecord {
  return { ...(d as unknown as CommandRecord), id, createdAt: millis(d.createdAt), updatedAt: millis(d.updatedAt), expiresAt: millis(d.expiresAt) };
}
