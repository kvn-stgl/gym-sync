# vicoach interface (cardioscan mescan, as the app uses it)

vicoach shows the results of cardioscan body scans. Gym Sync reads the user's own mescan measurements from it. The interface is unofficial and undocumented: it can change or stop working without notice.

Implemented in `data/VicoachApi.kt`, `sync/VicoachSource.kt` and `sync/VicoachMapper.kt`.

Checked live on December 29, 2026 with one account: login, session, token, refresh, profile, measurement list and mescan result. All example values below are made up.

Legend: **[L]** seen live, **[D]** derived from the behaviour of the official app, never seen live, **[A]** assumption.

## Transport

- [L] Hosts: `https://vicoach.io` (login, token, refresh), `https://auth.vicoach.io` (only as a redirect target of the login), `https://api.vicoach.io` (profile, measurement list), `https://result-api.vicoach.io` (results).
- [L] `POST` with a JSON body for reading lists and results, `GET` for the rest. The data hosts need `Authorization: Bearer <token>`.
- [D] The official app always sends `client-type: vicoach-app` and `client-version`. [L] The result works without them; the other calls were only checked with them, so the app sends both.
- [L] Answers of the data hosts are wrapped: `{version, docs, environment, timestamp, error, errorDetails, payload, meta}`. `timestamp` is the time of the server, not of the measurement. `errorDetails` can be missing or `null`.
- [L] **HTTP 200 does not mean success.** An answer only counts if the status is 2xx, `error` is not `true` and `payload` is there (except for `/me`).
- Limits on the number of requests are not known. The app pauses half a second between requests and fetches a result only once, unless the user asks to load the measurements again. The automatic sync reads vicoach once a day, at another interval the user has set, or not at all; it asks for the list and only for the results that are new. After an error it tries again at the next run; a result that keeps failing is asked for once more at the next run, then daily.

## Login and session

1. [L] `POST https://vicoach.io/login-app` with `{"user": "<email>", "password": "<password>"}`.
2. [L] The server answers with redirects over `auth.vicoach.io` and back to `vicoach.io/cb-app`. They are followed with `GET`, with a cookie store and without sending the credentials again.
3. [L] The last answer carries the session in the headers `koasess` and `koasesssig`. If they are missing, the login failed, even with HTTP 200. [D] The same values can come as the cookies `koa:sess` and `koa:sess.sig`; the app falls back to them.
4. [L] `GET https://vicoach.io/me` with `Cookie: koa:sess=<koasess>; koa:sess.sig=<koasesssig>` returns the token as a bare JSON string. Without a valid session it returns `{}` with HTTP 200.
5. [L] `GET https://vicoach.io/refresh` with the same cookies returns `{"error": false, "payload": "<token>"}` and a new session. Without a valid session: HTTP 200 with `{"error": true, "errorDetails": ["NO_SESSION"]}`.

The token is a JWT, lasts three hours [L] and contains the email address, so it must never be logged. How long a session lasts is not known.

What the app makes of this:

- It follows redirects only during the login, at most ten, only over HTTPS and only to `vicoach.io` and `auth.vicoach.io`.
- It stores the session, encrypted, and replaces it as soon as a refresh returns a new one. Password and token are never stored.
- On HTTP 401 it refreshes once and repeats the request once.

## Calls used (read-only)

Besides login, `/me` and `/refresh`, the app uses only these three:

| Call | Purpose |
|---|---|
| `GET https://api.vicoach.io/user-info` | ID of the user, needed for the list |
| `POST https://api.vicoach.io/user/measurements` | list of measurements, newest first |
| `POST https://result-api.vicoach.io/measurement/mescan/result` | all values of one measurement |

### Profile

[L] The app takes only `payload._id` and ignores the rest, which holds personal data.

### Measurement list

```json
{
  "user_id": "user-1",
  "searchOptions": { "limit": 25, "skip": 0 },
  "measurementTypes": ["mescan"]
}
```

```json
{
  "error": false,
  "payload": [
    { "_id": "scan-2", "timestamp": 1750000000000, "type": 1 },
    { "_id": "scan-1", "timestamp": 1740000000000, "type": 1 }
  ],
  "meta": { "total": 2 }
}
```

`meta.total` is the number of all measurements [L]. Further pages come with a higher `skip` [D].

### Result of a measurement

```json
{ "_id": "scan-2", "locale": "de", "includeRecommendations": true }
```

`locale` sets the language of recommendations and rating texts. `de` is checked [L], `en` is not [A].

```json
{
  "error": false,
  "payload": {
    "measurementInfo": { "_id": "scan-2", "timestamp": 1750000000000 },
    "result": {
      "overview": {
        "userAtMeasurementTime": { "weight": 80.0 },
        "data": {
          "muscleProtein": 10.0, "water": 58.0, "passiveBodyTissue": 12.0,
          "essentialFat": 4.0, "fatReserve": 11.0, "excessiveFat": 5.0,
          "fatFreeMassValue": 80.0, "fatMassValue": 20.0, "unit": "%"
        }
      },
      "muscleDistribution": {
        "leftArm": {
          "data": { "total": 3.0, "totalPercentAbsolute": 8.0, "unit": "kg" },
          "rating": { "positionInRange": 2, "numberOfRanges": 4 }
        }
      },
      "water": { "data": { "total": 46.4, "intraCellularWater": 28.0, "extraCellularWater": 18.4, "unit": "kg" } }
    },
    "recommendations": [
      { "short": "Example title", "what": "Example text", "how": "Example text", "ranking": 1 }
    ]
  }
}
```

## Errors

| Answer | Meaning | What the app does | Status |
|---|---|---|---|
| HTTP 5xx | server problem | reports it, tries again later. For a single result: skips it and goes on, gives up after three in a row | [A] |
| HTTP 401, empty body | token missing, invalid or expired | refresh once, repeat once | [L] for missing and invalid |
| HTTP 200, `errorDetails: ["NO_SESSION"]` | session invalid | asks the user to log in again | [L] |
| HTTP 200, `{}` from `/me` | no session | asks the user to log in again | [L] |
| `WRONG_CREDENTIALS` in `errorDetails` | wrong email or password | shows it, never repeats on its own | [D] |
| HTTP 418 | client version too old | reports an error, the user stays logged in | [D] |
| HTTP 423 | access to mescan restricted | reports it, does not work around it, the user stays logged in | [D] |
| `paymentRequired`, `pendingPayment`, `mescanPayPerUse`, `mescanPaySubscription` in the payload | the result may be locked | `paymentRequired` or `pendingPayment`: skips the measurement and keeps what was written before. The other two may only name the tariff, so they count only if `result` is empty | [D] |
| redirect outside the login | wrong host or path | stops, does not follow | [L] |

A list that is incomplete (fewer entries than `meta.total`) or not understood is an error. Otherwise a measurement that is merely missing from the answer would look deleted.

## Fields

Paths are relative to `payload.result`. Every block has a `unit`; the app leaves out a value whose unit is not the expected one.

| Block | Fields in `data` | Unit |
|---|---|---|
| `overview` | `muscleProtein`, `water`, `passiveBodyTissue`, `essentialFat`, `fatReserve`, `excessiveFat` (together 100), `fatFreeMassValue`, `fatMassValue` (together 100) | % |
| `muscleMass` | `total` | kg |
| `muscleDistribution` | per `leftArm`, `rightArm`, `trunk`, `leftLeg`, `rightLeg`: `total`, `totalPercentAbsolute` | kg |
| `water` | `total`, `intraCellularWater`, `extraCellularWater`; its `rating` is about `total`, with limits in kg | kg |
| `waterBalance` | only its `rating` is used, whose limits are in %. `waterBalance` is `extraCellularWater` / `total` × 100, which the app calculates itself | kg |
| `fatMass` | `total`, made of `essentialFat`, `fatReserve`, `excessiveFat` (the same in percent of the body weight with the suffix `Percent`, not used) | kg |
| `visceralFat` | `visceralFat` | kg |
| `cellFitness` | `cellFitnessValue` | ° |
| `ecg` | `avgHeartRate` | bpm |
| `oxygen` | `spo2` | % |
| `hrvWorkoutReadiness` | `rmssd`, `baselineStandard.min`, `baselineStandard.max`, `baselineIndividual` with the same fields or null. The texts in `rating.ranges` are words | ms |
| `bioAge` | `bioAge` | empty |
| `trainingRanges` | `trainingRanges` with `regenerativeMin`, `regenerativeMax`, `basicExtensiveMax`, `basicIntensiveMax`, `developmentMax`, `peakMax`; `rangesNotRecommended` | empty |

- `overview.data` holds **percentages throughout**, also `fatMassValue` and `water`. Kilograms are in `muscleMass`, `fatMass` and `water`.
- `overview.data.water` is all body water, not the water in the muscles.
- `rating.positionInRange` counts from 1 to `rating.numberOfRanges`. In the checked measurements a higher position was always the one vicoach rates better, also for fat and heart rate. `rating.ranges` has one text per position with its limits, such as `<1,5 kg`, `3,5-2,4kg` or `2 kg`, with or without spaces and unit. The app stores the numbers, and only if it understands every one of them; some ratings have words instead. The limits can differ between measurements. `ratedValue` is only a field name and not used.
- `overview.userAtMeasurementTime.height` is in centimetres. The app calculates the BMI from it and does not keep the height.
- `muscleDistribution.*.data.totalPercentAbsolute` is the share of the **body weight**, not of the muscles. The app does not use it and calculates the share of all muscles from the kilograms.
- `measurementInfo.timestamp` is the time of the measurement in Unix milliseconds. There is no time zone.
- `recommendations[]` lies next to `result`, not in it. `recommendation` was always the same as `what`.

## Mapping to Health Connect

| Value | Path | Record |
|---|---|---|
| weight (kg) | `overview.userAtMeasurementTime.weight` | `WeightRecord` |
| body fat (%) | `overview.data.fatMassValue` | `BodyFatRecord` |
| body water (kg) | `water.data.total` | `BodyWaterMassRecord` |
| fat-free mass (kg) | `overview.data.fatFreeMassValue` × weight / 100 | `LeanBodyMassRecord` |
| heart rate variability (ms) | `hrvWorkoutReadiness.data.rmssd` | `HeartRateVariabilityRmssdRecord` |
| heart rate (bpm) | `ecg.data.avgHeartRate` | `HeartRateRecord` with one sample |
| oxygen saturation (%) | `oxygen.data.spo2` | `OxygenSaturationRecord` |

- Missing or implausible values are left out, never written as 0.
- Muscle mass is not fat-free mass, so it is not written as `LeanBodyMassRecord`. The heart rate is an average of an ECG, not a resting heart rate.
- Muscle mass, its distribution, fat mass and its parts, visceral fat, cell fitness, biological age, training ranges and recommendations have no matching record. They are only shown in the app.
- The app also leaves out what Health Connect refuses, such as a heart rate variability above 200 ms or a time in the future.
- [A] The app uses the time zone of the phone for the measurement, because vicoach names none.

## Open questions

| No. | Question |
|---|---|
| V1 | How long does a session last, and does the old one stay valid after a refresh? |
| V2 | What does the server answer for locked measurements or missing values? |
| V3 | Does paging with `skip` work as expected? More than one page was never seen. |
| V4 | Are the training ranges beats per minute? Likely, but the answer names no unit. |
| V5 | Does left and right mean the side of the measured person? Assumed. |
| V6 | Is `cellFitnessValue` the phase angle? Its unit is °, but that is not confirmed, so the app does not call it that. |
| V7 | What does `rangesNotRecommended` hold? It was always empty. |
| V8 | Does `locale: en` return English texts? |
| V9 | Do vicoach's terms of use allow this kind of access? Not checked. |
