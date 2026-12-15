# FitYatra

FitYatra is an Android personal trainer app. It builds a training plan for you, tells you what to lift each session, checks your form with the camera, and uses an AI coach to review your workouts, recovery and technique.

## Features

- **Onboarding**: goal, experience, training days, session length, equipment, injuries, units. A first plan is generated from your answers.
- **Plans**: generated splits (full body, upper/lower, push/pull/legs) built from movement patterns, or blank plans you build yourself. Edit sets, reps, weight, rest and order per day.
- **Workout logger**: starts the next day of your active plan, shows target sets × reps × weight from double progression, your last performance, RPE per set, a rest timer, and deload weeks.
- **Progress**: workouts, weekly streak, volume, estimated 1RM charts per exercise, trends, body weight.
- **Calendar**: completed, planned and deload days.
- **Form camera**: on-device pose tracking (ML Kit) with rep counting, live cues, a form score and fixes for squat, lunge, hinge, push-up, overhead press, curl and plank. Optional video saving (private app storage).
- **Posture check**: 10-second standing scan scoring shoulder tilt, hip tilt, forward head and lean, with a trend over time.
- **AI coach**: workout analysis, next-workout recommendations, recovery advice from daily check-ins, form reviews and free-form questions. Uses Claude through the Anthropic API with your own key, stored encrypted on the phone. The provider and model can be changed in Settings; an offline rule-based coach is used when no key is set.
- **Backup**: export/import all data as JSON through the system file picker (local storage, Google Drive, OneDrive…).

## Project structure

- `app/src/main/java/com/fityatra/app/data` – Room database (v3), DAOs, repository, backup
- `.../domain` – program generator, progression, schedule, stats, readiness (pure Kotlin)
- `.../pose` – pose maths, form analyser and CameraX/ML Kit bridge
- `.../ai` – AI provider interface, Anthropic provider, coach context, offline coach
- `.../ui` – Jetpack Compose screens
- `app/schemas` – exported Room schemas
- `app/src/test` – unit tests for the generator, progression, form analyser and coach

## Getting started

1. Open the project in Android Studio (JDK 17, Android SDK 35).
2. Run on a device with a camera (Android 8.0+).
3. Optional: add an Anthropic API key in Settings → AI coach.

Run tests with `./gradlew testDebugUnitTest`.

## iPhone app (ios/)

A native SwiftUI version of FitYatra for iOS 17+, with the same features as the Android app.

- `ios/FitYatraCore`: a Swift package with all the app logic (program generator, progression, coach prompts, form analysis, readiness score and plan adjustments). It mirrors the Kotlin code, uses Foundation only and has its own tests (`swift test`, also runs on Linux).
- `ios/FitYatra`: the SwiftUI app. Apple Health (HealthKit) replaces Health Connect, Apple Vision body pose replaces ML Kit, and the AI key is kept in the Keychain.
- Data is stored as one JSON file in the Android backup format, so backups move between Android and iPhone in both directions.
- Readiness: each morning after sleep, the score (1-10) is calculated on the phone from sleep, HRV, resting heart rate, breathing rate, blood oxygen, steps and exercise. When it calls for it, the AI coach (or the offline rules without a key) suggests a lighter day. Accepting changes only today's workout; the saved plan never changes. With no Health data the app shows a message and leaves the plan alone.

Build: there is no Xcode project in the repo; it is generated with [XcodeGen](https://github.com/yonaskolb/XcodeGen).

```sh
brew install xcodegen
cd ios && xcodegen generate && open FitYatra.xcodeproj
```

The `iOS` GitHub Actions workflow tests the core package, builds the app for the simulator, launches it and uploads `FitYatra-simulator.zip`. Installing on a real iPhone or TestFlight needs an Apple Developer account: set your team in Xcode (Signing & Capabilities) and keep the HealthKit capability.

## Adding another AI provider

Implement `ai/AiProvider` and add it to `AiProviders.all`. It then appears in Settings with its own model list and key.

## License

MIT
