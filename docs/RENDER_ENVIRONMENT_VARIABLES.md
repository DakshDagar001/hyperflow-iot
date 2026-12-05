# HyperFlow backend environment

The Render service runs only `backend/`. Configure the service root as `backend`, with build command `npm ci && npm run build`, start command `npm start`, and health check `/health/ready`. The service listens on `0.0.0.0` and uses the `PORT` value supplied by Render (local default `8080`).

## Variables read by the backend

| Variable | Required? | Example or format | Purpose | Secret? | Where to configure |
| --- | --- | --- | --- | --- | --- |
| `FIREBASE_PROJECT_ID` | Yes | `hyperflow-water-2026` | Firebase Admin project ID; must match the credential project. | No | Render Environment; local `backend/.env` |
| `FIREBASE_SERVICE_ACCOUNT_PATH` | Optional* | `/etc/secrets/firebase-admin.json` | Reads Admin SDK service-account JSON from a file, recommended for Render Secret Files. | Path is not secret; file contents are | Render Environment plus Environment → Secret Files; local `backend/.env` |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Optional* | A single-line JSON object with `project_id`, `client_email`, and `private_key` | Alternative Admin SDK service-account credential source. | Yes | Render secret environment variable; local shell or ignored `backend/.env` |
| `FCM_ENABLED` | Optional | `true` or `false` (default `false`) | Enables backend FCM delivery for newly created notifications. | No | Render Environment; local `backend/.env` |
| `NODE_ENV` | Optional | `development`, `test`, or `production` (default `development`) | Runtime mode; unsupported values fail startup. | No | Render Environment; local `backend/.env` |
| `PORT` | Optional locally; supplied by Render | Integer from `1` through `65535`; local default `8080` | HTTP listener port. | No | Set locally if needed. On Render, leave it to the platform. |

\* Provide exactly one service-account credential source, or provide neither and use Application Default Credentials where the runtime has them. The server rejects both credential variables being set together and checks that a provided service account belongs to `FIREBASE_PROJECT_ID`. It never logs credential contents. Admin credentials must stay server-side and must not be copied into Android assets or Git.

## Render Secret File

Render supports plaintext Secret Files at runtime under `/etc/secrets/<filename>`. The Blueprint sets the non-secret path `FIREBASE_SERVICE_ACCOUNT_PATH=/etc/secrets/firebase-admin.json`. Upload the service-account JSON in the Render service's **Environment → Secret Files** with the filename `firebase-admin.json`. Secret Files are not represented as secret contents in `render.yaml`; upload them in the dashboard. Saving environment variables with **Save only** avoids triggering a deploy, and the values take effect on the next deploy.

Create a Firebase Admin key only for the server-side service account and keep the JSON outside Git. The Render Secret File must be named `firebase-admin.json` to match the configured path. Readiness will not pass until a valid credential and Firestore database are available in the running service.

## Firebase production resources

The project `hyperflow-water-2026` has a Standard Firestore Native default database in `asia-southeast1` (Singapore). The production Firestore rules and required composite index are deployed. Email/Password sign-in is enabled; passwordless email-link sign-in is off. The Render identity `hyperflow-render-backend@hyperflow-water-2026.iam.gserviceaccount.com` has only the project role `roles/datastore.user`. The corresponding JSON key is stored locally outside the repository at `%USERPROFILE%\.hyperflow-secrets\firebase-admin.json` and as the Render Secret File below.

## Automatically supplied by Render

Render supplies `PORT` to web services and also sets platform metadata variables such as `RENDER`, `RENDER_SERVICE_ID`, `RENDER_SERVICE_NAME`, and `RENDER_EXTERNAL_URL`. This backend reads only `PORT`; the other metadata variables are not used by the current code. No backend public URL, CORS, custom device secret, or other notification variable is currently read by the production source.

## Current setup checklist

| Variable / file | Status | Remaining action |
| --- | --- | --- |
| `NODE_ENV=production` | Saved in the Render service environment | Applies on a future deploy. |
| `FIREBASE_PROJECT_ID=hyperflow-water-2026` | Saved in the Render service environment | Applies on a future deploy. |
| `FCM_ENABLED=false` | Declared in `render.yaml`; not entered in the Render dashboard | Optional and defaults to false; FCM remains disabled. |
| `FIREBASE_SERVICE_ACCOUNT_PATH=/etc/secrets/firebase-admin.json` | Saved in the Render service environment | Matches the Secret File name below. |
| `firebase-admin.json` | Saved in Render Secret Files using **Save only** | Applies on the next deploy; do not print or commit its contents. |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Not configured | Use only if not using the Secret File path. |
| `PORT` | Render managed | No action. |

The Render dashboard has a Free Node web service named `hyperflow-backend` linked to `DakshDagar001/hyperflow-iot`, branch `main`, in Singapore. Settings confirm root `backend/`, build command `npm ci && npm run build`, and start command `npm start`. The Blueprint declares health check `/health/ready`, but the dashboard health-check field is blank. The first dashboard deployment was canceled; the latest deployment for commit `97b9ae7` failed during startup before the Secret File was added. The Secret File was subsequently saved with **Save only**, so it will not be available to the service until a future deploy. No successful Render deployment or production connectivity through Render is claimed. The local credential was verified against the production Firestore database using a read-only request.
