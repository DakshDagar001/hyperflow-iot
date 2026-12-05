# HyperFlow real-time hardware data flow

```text
HC-SR04 + two floats -> ESP8266 safety loop -> HTTPS (validated CA + NTP)
                                         -> Render device API
                                         -> Firestore readings + status/latest
Android Firebase Auth -------------------^  owner-scoped Firestore listeners
Android command -> Render queue -> ESP poll/validate/safety -> relay output
                                             -> device ACK + next telemetry
```

The ESP8266 runs pump automation locally using hysteresis and does not require Firebase, Render, Wi-Fi, or Android for its control loop. The initial telemetry target is every 5 seconds; accepted hardware telemetry updates `lastSeenAt` and Firestore `devices/{id}/status/latest`. Android owner listeners read the hardware source directly from Firestore. A device is shown online for up to 20 seconds since the last accepted heartbeat-bearing telemetry; older values remain last-known values and are marked offline/stale. Backend reachability and device connectivity are separate states.

Each telemetry document uses a reading ID derived from device ID, a per-boot ID, and sequence number. The backend requires a registered credential and de-duplicates readings. If the sensor is faulty, firmware sends a fault status without inventing a level percentage or distance. Tank volume is included only when a capacity was supplied; no current, power, energy, or flow readings exist in this hardware configuration.

The app creates an expiring, idempotent command with Firebase user authentication and ownership checks. The device polls, checks expiry and local safety, acknowledges, applies only safe state changes, and publishes its relay output in telemetry. Acceptance, device acknowledgement, command completion, and relay output are separate facts. A completed start means the device reports its relay output activated; it does not prove the motor draws current or water flows.

If cloud service fails, automatic control and protective interlocks continue locally. Remote commands wait/expire and are not represented as completed. Firestore security rules allow an owner to read their device records and subcollections; only the Admin SDK backend writes them.
