# Solstice

Health tracker: fasting, calories, weight plan, food by photo, exercises. Compose Multiplatform; Android first.

| Where | What |
| --- | --- |
| `shared/src/commonMain/.../model` | pure logic: energy budget, weight plan and trend, fasting, exercise pace. Tested in `commonTest` |
| `.../net` | `Firebase.kt` (sign-in and Firestore over REST), OpenRouter (photo or text to foods) and USDA FoodData Central (search, and grounding the AI's numbers) |
| `.../data` | Room database, `Store` (all state and actions), `CloudSync.kt`, `Demo.kt` (sample data) |
| `.../ui` | screens; `Glass.kt`, `Backdrop.kt`, `Charts.kt`, `Controls.kt` are the design system |
| `Platform.kt` | everything a host must provide. Android is complete; `iosMain` lists what is still missing |
| `app/` | the Android host |

```sh
./gradlew :shared:testAndroidHostTest :app:assembleDebug
./gradlew :shared:compileKotlinIosSimulatorArm64     # keep iOS compiling
firebase emulators:exec --only auth,firestore --project demo-solstice "./gradlew :shared:testAndroidHostTest --rerun"   # also tests sign-in and the rules
adb shell am start -S -n com.saschah.solstice/.MainActivity --ez demo true --ei tab 3   # sample data in memory, debug builds
```

## Worth knowing

- **Weight and calories come through Health Connect**, not vendor APIs. Withings and Google Health each need their
  Health Connect sync turned on. Once Withings has written a weight, weights from other apps are ignored (they are copies).
- **Active calories**: active-calories records, or total calories minus resting burn for the time covered, whichever single
  source is highest. Android's own step counter writes active calories too (`com.android.healthconnect.phone...`) and misses
  most of what a watch sees, so active records must not simply win. Google Health writes only totals, one record a minute.
  Health Connect's own total aggregate is avoided: it pads gaps with a guess.
- **Bike rides** (`model/Rides.kt`) live in their own table, not in `SetLog`, so they never reach the cloud. Overlapping
  rides from two apps count once. Google Health's distance for a ride comes from steps, so anything under 4 km/h is dropped. `ActiveRow` leaves ride time out and `Ride.kcal` stands for it: always write both together.
- **USDA**: use POST. The same search as a GET is randomly refused with 400. `DEMO_KEY` allows about 10 requests an hour.
- **Cloud sync** compares rows with `CloudItem`, the last state both sides agreed on, so nothing else has to track
  changes. A new synced field needs a default value,
  and every change to what is stored needs a higher `CloudSync.FORMAT`: older apps then stop syncing instead of losing it. Never sync Health Connect data, photos or keys. Rules are in
  `firebase/`; deploy them with `--project`. `google-services.json` stays out of git: the repo is public.
- Don't use `buildConfigField`: it adds a Java compile step, which fails with JDK 26.
- **Glass**: cards are a cheap lit fill, since they only sit on the soft backdrop. Real refraction (`floatingGlass`) is for
  the tab bar and sheets only.
- **The emulator with `-gpu host -no-window` froze** on this Mac; `-gpu swiftshader_indirect` works but renders slowly,
  so judge smoothness on a phone.
- Changing an entity in `Db.kt` needs a version bump and a migration: the phone holds real data.
- **UI text** is short and plain, like a system settings screen: say what the thing is or what to do. No rhetorical
  questions as titles, no metaphors, no reassurance, no explaining the design. "Weight goal / Set a target weight and
  date", not "Where to? / A straight line from today to this point becomes your plan."
- `--ez setup true` (debug) opens setup with an empty in-memory database, leaving the real one alone.
