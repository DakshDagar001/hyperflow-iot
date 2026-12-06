import { afterAll, beforeAll, beforeEach, describe, expect, it } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { initializeTestEnvironment, type RulesTestEnvironment } from '@firebase/rules-unit-testing';
import { collection, doc, getDoc, getDocs, query, serverTimestamp, setDoc, where } from 'firebase/firestore';

let env: RulesTestEnvironment;
beforeAll(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-hyperflow-rules',
    firestore: { rules: readFileSync(resolve(process.cwd(), '../firestore.rules'), 'utf8') }
  });
});
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async context => {
    const db = context.firestore();
    await setDoc(doc(db, 'devices/tank-a'), { ownerUid: 'alice', name: 'Tank A' });
    await setDoc(doc(db, 'devices/tank-a/readings/r1'), { dataSource: 'HARDWARE', levelPct: 42 });
    await setDoc(doc(db, 'devices/tank-a/commands/c1'), { status: 'QUEUED' });
    await setDoc(doc(db, 'devices/tank-a/private/credentials'), { credentialHash: 'test-only-hash' });
    await setDoc(doc(db, 'users/alice'), { displayName: 'Alice', schemaVersion: 1 });
  });
});
afterAll(async () => { await env.cleanup(); });

describe('Firestore ownership and trusted writes', () => {
  it('allows owners to read their own device and readings', async () => {
    const db = env.authenticatedContext('alice').firestore();
    expect((await getDoc(doc(db, 'devices/tank-a'))).exists()).toBe(true);
    expect((await getDoc(doc(db, 'devices/tank-a/readings/r1'))).exists()).toBe(true);
  });
  it('allows owner-constrained device queries and rejects queries for another owner', async () => {
    const ownerDb = env.authenticatedContext('alice').firestore();
    const owned = await getDocs(query(collection(ownerDb, 'devices'), where('ownerUid', '==', 'alice')));
    expect(owned.docs.map(d => d.id)).toEqual(['tank-a']);
    const otherDb = env.authenticatedContext('mallory').firestore();
    await expect(getDocs(query(collection(otherDb, 'devices'), where('ownerUid', '==', 'alice')))).rejects.toThrow();
  });
  it('denies cross-owner reads and denies unauthenticated reads', async () => {
    await expect(getDoc(doc(env.authenticatedContext('mallory').firestore(), 'devices/tank-a'))).rejects.toThrow();
    await expect(getDoc(doc(env.unauthenticatedContext().firestore(), 'devices/tank-a'))).rejects.toThrow();
    await expect(getDoc(doc(env.authenticatedContext('alice').firestore(), 'devices/tank-a/private/credentials'))).rejects.toThrow();
  });
  it('denies clients creating or changing trusted telemetry, status and commands', async () => {
    const db = env.authenticatedContext('alice').firestore();
    await expect(setDoc(doc(db, 'devices/tank-a/readings/fake'), { dataSource: 'HARDWARE', levelPct: 99 })).rejects.toThrow();
    await expect(setDoc(doc(db, 'devices/tank-a/status/latest'), { pumpStatus: 'ON' })).rejects.toThrow();
    await expect(setDoc(doc(db, 'devices/tank-a/commands/c2'), { status: 'COMPLETED' })).rejects.toThrow();
    await expect(setDoc(doc(db, 'devices/tank-a'), { ownerUid: 'mallory' })).rejects.toThrow();
  });
  it('allows own profile reads and denies other profile/token access', async () => {
    const db = env.authenticatedContext('alice').firestore();
    expect((await getDoc(doc(db, 'users/alice'))).exists()).toBe(true);
    await expect(getDoc(doc(db, 'users/bob'))).rejects.toThrow();
    await expect(setDoc(doc(db, 'users/alice/tokens/private'), { token: 'secret' })).rejects.toThrow();
  });
  it('validates profile writes and prevents changing immutable profile fields', async () => {
    const db = env.authenticatedContext('alice').firestore();
    await expect(setDoc(doc(db, 'users/alice'), {
      displayName: 'Alice', email: null, schemaVersion: 1, updatedAt: serverTimestamp()
    })).resolves.toBeUndefined();
    await expect(setDoc(doc(db, 'users/alice'), {
      displayName: 'x'.repeat(121), email: null, schemaVersion: 1, updatedAt: serverTimestamp()
    })).rejects.toThrow();
    await expect(setDoc(doc(db, 'users/alice'), {
      displayName: 'Alice', email: null, schemaVersion: 2, updatedAt: serverTimestamp()
    })).rejects.toThrow();
    await expect(setDoc(doc(db, 'users/alice/preferences/demo'), { demoMode: true })).rejects.toThrow();
  });
});
