import { beforeEach, describe, expect, it } from 'vitest';
import { buildApp } from '../src/app.js';
import type { CommandRecord, DeviceDataSource, DeviceRecord, Store } from '../src/types.js';
import { hash } from '../src/store.js';

class MemoryStore implements Store {
  devicesById = new Map<string, DeviceRecord>();
  commands = new Map<string, CommandRecord>();
  idem = new Map<string, string>();
  registration = new Map<string, string>();
  readings = new Set<string>();
  events = new Set<string>();
  notifications = new Set<string>();
  statusSaves = 0;
  failNextStatusSave = false;
  storedSources: DeviceDataSource[] = [];
  registeredTokens = new Map<string, string[]>();
  readyOk = true;
  async ready() { if (!this.readyOk) throw new Error('backend detail remains internal'); return true; }
  async user(uid: string) { return { uid }; }
  async devices(uid: string) { return [...this.devicesById.values()].filter(d => d.ownerUid === uid); }
  async device(id: string) { return this.devicesById.get(id) ?? null; }
  async createDevice(device: DeviceRecord) { if (this.devicesById.has(device.id)) throw new Error('already exists'); this.devicesById.set(device.id, device); }
  async registerDevice(key: string, device: DeviceRecord) {
    const existing = this.registration.get(key);
    if (existing) { const old=this.devicesById.get(existing)!; if(old.revokedAt) throw Object.assign(new Error('registration revoked'),{statusCode:409}); this.devicesById.set(existing,{...old,name:device.name,credentialHash:device.credentialHash}); return {deviceId:existing,created:false}; }
    this.devicesById.set(device.id,device); this.registration.set(key,device.id); return {deviceId:device.id,created:true};
  }
  async updateDevice(id: string, fields: Record<string, unknown>) { const current=this.devicesById.get(id); if(current) this.devicesById.set(id,{...current,...fields}); }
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
    if (c.status === status) return c;
    const allowed = { ACKNOWLEDGED: ['SENT'], COMPLETED: ['ACKNOWLEDGED'], REJECTED: ['SENT','ACKNOWLEDGED'], FAILED: ['SENT','ACKNOWLEDGED'] } as const;
    if (!(allowed[status] as readonly string[]).includes(c.status)) throw Object.assign(new Error('invalid transition'), { statusCode: 409 });
    c.status = status; c.result = result; return c;
  }
  async expire(now: number) { let n=0; for (const c of this.commands.values()) if (c.expiresAt <= now && ['QUEUED','SENT','ACKNOWLEDGED'].includes(c.status)) { c.status='EXPIRED'; n++; } return n; }
  async addReading(deviceId: string, readingId: string, _data: Record<string, unknown>, source: DeviceDataSource) { const k = `${deviceId}:${readingId}`; if (this.readings.has(k)) return false; this.readings.add(k); this.storedSources.push(source); return true; }
  async saveStatus(_deviceId: string, _data: Record<string, unknown>, source: DeviceDataSource) { if (this.failNextStatusSave) { this.failNextStatusSave = false; throw new Error('transient saveStatus failure'); } this.statusSaves++; this.storedSources.push(source); }
  async addDeviceEvent(deviceId: string, eventId: string, _data: Record<string, unknown>, source: DeviceDataSource) { const k = `${deviceId}:${eventId}`; if (this.events.has(k)) return false; this.events.add(k); this.storedSources.push(source); return true; }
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
    expect((await app.inject('/')).json()).toMatchObject({ service: 'HyperFlow Backend', status: 'online', apiVersion: 'v1', health: { live: '/health/live', ready: '/health/ready' } });
    expect((await app.inject('/health/live')).statusCode).toBe(200);
    expect((await app.inject('/health/ready')).statusCode).toBe(200);
    store.readyOk = false;
    const unavailable = await app.inject('/health/ready'); expect(unavailable.statusCode).toBe(503); expect(unavailable.json()).toEqual({status:'not_ready'});
  });
  it('registers an owner-linked device with a one-time credential and supports rotation and revocation', async () => {
    const created = await app.inject({ method:'POST', url:'/v1/devices', headers:{authorization:'Bearer valid-user-token','idempotency-key':'setup-session-0001'}, payload:{name:'Garage tank'} });
    expect(created.statusCode).toBe(201);
    const { device, provisioning } = created.json();
    expect(device.name).toBe('Garage tank'); expect(provisioning.deviceToken).toHaveLength(43);
    expect(JSON.stringify(device)).not.toContain(provisioning.deviceToken);
    const record = await store.device(device.id); expect(record?.ownerUid).toBe('owner-1'); expect(record?.credentialHash).toBe(hash(provisioning.deviceToken));
    expect(JSON.stringify(await store.devices('owner-1'))).not.toContain(provisioning.deviceToken);
    const rotated = await app.inject({method:'POST',url:`/v1/devices/${device.id}/credential/rotate`,headers:{authorization:'Bearer valid-user-token'}});
    expect(rotated.statusCode).toBe(200); expect(rotated.json().provisioning.deviceToken).not.toBe(provisioning.deviceToken);
    const revoked = await app.inject({method:'POST',url:`/v1/devices/${device.id}/revoke`,headers:{authorization:'Bearer valid-user-token'}});
    expect(revoked.json().revoked).toBe(true);
    expect((await app.inject({ method:'POST', url:'/v1/devices', headers:{authorization:'Bearer valid-user-token','idempotency-key':'setup-session-0001'}, payload:{name:'Garage tank'} })).statusCode).toBe(409);
    expect((await app.inject({url:'/v1/device/commands/next',headers:{'x-device-id':device.id,'x-device-token':rotated.json().provisioning.deviceToken}})).statusCode).toBe(401);
  });
  it('reuses a registration when setup switches transports and rotates the retry credential', async () => {
    const headers={authorization:'Bearer valid-user-token','idempotency-key':'same-setup-0001'};
    const first=await app.inject({method:'POST',url:'/v1/devices',headers,payload:{name:'Kitchen'}});
    const retry=await app.inject({method:'POST',url:'/v1/devices',headers,payload:{name:'Kitchen'}});
    expect(first.statusCode).toBe(201); expect(retry.statusCode).toBe(200);
    expect(retry.json().device.id).toBe(first.json().device.id);
    expect(retry.json().provisioning.deviceToken).not.toBe(first.json().provisioning.deviceToken);
    expect(store.devicesById.size).toBe(2); // the original fixture plus one registration
    expect(store.devicesById.get(first.json().device.id)?.credentialHash).toBe(hash(retry.json().provisioning.deviceToken));
    expect((await app.inject({method:'POST',url:'/v1/devices',headers:{authorization:'Bearer valid-user-token'},payload:{name:'Missing key'}})).statusCode).toBe(400);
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
  it('renames only an owned device and validates the name', async () => {
    const headers = { authorization: 'Bearer valid-user-token' };
    const renamed = await app.inject({ method: 'PUT', url: '/v1/devices/tank-1/name', headers, payload: { name: 'Basement Tank' } });
    expect(renamed.statusCode).toBe(200);
    expect(renamed.json()).toMatchObject({ accepted: true, name: 'Basement Tank' });
    expect((await store.device('tank-1'))?.name).toBe('Basement Tank');

    const invalid = await app.inject({ method: 'PUT', url: '/v1/devices/tank-1/name', headers, payload: { name: ' ' } });
    expect(invalid.statusCode).toBe(400);
    const other = buildApp({ store, verifyUser: async () => ({ uid: 'other-user' }) }); await other.ready();
    expect((await other.inject({ method: 'PUT', url: '/v1/devices/tank-1/name', headers, payload: { name: 'Stolen' } })).statusCode).toBe(404);
    await other.close();
  });
  it('rejects malformed requests and simulated telemetry', async () => {
    const bad = await app.inject({ method:'POST', url:'/v1/devices/tank-1/commands', headers:{authorization:'Bearer valid-user-token'}, payload:{type:'START'} });
    expect(bad.statusCode).toBe(400);
    const sim = await app.inject({ method:'POST', url:'/v1/device/telemetry', headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'}, payload:{protocolVersion:1,readingId:'reading-1234',timestamp:Date.now(),dataSource:'SIMULATED',levelPct:50,pumpStatus:'OFF',mode:'AUTO',floatSwitch:'NORMAL',ultrasonicStatus:'OK',uptimeSeconds:5} });
    expect(sim.statusCode).toBe(400);
  });
  it('accepts simulated telemetry only for a server-classified virtual device', async () => {
    const virtualToken = 'virtual-device-secret-12345678901234567890';
    store.devicesById.set('virtual-test-1', { id:'virtual-test-1', ownerUid:'owner-1', credentialHash:hash(virtualToken), name:'Virtual Test Device', deviceKind:'VIRTUAL', dataSource:'SIMULATED' });
    const payload = { protocolVersion:1, readingId:'virtual-reading-1', bootId:'virtual-boot-01', timestamp:Date.now(), dataSource:'SIMULATED', levelPct:50, waterDistanceCm:110, tankVolumeLitres:250, pumpStatus:'UNKNOWN', relayOutputState:'OFF', pumpRequestedState:'OFF', mode:'AUTO', floatSwitch:'TRIPPED', overflowFloatState:'TRIPPED', sourceLowFloatState:'NORMAL', safetyState:'BLOCKED', ultrasonicStatus:'OK', uptimeSeconds:5, event:{id:'virtual-event-01',category:'OVERFLOW_WARNING',message:'Virtual overflow trip'} };
    const headers = { 'x-device-id':'virtual-test-1', 'x-device-token':virtualToken };
    const accepted = await app.inject({ method:'POST', url:'/v1/device/telemetry', headers, payload });
    expect(accepted.statusCode).toBe(202);
    expect(accepted.json()).toMatchObject({ accepted:true, dataSource:'SIMULATED' });
    expect(store.storedSources).toEqual(['SIMULATED','SIMULATED','SIMULATED']);
    expect(store.notifications.size).toBe(0);
    const impersonation = await app.inject({ method:'POST', url:'/v1/device/telemetry', headers, payload:{ ...payload, readingId:'virtual-reading-2', dataSource:'HARDWARE' } });
    expect(impersonation.statusCode).toBe(403);
    const physicalImpersonation = await app.inject({ method:'POST', url:'/v1/device/telemetry', headers:{ 'x-device-id':'tank-1', 'x-device-token':'device-secret-12345678901234567890' }, payload:{ ...payload, readingId:'virtual-reading-3', dataSource:'SIMULATED' } });
    expect(physicalImpersonation.statusCode).toBe(403);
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
    expect((await app.inject({ method:'POST', url:`/v1/device/commands/${first.json().command.id}/ack`, headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'}, payload:{status:'ACKNOWLEDGED'} })).statusCode).toBe(200);
    expect((await app.inject({ method:'POST', url:`/v1/device/commands/${first.json().command.id}/ack`, headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'}, payload:{status:'COMPLETED',result:'Output relay activated'} })).json().command.status).toBe('COMPLETED');
  });
  it('deduplicates hardware readings and heals unfinished status on retry', async () => {
    const headers = {'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'};
    const payload = {protocolVersion:1,readingId:'reading-123456',timestamp:Date.now(),dataSource:'HARDWARE',levelPct:20,waterDistanceCm:32,pumpStatus:'OFF',mode:'AUTO',floatSwitch:'NORMAL',ultrasonicStatus:'OK',uptimeSeconds:5,event:{id:'event-123456',category:'LOW_WATER',message:'Low water'}};
    store.failNextStatusSave = true;
    expect((await app.inject({method:'POST',url:'/v1/device/telemetry',headers,payload})).statusCode).toBe(500);
    expect(store.readings.size).toBe(1);
    expect(store.statusSaves).toBe(0);
    const retry = await app.inject({method:'POST',url:'/v1/device/telemetry',headers,payload});
    expect(retry.statusCode).toBe(200);
    expect(retry.json().duplicate).toBe(true);
    expect(store.readings.size).toBe(1);
    expect(store.events.size).toBe(1);
    expect(store.statusSaves).toBe(1);
  });
  it('accepts sensor-fault heartbeat telemetry without inventing a water level', async () => {
    const response = await app.inject({ method:'POST', url:'/v1/device/telemetry', headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'}, payload:{protocolVersion:1,readingId:'reading-fault-1234',bootId:'boot-123456',sequenceNumber:3,firmwareVersion:'1.0.0',timestamp:Date.now(),dataSource:'HARDWARE',pumpStatus:'OFF',relayOutputState:'OFF',pumpRequestedState:'OFF',mode:'AUTO',floatSwitch:'NORMAL',overflowFloatState:'NORMAL',sourceLowFloatState:'NORMAL',safetyState:'BLOCKED',faultCodes:['ULTRASONIC_FAULT'],ultrasonicStatus:'FAULT',uptimeSeconds:12} });
    expect(response.statusCode).toBe(202);
  });
  it('removes expired FCM tokens after Firebase rejects them', async () => {
    store.registeredTokens.set('owner-1', ['expired-token']);
    const fcmApp = buildApp({ store, fcmEnabled: true, verifyUser: async () => ({ uid: 'owner-1' }), sendFcm: async () => { throw Object.assign(new Error('expired'), { code: 'messaging/registration-token-not-registered' }); } });
    await fcmApp.ready();
    const payload = {protocolVersion:1,readingId:'reading-fcm-1234',timestamp:Date.now(),dataSource:'HARDWARE',levelPct:20,waterDistanceCm:32,pumpStatus:'OFF',mode:'AUTO',floatSwitch:'NORMAL',ultrasonicStatus:'OK',uptimeSeconds:5,event:{id:'event-fcm-1234',category:'LOW_WATER',message:'Low water'}};
    expect((await fcmApp.inject({method:'POST',url:'/v1/device/telemetry',headers:{'x-device-id':'tank-1','x-device-token':'device-secret-12345678901234567890'},payload})).statusCode).toBe(202);
    expect(store.registeredTokens.get('owner-1')).toEqual([]);
    await fcmApp.close();
  });
  it('expires queued commands during device polling', async () => {
    const now=Date.now(); store.commands.set('tank-1:expired', {id:'expired',deviceId:'tank-1',ownerUid:'owner-1',idempotencyKey:'old',payload:{},status:'QUEUED',createdAt:now-5000,updatedAt:now-5000,expiresAt:now-1});
    expect(await store.nextCommand('tank-1', now)).toBeNull(); expect(store.commands.get('tank-1:expired')?.status).toBe('EXPIRED');
  });
});
