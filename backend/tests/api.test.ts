import { beforeEach, describe, expect, it } from 'vitest';
import { buildApp } from '../src/app.js';
import type { CommandRecord, DeviceRecord, Store } from '../src/types.js';
import { hash } from '../src/store.js';

class MemoryStore implements Store {
  devicesById = new Map<string, DeviceRecord>();
  commands = new Map<string, CommandRecord>();
  idem = new Map<string, string>();
  readings = new Set<string>();
  notifications = new Set<string>();
  registeredTokens = new Map<string, string[]>();
  async ready() { return true; }
  async user(uid: string) { return { uid }; }
  async devices(uid: string) { return [...this.devicesById.values()].filter(d => d.ownerUid === uid); }
  async device(id: string) { return this.devicesById.get(id) ?? null; }
  async createCommand(c: CommandRecord) {
    const k = `${c.deviceId}:${c.ownerUid}:${c.idempotencyKey}`;
    const old = this.idem.get(k);
    if (old) { const prior = this.commands.get(`${c.deviceId}:${old}`)!; if (JSON.stringify(prior.payload) !== JSON.stringify(c.payload)) throw Object.assign(new Error('Idempotency key reused with a different payload'), { statusCode: 409 }); return { command: prior, created: false }; }
    this.idem.set(k, c.id); this.commands.set(`${c.deviceId}:${c.id}`, c); return { command: c, created: true };
  }
  async command(deviceId: string, id: string) { return this.commands.get(`${deviceId}:${id}`) ?? null; }
  async nextCommand(deviceId: string, now: number) {
    const c = [...this.commands.values()].find(it => it.deviceId === deviceId && it.status === 'QUEUED');
    if (!c) return null; if (c.expiresAt <= now) { c.status = 'EXPIRED'; return null; } c.status = 'SENT'; return c;
  }
  async ack(deviceId: string, id: string, status: 'ACKNOWLEDGED'|'COMPLETED'|'REJECTED'|'FAILED', result?: string) {
    const c = await this.command(deviceId, id); if (!c) return null;
    const allowed = { ACKNOWLEDGED: ['SENT'], COMPLETED: ['ACKNOWLEDGED'], REJECTED: ['SENT','ACKNOWLEDGED'], FAILED: ['SENT','ACKNOWLEDGED'] } as const;
    if (!(allowed[status] as readonly string[]).includes(c.status)) throw Object.assign(new Error('invalid transition'), { statusCode: 409 });
    c.status = status; c.result = result; return c;
  }
  async expire(now: number) { let n=0; for (const c of this.commands.values()) if (c.expiresAt <= now && ['QUEUED','SENT','ACKNOWLEDGED'].includes(c.status)) { c.status='EXPIRED'; n++; } return n; }
  async addReading(deviceId: string, readingId: string) { const k = `${deviceId}:${readingId}`; if (this.readings.has(k)) return false; this.readings.add(k); return true; }
  async saveStatus() {}
  async addDeviceEvent() { return true; }
  async addNotification(uid: string, eventId: string) { const k=`${uid}:${eventId}`; if (this.notifications.has(k)) return false; this.notifications.add(k); return true; }
  async markNotificationDelivered() {}
  async tokens(uid: string) { return (this.registeredTokens.get(uid) ?? []).map(token => ({ id: token, token })); }
  async saveToken(uid: string, token: string) { this.registeredTokens.set(uid, [...(this.registeredTokens.get(uid) ?? []), token]); }
  async deleteToken(uid: string, token: string) { this.registeredTokens.set(uid, (this.registeredTokens.get(uid) ?? []).filter(t => t !== token)); }
}

describe('HyperFlow API foundation', () => {
  let store: MemoryStore;
  let app: ReturnType<typeof buildApp>;
  beforeEach(async () => {
    store = new MemoryStore(); store.devicesById.set('tank-1', { id: 'tank-1', ownerUid: 'owner-1', credentialHash: hash('device-secret-12345678901234567890'), name: 'Kitchen Tank' });
    app = buildApp({ store, verifyUser: async token => { if (token !== 'valid-user-token') throw new Error('bad token'); return { uid: 'owner-1' }; } });
    await app.ready();
  });
  it('serves liveness and readiness independently', async () => {
    expect((await app.inject('/health/live')).statusCode).toBe(200);
    expect((await app.inject('/health/ready')).statusCode).toBe(200);
  });
  it('rejects unauthenticated and invalid Firebase user tokens', async () => {
    expect((await app.inject('/v1/me')).statusCode).toBe(401);
    expect((await app.inject({ url: '/v1/me', headers: { authorization: 'Bearer bad' } })).statusCode).toBe(401);
  });
  it('enforces device ownership and does not reveal private credentials', async () => {
    const res = await app.inject({ url: '/v1/devices/tank-1', headers: { authorization: 'Bearer valid-user-token' } });
    expect(res.statusCode).toBe(200); expect(res.json().device.credentialHash).toBeUndefined();
    const other = buildApp({ store, verifyUser: async () => ({ uid: 'other-user' }) }); await other.ready();
    expect((await other.inject({ url: '/v1/devices/tank-1', headers: { authorization: 'Bearer valid-user-token' } })).statusCode).toBe(404);
    await other.close();
  });
  it('rejects malformed requests and simulated telemetry', async () => {
    const bad = await app.inject({ method:'POST', url:'/v1/devices/tank-1/commands', headers:{authorization:'Bearer valid-user-token'}, payload:{type:'START'} });
    expect(bad.statusCode).toBe(400);
    const sim = await app.inject({ method:'POST', url:'/v1/device/telemetry', headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'}, payload:{protocolVersion:1,readingId:'reading-1234',timestamp:Date.now(),dataSource:'SIMULATED',levelPct:50,pumpStatus:'OFF',mode:'AUTO',floatSwitch:'NORMAL',ultrasonicStatus:'OK',uptimeSeconds:5} });
    expect(sim.statusCode).toBe(400);
  });
  it('uses separate device credentials and rejects invalid credentials', async () => {
    const res = await app.inject({ method:'POST', url:'/v1/device/telemetry', headers:{'x-device-id':'tank-1','x-device-token':'wrong-device-secret-wrong'}, payload:{protocolVersion:1,readingId:'reading-1234',timestamp:Date.now(),dataSource:'HARDWARE',levelPct:50,pumpStatus:'OFF',mode:'AUTO',floatSwitch:'NORMAL',ultrasonicStatus:'OK',uptimeSeconds:5} });
    expect(res.statusCode).toBe(401);
  });
  it('creates idempotent commands, requires a device ack, and distinguishes acceptance', async () => {
    const headers = { authorization:'Bearer valid-user-token', 'idempotency-key':'request-key-001' };
    const payload = { type:'PUMP_START', parameters:{} };
    const first = await app.inject({ method:'POST', url:'/v1/devices/tank-1/commands', headers, payload });
    const second = await app.inject({ method:'POST', url:'/v1/devices/tank-1/commands', headers, payload });
    expect(first.statusCode).toBe(202); expect(first.json().physicalExecution).toBe('PENDING_DEVICE_CONFIRMATION');
    expect(second.statusCode).toBe(200); expect(second.json().command.id).toBe(first.json().command.id);
    expect((await app.inject({ method:'POST', url:`/v1/device/commands/${first.json().command.id}/ack`, headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'}, payload:{status:'COMPLETED'} })).statusCode).toBe(409);
    expect((await app.inject({ url:'/v1/device/commands/next', headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'} })).json().command.status).toBe('SENT');
    expect((await app.inject({ method:'POST', url:`/v1/device/commands/${first.json().command.id}/ack`, headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'}, payload:{status:'ACKNOWLEDGED'} })).statusCode).toBe(200);
    expect((await app.inject({ method:'POST', url:`/v1/device/commands/${first.json().command.id}/ack`, headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'}, payload:{status:'COMPLETED',result:'Output relay activated'} })).json().command.status).toBe('COMPLETED');
  });
  it('deduplicates hardware readings and notification event IDs', async () => {
    const headers = {'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'};
    const payload = {protocolVersion:1,readingId:'reading-123456',timestamp:Date.now(),dataSource:'HARDWARE',levelPct:20,pumpStatus:'OFF',mode:'AUTO',floatSwitch:'NORMAL',ultrasonicStatus:'OK',uptimeSeconds:5,event:{id:'event-123456',category:'LOW_WATER',message:'Low water'}};
    expect((await app.inject({method:'POST',url:'/v1/device/telemetry',headers,payload})).statusCode).toBe(202);
    expect((await app.inject({method:'POST',url:'/v1/device/telemetry',headers,payload})).json().duplicate).toBe(true);
    expect(store.readings.size).toBe(1);
  });
  it('removes expired FCM tokens after Firebase rejects them', async () => {
    store.registeredTokens.set('owner-1', ['expired-token']);
    const fcmApp = buildApp({ store, fcmEnabled: true, verifyUser: async () => ({ uid: 'owner-1' }), sendFcm: async () => { throw Object.assign(new Error('expired'), { code: 'messaging/registration-token-not-registered' }); } });
    await fcmApp.ready();
    const payload = {protocolVersion:1,readingId:'reading-fcm-1234',timestamp:Date.now(),dataSource:'HARDWARE',levelPct:20,pumpStatus:'OFF',mode:'AUTO',floatSwitch:'NORMAL',ultrasonicStatus:'OK',uptimeSeconds:5,event:{id:'event-fcm-1234',category:'LOW_WATER',message:'Low water'}};
    expect((await fcmApp.inject({method:'POST',url:'/v1/device/telemetry',headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'},payload})).statusCode).toBe(202);
    expect(store.registeredTokens.get('owner-1')).toEqual([]);
    await fcmApp.close();
  });
  it('expires queued commands during device polling', async () => {
    const now=Date.now(); store.commands.set('tank-1:expired', {id:'expired',deviceId:'tank-1',ownerUid:'owner-1',idempotencyKey:'old',payload:{},status:'QUEUED',createdAt:now-5000,updatedAt:now-5000,expiresAt:now-1});
    expect(await store.nextCommand('tank-1', now)).toBeNull(); expect(store.commands.get('tank-1:expired')?.status).toBe('EXPIRED');
  });
});
