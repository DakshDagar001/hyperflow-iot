# HyperFlow Render API

Node 20+, TypeScript, Fastify 5, Firebase Admin and Firestore. The service binds to `0.0.0.0:$PORT`; it stores no state on disk. Firestore is the only cloud database. See [`docs/PHASE_2_CLOUD_ARCHITECTURE.md`](../docs/PHASE_2_CLOUD_ARCHITECTURE.md) for schema, full API contract and the versioned ESP8266 protocol.

## Local setup

```powershell
Copy-Item .env.example .env
npm ci
npm run dev
```

Set `FIREBASE_PROJECT_ID`. For local runs, use Application Default Credentials (`gcloud auth application-default login`) or set exactly one of `FIREBASE_SERVICE_ACCOUNT_JSON` or `FIREBASE_SERVICE_ACCOUNT_PATH`. Never check in `.env`, service-account JSON, device credentials, or production secrets. Android's `google-services.json` is public client configuration; Admin credentials are server-only.

## Commands

```powershell
npm run typecheck
npm test
npm run build
npm start
```

From the repository root, run the Firestore rules suite against the local emulator:

```powershell
firebase emulators:exec --only firestore --project demo-hyperflow "npm --prefix backend run test:rules"
```

Health checks are `/health/live` and `/health/ready`. For Render, `render.yaml` defines the free web service, backend root directory, build/start commands, health path, and Secret File path. Upload `firebase-admin.json` in the Render dashboard as a Secret File; the code reads it from `/etc/secrets/firebase-admin.json`. See [`docs/RENDER_ENVIRONMENT_VARIABLES.md`](../docs/RENDER_ENVIRONMENT_VARIABLES.md).

## Firebase project setup

The Android app is registered as `com.hyper.flow` in `hyperflow-water-2026` and uses the real SDK config in `app/google-services.json`. Enable **Email/Password** under Firebase Console → Authentication → Sign-in method (or initialize/deploy the Auth provider config with Firebase CLI). Create the default Standard Firestore database in the chosen region, then deploy rules/indexes from the repository root:

```powershell
firebase use hyperflow-water-2026
firebase deploy --only firestore:rules,firestore:indexes
```

The backend expects Admin SDK credentials through ADC, `FIREBASE_SERVICE_ACCOUNT_JSON`, or `FIREBASE_SERVICE_ACCOUNT_PATH`. It does not expose public device enrollment. A trusted operator must provision `devices/{deviceId}` with `ownerUid`, `name`, and `credentialHash = SHA-256(device token)`. Give the raw high-entropy token to the device over a secure provisioning path only. Do not use a user's Firebase token as device credentials.

For Android-to-API FCM registration, set `backendBaseUrl` in Gradle properties or pass `-PbackendBaseUrl=https://your-service.onrender.com`. Cloud account operations and Firestore device listeners use the Firebase Android SDK; they do not upload Room history or simulator records.

## Environment

| Name | Required | Purpose |
| --- | --- | --- |
| `NODE_ENV` | no | Runtime mode |
| `PORT` | Render | HTTP bind port |
| `FIREBASE_PROJECT_ID` | yes | Admin SDK project |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | optional, mutually exclusive with PATH | Admin credential JSON string; secret only |
| `FIREBASE_SERVICE_ACCOUNT_PATH` | optional, mutually exclusive with JSON | Path to Admin credential JSON, e.g. Render Secret File `/etc/secrets/firebase-admin.json` |
| `FCM_ENABLED` | no | Enable server-side FCM sends after notification record creation |

FCM service account needs appropriate Firebase messaging permissions. No paid plan or add-on is required by this source setup; check Firebase/Google Cloud quotas and pricing before production use. Do not enable billing as part of this setup.

## Security and limits

User API endpoints verify Firebase ID tokens and check device ownership. Device endpoints use separate credentials. Device credential hashes and FCM registration tokens are never returned from user device endpoints; Firestore rules keep token data server-only. API request schemas are bounded, Fastify request IDs/logging and rate limits are enabled. Simulator telemetry is rejected. Commands are queued/idempotent and never reported as executed on HTTP acceptance.

Automated API tests use a fake Store to exercise Fastify route validation and authentication paths. Firestore emulator rules tests require the Firebase Emulator Suite/Java. Production credential setup, rules deployment, FCM live delivery and ESP8266 integration are not claimed complete. A Free Render service is connected to the GitHub repository; its first deploy was canceled, and no production connectivity is claimed.
