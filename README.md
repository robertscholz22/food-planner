# Food Planner

A week planner for meals and the shopping that goes with them, for two phones (Android and iOS).

- **Week:** breakfast, lunch and dinner for every day: one or more dishes (each of you can eat something else), leftovers, or eating out.
- **Leftovers:** cook 4, eat 2, and the other 2 are offered for later meals.
- **Shopping times:** for example Tuesday after lunch and Friday after dinner, with exceptions for a single week.
- **Next shopping:** once every meal until the following shopping is settled, one tap makes the list. Enter what is in stock, tick off what is bought, add extras.
- **Sync:** both phones share one plan through your own Firebase project and work offline.
- **MyHealth:** recipes and ingredients can be exchanged with the MyHealth app's family library.

Product data comes from [Open Food Facts](https://openfoodfacts.org) (Open Database License).

## Sync setup

1. In MyHealth, create the family library or open the existing one, and copy its connection code.
2. In Food Planner on each phone: More › Family sync, paste the code, enter a name, connect.
3. Once: tap *Copy rules* there, and publish the text in the Firebase console under Firestore Database › Rules.
   It contains MyHealth's rules too. Publishing MyHealth's own text again later switches this app's sync off.

## Code

Kotlin Multiplatform with Compose: `shared` holds the rules (`domain`), storage and sync (`data`) and all screens (`ui`);
`app` is the Android shell, `iosApp` the iOS one (XcodeGen project, built on GitHub's Mac runners).

    ./gradlew :app:testDebugUnitTest      # unit tests
    tools/firebase.sh test                # sync and security rules, two phones, on the Firebase emulator
    tools/emu.sh up 1                     # Android emulator; tools/ui.py drives the app on it
    ./gradlew :app:assembleRelease        # APK for the phones
    tools/ios.sh main [release]           # iOS simulator tests [or release build / TestFlight]

TestFlight needs the app record in App Store Connect and the repository secrets `ASC_KEY_ID`, `ASC_ISSUER_ID`,
`ASC_KEY_P8` and `APPLE_TEAM_ID`.
