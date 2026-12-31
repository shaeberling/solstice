<div align="center">

<img src="docs/logo.svg" width="128" alt="The Solstice logo: an orange ring, three quarters full, with a small sun at its end">

# Solstice

**Fasting, calories, weight and exercise in one app.**

[![Android](https://img.shields.io/badge/Android-9%2B-3DDC84?logo=android&logoColor=white)](#build)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

<table>
  <tr>
    <td width="20%"><img src="docs/screenshots/today.webp" alt="Today: calories left, the current fast, the weight trend and today's exercises"></td>
    <td width="20%"><img src="docs/screenshots/fast.webp" alt="Fasting: a ring with the time passed and the time left of 16 hours"></td>
    <td width="20%"><img src="docs/screenshots/food.webp" alt="Food: calories left, how the target is made up, and today's meals"></td>
    <td width="20%"><img src="docs/screenshots/weight.webp" alt="Weight: the measured weight against a dotted line to the goal"></td>
    <td width="20%"><img src="docs/screenshots/exercise.webp" alt="Exercise: push-ups and squats with daily goals and weekly charts"></td>
  </tr>
  <tr>
    <td align="center"><b>Today</b></td>
    <td align="center"><b>Fast</b></td>
    <td align="center"><b>Food</b></td>
    <td align="center"><b>Weight</b></td>
    <td align="center"><b>Exercise</b></td>
  </tr>
</table>

<sub>Screenshots show sample data.</sub>

</div>

## Features

- **Fasting:** 16, 18 or 20 hour goals. Start and end times can be corrected later.
- **Calories:** a daily target from your base load, the calories you burned and your weight goal.
- **Food:** log a meal with a photo, a description or a database search. Every item can be edited.
- **Weight:** set a target weight and date, and compare your weight with the plan.
- **Exercise:** daily goals for push-ups, squats or anything else you count, by week and month.
- **Biking:** rides are imported with their distance, and their active calories add to the daily target.

Weight, burned calories and bike rides come from [Health Connect](https://developer.android.com/health-and-fitness/health-connect),
so any scale, watch or ride tracker whose app syncs with it should work. It was built with Withings, Google Health and
Strava in mind.

Android only for now. The shared code compiles for iOS, but there is no iOS app yet.

## Keys

Both are optional and are entered in the app.

| Key | Used for |
| --- | --- |
| [OpenRouter](https://openrouter.ai/keys) | Recognizing food from photos and text. You pay OpenRouter for what you use. |
| [USDA FoodData Central](https://fdc.nal.usda.gov/api-key-signup) | Food search. Free. Without a key, search is limited to about 10 lookups an hour. |

## Privacy

No account is needed. Your data is stored on the phone, and in your Android backup if that is encrypted. Keys are stored encrypted and are left out of backups.

- Cloud sync is off until you sign in with Google. It then stores settings, goals (with the weight you started from),
  fasts, meals, exercises and manually entered weights in Firebase. Each account can only reach its own data, but
  whoever runs the Firebase project can read it. Health Connect data, photos and keys are not uploaded. "Delete cloud
  data" in Settings removes the copy.
- Meal photos and descriptions go to OpenRouter and the model you picked.
- Food names go to the USDA food database.
- Solstice only reads from Health Connect. It writes nothing to it.

## Build

You need JDK 17 or newer and the Android SDK.

```sh
./gradlew :app:assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

To try a debug build with sample data, without touching your own:

```sh
adb shell am start -S -n com.saschah.solstice/.MainActivity --ez demo true
```

### Cloud sync

Builds leave cloud sync out unless you add your own Firebase project:

1. Create a project with a Firestore database, and add an Android app with your package name and signing key's SHA-1.
2. Turn on Google under Authentication → Sign-in method.
3. Download `google-services.json` to `app/`. Git ignores it.
4. Run `firebase deploy --only firestore --project <your project>`.

Run the tests with `./gradlew :shared:testAndroidHostTest`. [AGENTS.md](AGENTS.md) describes how the code is organized.

Written in Kotlin with Compose Multiplatform.

## License

[Apache 2.0](LICENSE)

Solstice is not medical advice.
