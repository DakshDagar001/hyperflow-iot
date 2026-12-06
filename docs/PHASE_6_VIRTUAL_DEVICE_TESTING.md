# Phase 6 virtual-device testing

## Local setup

1. Install Python 3 and create the repo venv:

   ```powershell
   py -3 -m venv .venv
   .\.venv\Scripts\Activate.ps1
   py -3 -m pip install -r tools\virtual_esp8266\requirements.txt
   ```

2. In Firebase Console → Authentication → Users, copy the UID of the account signed into the Android app.
3. From `backend/`, build the backend and provision one separate virtual identity:

   ```powershell
   npm ci
   npm run build
   npm run virtual:device -- provision --uid <Firebase-auth-uid>
   ```

   The Admin credential remains at `%USERPROFILE%\.hyperflow-secrets\firebase-admin.json`; the simulator token is written to `%USERPROFILE%\.hyperflow-secrets\virtual-device.json`. The local provisioning command verifies the Admin project's project ID and writes only `VIRTUAL` / `SIMULATED` classification. It does not expose public enrollment.

4. From the repo root, run the simulator in the foreground:

   ```powershell
   .\.venv\Scripts\python.exe tools\virtual_esp8266\simulator.py start
   ```

   Use `exit` or Ctrl+C to stop. The session stops after 10 minutes by default.

5. Debug phone APK (replace/update an existing install):

   ```powershell
   $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
   .\gradlew.bat assembleDebug
   adb devices -l
   adb install -r app\build\outputs\apk\debug\app-debug.apk
   adb shell monkey -p com.hyper.flow 1
   adb logcat -d -t 2000 | Select-String 'FATAL EXCEPTION|FirebaseAuth|Firestore|PERMISSION_DENIED|API key'
   ```

## API and data path

The simulator uses the exact firmware device API and headers described in [VIRTUAL_DEVICE_PROTOCOL.md](VIRTUAL_DEVICE_PROTOCOL.md). It has no Admin SDK dependency. Render classifies and validates the trusted source before writing Firestore. Device readings and events are scoped to the provisioned virtual ID. Virtual alerts do not create hardware notifications or FCM. Debug builds label them `Virtual Device — Simulated Hardware`; release builds filter `deviceKind == VIRTUAL` before presenting the device.

## Interactive scenarios

Use `tools/virtual_esp8266/README.md` for all console operations. Recommended checks:

- Normal: observe initial level/distance/volume, `fill`, verify Android dashboard updates.
- Drain and AUTO: `set-mode-auto`, `set-level 24`, `fill`; inspect relay output only.
- Overflow/source-low/sensor fault: activate the virtual state and use Android Pump → Simulate ON request. The virtual controller should reject with a reason and remain relay OFF.
- OFF and modes: issue OFF, AUTO, and MANUAL from Android; verify command status and subsequent telemetry.
- Disconnect: enter `disconnect`, wait beyond 20 seconds, verify offline/stale with last-known readings. Reconnect and check same device ID returns online.
- Expiry: stop the simulator, let a queued command expire, then restart and confirm the API returns no executable expired command.

## Observed integration record

Populate this section with measurements from the actual Android phone, Render deployment, and Firebase listener after each live run. Do not substitute localhost or mocked test results.

- Phase 5 deployment commit: `5f54d68` (auto-deploy succeeded on the existing Render service).
- Phase 6 backend deployment commit: pending.
- Phone model / ADB state: Redmi 8 detected over ADB; debug APK installation and launch succeeded.
- Signed-in Firebase account in the app: the installed app's cached Firebase UID matches the project's existing Auth user UID; email and tokens were not logged.
- Virtual device visible in app: pending.
- Measured Firestore-to-Android telemetry delay: pending live measurement.
- Android-to-Render-to-simulator command results: pending.
- Live scenarios: pending.

Local automated checks currently cover 9 Python unit tests and 14 backend API tests. These are not claims of successful live cloud/device integration. Physical discovery, SoftAP provisioning, USB serial provisioning, actual sensors/relay/pump, and electrical safety remain unverified in this hardware-free phase.
