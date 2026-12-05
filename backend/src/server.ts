import 'dotenv/config';
import { applicationDefault, cert, initializeApp, getApps } from 'firebase-admin/app';
import { readFile } from 'node:fs/promises';
import { FirestoreStore } from './store.js';
import { buildApp } from './app.js';

const nodeEnv = process.env.NODE_ENV ?? 'development';
if (!['development', 'test', 'production'].includes(nodeEnv)) {
  throw new Error('NODE_ENV must be development, test, or production');
}
const projectId = process.env.FIREBASE_PROJECT_ID;
if (!projectId) throw new Error('FIREBASE_PROJECT_ID is required');
if (!getApps().length) {
  const raw = process.env.FIREBASE_SERVICE_ACCOUNT_JSON;
  const credentialPath = process.env.FIREBASE_SERVICE_ACCOUNT_PATH;
  if (raw && credentialPath) {
    throw new Error('Set only one of FIREBASE_SERVICE_ACCOUNT_JSON or FIREBASE_SERVICE_ACCOUNT_PATH');
  }
  let credential;
  if (raw || credentialPath) {
    let serviceAccount: unknown;
    try {
      serviceAccount = raw ? JSON.parse(raw) : JSON.parse(await readFile(credentialPath!, 'utf8'));
    } catch {
      throw new Error('Firebase Admin credentials must be valid JSON');
    }
    if (!serviceAccount || typeof serviceAccount !== 'object' || !('project_id' in serviceAccount) || !('client_email' in serviceAccount) || !('private_key' in serviceAccount)) {
      throw new Error('Firebase Admin credentials are missing required service account fields');
    }
    if ((serviceAccount as { project_id: string }).project_id !== projectId) {
      throw new Error('Firebase Admin credentials do not match FIREBASE_PROJECT_ID');
    }
    credential = cert(serviceAccount as Parameters<typeof cert>[0]);
  } else {
    credential = applicationDefault();
  }
  initializeApp({ credential, projectId });
}
const app = buildApp({ store: new FirestoreStore(), fcmEnabled: process.env.FCM_ENABLED === 'true' });
const port = Number(process.env.PORT ?? 8080);
if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('PORT must be an integer between 1 and 65535');
await app.listen({ host: '0.0.0.0', port });
const expiryWorker = setInterval(() => { void new FirestoreStore().expire(Date.now()).catch(error => app.log.error({ err: error }, 'command expiry pass failed')); }, 60_000);
expiryWorker.unref();
const close = async () => { clearInterval(expiryWorker); await app.close(); process.exit(0); };
process.on('SIGTERM', close); process.on('SIGINT', close);
