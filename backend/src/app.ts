import Fastify, { type FastifyInstance, type FastifyRequest } from 'fastify';
import rateLimit from '@fastify/rate-limit';
import sensible from '@fastify/sensible';
import { z } from 'zod';
import { getAuth } from 'firebase-admin/auth';
import { getMessaging } from 'firebase-admin/messaging';
import { randomUUID } from 'node:crypto';
import { randomBytes } from 'node:crypto';
import type { Store } from './types.js';
import { equalHash, hash } from './store.js';

type Options = { store: Store; verifyUser?: (token: string) => Promise<{ uid: string; email?: string }>; fcmEnabled?: boolean; sendFcm?: (token: string, event: { eventId: string; deviceId: string; category: string; title: string; body: string }) => Promise<void> };
declare module 'fastify' { interface FastifyRequest { userUid?: string; deviceId?: string; } }
const safeId = z.string().regex(/^[A-Za-z0-9_-]{1,100}$/);
const idParam = z.object({ deviceId: safeId });
const commandBody = z.object({ type: z.enum(['PUMP_START','PUMP_STOP','SET_MODE','UPDATE_CONFIG']), parameters: z.record(z.string(), z.unknown()).default({}).refine(value => JSON.stringify(value).length <= 4096), expiresInSeconds: z.number().int().min(30).max(3600).default(300) });
const ackBody = z.object({ status: z.enum(['ACKNOWLEDGED','COMPLETED','REJECTED','FAILED']), result: z.string().max(500).optional() });
const tokenBody = z.object({ token: z.string().min(40).max(4096) });
const deviceRegistration = z.object({ name: z.string().trim().min(1).max(80) });
const deviceConfiguration = z.object({ mode: z.enum(['AUTO','MANUAL']), pumpOnPct: z.number().int().min(1).max(98), pumpOffPct: z.number().int().min(2).max(99), maxRuntimeSeconds: z.number().int().min(60).max(86_400), telemetryIntervalSeconds: z.number().int().min(5).max(60).default(5), heartbeatIntervalSeconds: z.number().int().min(15).max(300).default(15) }).refine(c => c.pumpOnPct < c.pumpOffPct, 'pumpOnPct must be below pumpOffPct');
const telemetry = z.object({ protocolVersion: z.literal(1), readingId: z.string().regex(/^[A-Za-z0-9_-]{8,128}$/), bootId: z.string().regex(/^[A-Za-z0-9_-]{8,64}$/).optional(), sequenceNumber: z.number().int().nonnegative().optional(), firmwareVersion: z.string().min(1).max(40).optional(), timestamp: z.number().int().positive().refine(t => t >= Date.now() - 14 * 86_400_000 && t <= Date.now() + 300_000), dataSource: z.enum(['HARDWARE','SIMULATED']), levelPct: z.number().min(0).max(100).optional(), waterDistanceCm: z.number().min(1).max(450).optional(), tankVolumeLitres: z.number().min(0).max(10_000_000).optional(), pumpStatus: z.enum(['ON','OFF','UNKNOWN']), relayOutputState: z.enum(['ON','OFF']).optional(), pumpRequestedState: z.enum(['ON','OFF']).optional(), mode: z.enum(['AUTO','MANUAL']), floatSwitch: z.enum(['NORMAL','TRIPPED','FAULT','UNKNOWN']), overflowFloatState: z.enum(['NORMAL','TRIPPED','FAULT','UNKNOWN']).optional(), sourceLowFloatState: z.enum(['NORMAL','TRIPPED','FAULT','UNKNOWN']).optional(), safetyState: z.enum(['READY','BLOCKED','FAULT']).optional(), faultCodes: z.array(z.string().regex(/^[A-Z0-9_]{1,48}$/)).max(16).optional(), ultrasonicStatus: z.enum(['OK','FAULT','MISSING']), uptimeSeconds: z.number().int().nonnegative(), wifiRssi: z.number().int().min(-127).max(0).optional(), event: z.object({ id: z.string().regex(/^[A-Za-z0-9_-]{8,128}$/), category: z.enum(['LOW_WATER','CRITICAL_LOW_WATER','HIGH_WATER','OVERFLOW_WARNING','SOURCE_TANK_EMPTY','PUMP_STARTED','PUMP_STOPPED','PUMP_RUNTIME_EXCEEDED','SENSOR_FAILURE','DEVICE_DISCONNECTED','DEVICE_RECONNECTED','SAFETY_EVENT']), message: z.string().max(240) }).optional() }).refine(d => d.ultrasonicStatus !== 'OK' || (d.levelPct !== undefined && d.waterDistanceCm !== undefined), 'Valid sensor data requires a measured level and distance');

export function buildApp(options: Options): FastifyInstance {
  const app = Fastify({
    logger: { redact: { paths: ['req.headers.authorization', 'req.headers.x-device-token', 'req.headers.cookie'], censor: '[REDACTED]' } },
    genReqId: req => String(req.headers['x-request-id'] ?? randomUUID())
  });
  app.register(sensible);
  app.register(rateLimit, { max: 120, timeWindow: '1 minute' });
  app.setErrorHandler((error, request, reply) => {
    request.log.error({ err: error }, 'request failed');
    const status = error instanceof z.ZodError ? 400 : (error as { statusCode?: number }).statusCode ?? 500;
    const message = error instanceof z.ZodError ? 'Invalid request' : status >= 500 ? 'internal_error' : error instanceof Error ? error.message : 'request_failed';
    reply.code(status).send({ error: message, requestId: request.id });
  });
  const userAuth = async (req: FastifyRequest) => {
    const header = req.headers.authorization;
    if (!header?.startsWith('Bearer ')) throw app.httpErrors.unauthorized('Firebase bearer token required');
    const token = header.slice(7);
    try { const user = options.verifyUser ? await options.verifyUser(token) : await getAuth().verifyIdToken(token); req.userUid = user.uid; }
    catch { throw app.httpErrors.unauthorized('Invalid Firebase ID token'); }
  };
  const deviceAuth = async (req: FastifyRequest) => {
    const token = req.headers['x-device-token'];
    if (typeof token !== 'string' || token.length < 24) throw app.httpErrors.unauthorized('Device credential required');
    const pathId = req.params && typeof req.params === 'object' && 'deviceId' in req.params ? String((req.params as {deviceId:string}).deviceId) : undefined;
    const headerId = req.headers['x-device-id'];
    const deviceId = pathId ?? (typeof headerId === 'string' ? headerId : undefined);
    if (!deviceId || !safeId.safeParse(deviceId).success) throw app.httpErrors.unauthorized('Invalid device credential');
    const device = deviceId ? await options.store.device(deviceId) : null;
    if (!device || device.revokedAt || !equalHash(device.credentialHash, hash(token))) throw app.httpErrors.unauthorized('Invalid device credential');
    req.deviceId = device.id;
  };
  const ownedDevice = async (uid: string, deviceId: string) => {
    const device = await options.store.device(deviceId);
    if (!device || device.ownerUid !== uid) throw app.httpErrors.notFound('Device not found');
    return device;
  };

  app.get('/health/live', async () => ({ status: 'live' }));
  app.get('/', async () => ({ service: 'HyperFlow Backend', status: 'online', apiVersion: 'v1', health: { live: '/health/live', ready: '/health/ready' }, description: 'Authenticated API for HyperFlow device telemetry and pump commands.' }));
  app.get('/health/ready', async (_req, reply) => {
    try { if (!await options.store.ready()) throw new Error('not ready'); return { status: 'ready' }; }
    catch { return reply.code(503).send({ status: 'not_ready' }); }
  });
  app.get('/v1/me', { preHandler: userAuth }, async req => ({ uid: req.userUid, profile: await options.store.user(req.userUid!) }));
  app.post('/v1/devices', { preHandler: userAuth }, async (req, reply) => {
    const { name } = deviceRegistration.parse(req.body);
    const key = req.headers['idempotency-key'];
    if (typeof key !== 'string' || key.length < 8 || key.length > 128) throw app.httpErrors.badRequest('Idempotency-Key header is required');
    const id = `hf-${randomUUID()}`;
    const deviceToken = randomBytes(32).toString('base64url');
    const result = await options.store.registerDevice(hash(`${req.userUid}:${key}`), { id, ownerUid: req.userUid!, credentialHash: hash(deviceToken), name, revokedAt: null });
    reply.code(result.created ? 201 : 200);
    return { device: { id: result.deviceId, name, status: null, dataSource: 'HARDWARE', configuration: { mode: 'AUTO', pumpOnPct: 25, pumpOffPct: 90, maxRuntimeSeconds: 2700, telemetryIntervalSeconds: 5, heartbeatIntervalSeconds: 15 } }, provisioning: { deviceToken, shownOnce: true, warning: 'Save this token now. It is returned only once and cannot be recovered.' }, created: result.created };
  });
  app.get('/v1/devices', { preHandler: userAuth }, async req => ({ devices: (await options.store.devices(req.userUid!)).map(({ credentialHash: _secret, ...d }) => d) }));
  app.get('/v1/devices/:deviceId', { preHandler: userAuth }, async req => {
    const { deviceId } = idParam.parse(req.params); const { credentialHash: _secret, ...device } = await ownedDevice(req.userUid!, deviceId); return { device };
  });
  app.get('/v1/devices/:deviceId/status', { preHandler: userAuth }, async req => {
    const { deviceId } = idParam.parse(req.params); const d = await ownedDevice(req.userUid!, deviceId); return { deviceId, status: d.status ?? null };
  });
  app.put('/v1/devices/:deviceId/config', { preHandler: userAuth }, async req => {
    const { deviceId } = idParam.parse(req.params); await ownedDevice(req.userUid!, deviceId);
    const config = deviceConfiguration.parse(req.body);
    await options.store.updateDevice(deviceId, { configuration: config, updatedAt: Date.now() });
    return { accepted: true, configuration: config };
  });
  app.put('/v1/devices/:deviceId/name', { preHandler: userAuth }, async req => {
    const { deviceId } = z.object({ deviceId: safeId }).parse(req.params);
    const { name } = z.object({ name: z.string().trim().min(1).max(80) }).parse(req.body);
    const device = await options.store.device(deviceId);
    if (!device || device.ownerUid !== req.userUid) throw app.httpErrors.notFound('Device not found');
    if (device.revokedAt) throw app.httpErrors.conflict('Device is revoked');
    await options.store.updateDevice(deviceId, { name, updatedAt: Date.now() });
    return { accepted: true, name };
  });
  app.post('/v1/devices/:deviceId/credential/rotate', { preHandler: userAuth }, async req => {
    const { deviceId } = idParam.parse(req.params); await ownedDevice(req.userUid!, deviceId);
    const deviceToken = randomBytes(32).toString('base64url');
    await options.store.updateDevice(deviceId, { credentialHash: hash(deviceToken), credentialRotatedAt: Date.now(), revokedAt: null });
    return { deviceId, provisioning: { deviceToken, shownOnce: true, warning: 'Replace the stored token on the device now. The prior token is invalid.' } };
  });
  app.post('/v1/devices/:deviceId/revoke', { preHandler: userAuth }, async req => {
    const { deviceId } = idParam.parse(req.params); await ownedDevice(req.userUid!, deviceId);
    await options.store.updateDevice(deviceId, { revokedAt: Date.now() });
    return { deviceId, revoked: true };
  });
  app.post('/v1/devices/:deviceId/commands', { preHandler: userAuth }, async (req, reply) => {
    const { deviceId } = idParam.parse(req.params); const device = await ownedDevice(req.userUid!, deviceId);
    if (device.revokedAt) throw app.httpErrors.conflict('Device credential has been revoked');
    const body = commandBody.parse(req.body); const key = req.headers['idempotency-key'];
    if (typeof key !== 'string' || key.length < 8 || key.length > 128) throw app.httpErrors.badRequest('Idempotency-Key header is required');
    const now = Date.now(); const command = { id: randomUUID(), deviceId, ownerUid: req.userUid!, idempotencyKey: key, payload: { type: body.type, parameters: body.parameters }, status: 'QUEUED' as const, createdAt: now, updatedAt: now, expiresAt: now + body.expiresInSeconds * 1000 };
    const result = await options.store.createCommand(command);
    reply.code(result.created ? 202 : 200);
    return { accepted: true, physicalExecution: 'PENDING_DEVICE_CONFIRMATION', created: result.created, command: result.command };
  });
  app.get('/v1/devices/:deviceId/commands/:commandId', { preHandler: userAuth }, async req => {
    const { deviceId } = idParam.parse(req.params); const { commandId } = z.object({ commandId: safeId }).parse(req.params);
    await ownedDevice(req.userUid!, deviceId); const command = await options.store.command(deviceId, commandId);
    if (!command || command.ownerUid !== req.userUid) throw app.httpErrors.notFound('Command not found'); return { command };
  });
  app.post('/v1/me/tokens', { preHandler: userAuth }, async req => { const { token } = tokenBody.parse(req.body); await options.store.saveToken(req.userUid!, token); return { registered: true }; });

  app.post('/v1/device/telemetry', { preHandler: deviceAuth }, async (req, reply) => {
    const body = telemetry.parse(req.body); const device = await options.store.device(req.deviceId!);
    if (!device) throw app.httpErrors.unauthorized('Invalid device credential');
    const deviceKind = device.deviceKind ?? 'HARDWARE';
    const dataSource = deviceKind === 'VIRTUAL' ? 'SIMULATED' : 'HARDWARE';
    if (body.dataSource !== dataSource) throw app.httpErrors.forbidden('Telemetry source does not match trusted device classification');
    const { event, ...reading } = body;
    const saved = await options.store.addReading(device.id, body.readingId, reading, dataSource);
    if (event) {
      const isAlert = ['LOW_WATER','CRITICAL_LOW_WATER','HIGH_WATER','OVERFLOW_WARNING','SOURCE_TANK_EMPTY','PUMP_RUNTIME_EXCEEDED','SENSOR_FAILURE','DEVICE_DISCONNECTED','SAFETY_EVENT'].includes(event.category);
      await options.store.addDeviceEvent(device.id, event.id, { ...event, isAlert }, dataSource);
      if (dataSource === 'HARDWARE') await notify(options, device.ownerUid, device.id, event.id, event.category, event.message);
    }
    await options.store.saveStatus(device.id, reading, dataSource);
    if (!saved) return reply.code(200).send({ accepted: true, duplicate: true });
    return reply.code(202).send({ accepted: true, duplicate: false, dataSource });
  });
  app.get('/v1/device/commands/next', { preHandler: async req => {
    const token = req.headers['x-device-token']; const deviceId = req.headers['x-device-id'];
    if (typeof token !== 'string' || typeof deviceId !== 'string') throw app.httpErrors.unauthorized('Device ID and credential required');
    const device = await options.store.device(deviceId);
    if (!device || device.revokedAt || !equalHash(device.credentialHash, hash(token))) throw app.httpErrors.unauthorized('Invalid device credential'); req.deviceId = device.id;
  } }, async req => {
    const command = await options.store.nextCommand(req.deviceId!, Date.now());
    if (!command) return { command: null };
    return { command: { id: command.id, deviceId: command.deviceId, payload: command.payload, status: command.status, createdAt: command.createdAt, expiresAt: command.expiresAt } };
  });
  app.get('/v1/device/config', { preHandler: deviceAuth }, async req => {
    const device = await options.store.device(req.deviceId!);
    return { configuration: device?.configuration ?? { mode: 'AUTO', pumpOnPct: 25, pumpOffPct: 90, maxRuntimeSeconds: 2700, telemetryIntervalSeconds: 5, heartbeatIntervalSeconds: 15 } };
  });
  app.post('/v1/device/commands/:commandId/ack', { preHandler: deviceAuth }, async req => {
    const { commandId } = z.object({ commandId: safeId }).parse(req.params); const body = ackBody.parse(req.body);
    const command = await options.store.command(req.deviceId!, commandId);
    if (!command) throw app.httpErrors.notFound('Command not found');
    const updated = await options.store.ack(req.deviceId!, commandId, body.status, body.result);
    return { accepted: true, command: updated ? { id: updated.id, deviceId: updated.deviceId, status: updated.status, result: updated.result, updatedAt: updated.updatedAt } : null };
  });
  return app;
}

async function notify(options: Options, uid: string, deviceId: string, eventId: string, category: string, message: string) {
  const created = await options.store.addNotification(uid, eventId, { category, message, deviceId, dataSource: 'HARDWARE' });
  if (!created || !options.fcmEnabled) return;
  const tokens = await options.store.tokens(uid);
  for (const item of tokens) {
    try {
      if (options.sendFcm) await options.sendFcm(item.token, { eventId, deviceId, category, title: 'HyperFlow alert', body: message });
      else await getMessaging().send({ token: item.token, notification: { title: 'HyperFlow alert', body: message }, data: { eventId, deviceId, category, dataSource: 'HARDWARE' } });
    }
    catch (error) {
      const code = (error as { code?: string }).code;
      if (code === 'messaging/registration-token-not-registered' || code === 'messaging/invalid-registration-token') await options.store.deleteToken(uid, item.token);
      else throw error;
    }
  }
  await options.store.markNotificationDelivered(uid, eventId);
}
