# Pulse personal health monitor

Pulse has three parts: an Android app that reads Health Connect, stores observations on the phone, and syncs them later; an AWS Lambda API that stores synced observations in DynamoDB; and a Next.js dashboard.

## Data sources

The Android app reads heart-rate samples, sleep sessions, and step records already present in Health Connect. A phone by itself usually does not measure heart rate or sleep; those records need to be written by a wearable or another app. Steps also depend on a source that writes step records. Pulse does not infer or fabricate missing measurements.

The collector asks for Health Connect read and background-read access. Android may defer background jobs, so collection and sync are best-effort. Tapping **Collect now** reads the latest 30 days and saves new records in the local Room database. Records remain queued until sync succeeds. App data backup is disabled, and credentials are stored with Android encrypted preferences.

## Run the dashboard

Requirements: Node.js 20.9 or newer and npm.

```bash
npm install
cp .env.example apps/web/.env.local
# After deploying the API, set NEXT_PUBLIC_API_URL, COGNITO_REGION, and COGNITO_CLIENT_ID.
npm run dev
```

Open <http://localhost:3000>. The dashboard runs before the API is deployed, but it will have no readings to display. Production dashboard commands: `npm run build:web` and `npm run start:web`.

## Deploy the AWS backend

Install and configure the AWS CLI and AWS SAM CLI, then from the repository root:

```bash
npm install
npm run deploy:api
```

The stack creates a Cognito user pool and public app client, an API Gateway HTTP API with Cognito JWT authorization, a Lambda function, and an encrypted DynamoDB table with point-in-time recovery. Save `ApiUrl`, `UserPoolId`, `UserPoolClientId`, and `Region` from the stack outputs. Create and confirm your account in the Cognito console. Set the API URL, region, and client ID in the Android app and `apps/web/.env.local`. Set SAM's `DashboardOrigin` parameter to the deployed dashboard origin and redeploy to allow browser requests through CORS.

The API accepts `POST /sync/observations` and `GET /observations?limit=100`. Both require a Cognito access token. Records are scoped to the token subject, and device IDs make retries idempotent.

## Build the Android collector

Open `apps/android` in Android Studio, install Android SDK API 36, and let Gradle sync. Or build from a terminal:

```bash
cd apps/android
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install it on a device or emulator with Health Connect installed. Enter the API URL, AWS region, and Cognito app client ID, sign in, and grant Health Connect access. If publishing, complete the Health Connect developer declaration and store listing requirements for the requested health data types.

Periodic collection and sync use WorkManager and may run later than their six-hour schedule. Records already read stay on the phone when offline. Do not clear app data before pending records have synced.

## Project layout

- `apps/android`: Health Connect collector and local outbox
- `apps/api`: Lambda handler and AWS SAM infrastructure
- `apps/web`: Next.js dashboard
