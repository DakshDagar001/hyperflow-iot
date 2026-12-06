import { createRequire } from 'node:module';
import { randomBytes, randomUUID } from 'node:crypto';
import { chmod, mkdir, readFile, rm, writeFile } from 'node:fs/promises';
import { homedir } from 'node:os';
import path from 'node:path';
import readline from 'node:readline/promises';
import { stdin as input, stdout as output } from 'node:process';
import { hash } from '../dist/store.js';

const require = createRequire(import.meta.url);
const { applicationDefault, cert, initializeApp } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');
const { FieldValue, getFirestore } = require('firebase-admin/firestore');
const EXPECTED_PROJECT = 'hyperflow-water-2026';
const secretsDir = path.join(homedir(), '.hyperflow-secrets');
const servicePath = process.env.FIREBASE_ADMIN_KEY_PATH || path.join(secretsDir, 'firebase-admin.json');
const configPath = path.join(secretsDir, 'virtual-device.json');

function fail(message) { console.error(message); process.exitCode = 1; }

async function initAdmin() {
  let credential;
  let projectId = EXPECTED_PROJECT;
  try {
    const raw = JSON.parse(await readFile(servicePath, 'utf8'));
    projectId = raw.project_id;
    if (projectId !== EXPECTED_PROJECT) throw new Error('Firebase Admin credential is for an unexpected project');
    credential = cert(raw);
  } catch (error) {
    if (error?.code === 'ENOENT' && process.env.GOOGLE_APPLICATION_CREDENTIALS) credential = applicationDefault();
    else throw error;
  }
  const app = initializeApp({ credential: credential ?? applicationDefault(), projectId });
  return { auth: getAuth(app), db: getFirestore(app) };
}

async function protectFile(file) {
  if (process.platform === 'win32') {
    const { execFileSync } = await import('node:child_process');
    const identity = `${process.env.USERDOMAIN}\\${process.env.USERNAME}`;
    execFileSync('icacls.exe', [file, '/inheritance:r', '/grant:r', `${identity}:(F)`, 'SYSTEM:(F)'], { stdio: 'ignore' });
  } else await chmod(file, 0o600);
}

async function provision(identity, useUid) {
  await mkdir(secretsDir, { recursive: true });
  try { await readFile(configPath); throw new Error('A local virtual-device config already exists. Use cleanup before provisioning another.'); }
  catch (error) { if (error?.code !== 'ENOENT') throw error; }
  const { auth, db } = await initAdmin();
  const user = useUid ? { uid: identity } : await auth.getUserByEmail(identity);
  const deviceId = `HF-VIRTUAL-TEST-${randomUUID().slice(0, 8).toUpperCase()}`;
  const token = randomBytes(32).toString('base64url');
  const config = { backendUrl: 'https://hyperflow-backend-rsox.onrender.com', deviceId, deviceToken: token, firmwareVersion: 'virtual-esp8266/1.0.0', telemetryIntervalSeconds: 5, heartbeatIntervalSeconds: 15, maxSessionSeconds: 600, tank: { emptyDistanceCm: 200, fullDistanceCm: 20, diameterCm: 60 } };
  await writeFile(configPath, `${JSON.stringify(config, null, 2)}\n`, { flag: 'wx' });
  await protectFile(configPath);
  const ref = db.doc(`devices/${deviceId}`);
  try {
    await db.runTransaction(async tx => {
      if ((await tx.get(ref)).exists) throw new Error('Generated virtual device ID already exists; retry provisioning');
      tx.create(ref, { ownerUid: user.uid, name: 'Virtual Test Device', deviceKind: 'VIRTUAL', dataSource: 'SIMULATED', registeredAt: FieldValue.serverTimestamp(), lastSeenAt: null, revokedAt: null, status: null, firmwareVersion: config.firmwareVersion, protocolVersion: 1, configuration: { mode: 'AUTO', pumpOnPct: 25, pumpOffPct: 90, maxRuntimeSeconds: 2700, telemetryIntervalSeconds: 5, heartbeatIntervalSeconds: 15 }, virtualProvisionedAt: FieldValue.serverTimestamp() });
      tx.create(ref.collection('private').doc('credentials'), { credentialHash: hash(token), createdAt: FieldValue.serverTimestamp() });
    });
  } catch (error) {
    await rm(configPath, { force: true });
    throw error;
  }
  console.log(`Provisioned one virtual device for the authenticated Firebase account. Device ID: ${deviceId}`);
  console.log(`Protected simulator config: ${configPath}`);
  console.log('The device is classified by trusted Admin provisioning as VIRTUAL / SIMULATED. No credential was printed.');
}

async function cleanup(deviceId) {
  if (!/^[A-Za-z0-9_-]{1,100}$/.test(deviceId)) throw new Error('Invalid device ID');
  const { db } = await initAdmin();
  const ref = db.doc(`devices/${deviceId}`);
  const snap = await ref.get();
  if (!snap.exists || snap.get('deviceKind') !== 'VIRTUAL' || snap.get('dataSource') !== 'SIMULATED') throw new Error('Refusing cleanup: the exact target is not an Admin-classified virtual device');
  const rl = readline.createInterface({ input, output });
  try {
    const answer = await rl.question(`Permanently delete this virtual device and its test subcollections? Type DELETE ${deviceId}: `);
    if (answer !== `DELETE ${deviceId}`) { console.log('Cleanup cancelled.'); return; }
  } finally { rl.close(); }
  await db.recursiveDelete(ref);
  try {
    const config = JSON.parse(await readFile(configPath, 'utf8'));
    if (config.deviceId === deviceId) await rm(configPath, { force: true });
  } catch (error) { if (error?.code !== 'ENOENT') throw error; }
  console.log(`Deleted only virtual device ${deviceId}, its subcollections, and its matching local config.`);
}

const [action, ...args] = process.argv.slice(2);
try {
  if (action === 'provision' && args[0] === '--email' && args[1]) await provision(args[1], false);
  else if (action === 'provision' && args[0] === '--uid' && args[1]) await provision(args[1], true);
  else if (action === 'cleanup' && args[0]) await cleanup(args[0]);
  else { console.log('Usage: node scripts/virtual-device.mjs provision --uid <Firebase-auth-uid> | provision --email <email with Auth Admin permission> | cleanup <device-id>'); process.exitCode = 2; }
} catch (error) { fail(error?.message || 'Virtual device operation failed'); }
