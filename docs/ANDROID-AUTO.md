# Waypoint in the car (Android Auto)

**Try the normal app first.** Google's page on [testing apps for cars](https://developer.android.com/training/cars/testing) says apps like Waypoint must be **installed by Google Play** to run in a real car, and that the "Unknown sources" switch does not cover them. Still, on 2026-12-23 the owner found Waypoint in the car's app list on an aftermarket screen (ZLink5), before any Google Play edition existed. So:

1. Phone → Android Auto settings → tap **Version**, then the version information 10 times → OK. Menu at the top right → **Developer settings** → **Unknown sources** on.
2. Open Waypoint once on the phone and allow location.
3. Connect to the car. If Waypoint is in the app list, opens and guides you, you are done: nothing to pay, and the app keeps updating itself. Google may close this door at any time.

## Waypoint instead of Google Maps in the split layout
Android Auto has no setting for it. The map part shows the navigation app that was [opened last in the car](https://developer.android.com/training/cars/apps/navigation):

1. End any trip in Google Maps.
2. Open Waypoint from the car's app list and start a trip.
3. Do not open Google Maps in the car afterwards, or it takes the place back.

If Google Maps still returns after connecting again, some people switched the Google Maps app off on the phone (Settings → Apps → Google Maps → Disable; it can be switched on again the same way). Not tried with Waypoint.

## If the car hides it: Google Play
The other way in is a **private test track** on Google Play ("internal testing"). Nobody else sees the app, and Google does not review it for cars on that track ([Distribute to cars](https://developer.android.com/training/cars/distribute)). It needs a developer account: US$25, once. The rest of this page is that way.

Names of buttons in the Play Console change now and then; the order below follows Google's help pages as of 2026-12-23. None of it has been tried with Waypoint yet.

## Before you pay: look at it on a PC, free
Google's Desktop Head Unit is a car screen in a window. It shows the turn cards and lists as Android Auto draws them.

1. On the phone: Android Auto settings → About → tap **Version**, then tap the version information 10 times → OK. In the menu at the top right choose **Developer settings** and turn on **Unknown sources**; then in the same menu **Start head unit server**.
2. On the PC: Android Studio → SDK Manager → SDK Tools → **Android Auto Desktop Head Unit Emulator**.
3. Connect the phone by USB with USB debugging on, unlock it, and run `adb forward tcp:5277 tcp:5277`, then `desktop-head-unit.exe` in `<sdk>\extras\google\auto`.

If Waypoint is missing there too, the installed release is being refused like in a car; a debug build from Android Studio accepts any host.

## 1. Developer account
1. Go to <https://play.google.com/console/signup> with the Google account you want to own the app, and choose the **personal** account type.
2. Pay the US$25. Google may ask for a government ID and a credit card in your legal name (no prepaid cards), and to confirm that you have an Android phone, with the Play Console app. Checking can take a few days.
3. The rule about 12 testers for 14 days is for publishing to everyone. You do not need that.

## 2. The app in the Play Console
1. Download **`waypoint-play.aab`** from the newest [release](https://github.com/jeelnadaa/waypoint/releases/latest). This is the Google Play edition: the same app without its own updater. Do not upload `app-release.apk`: it updates itself from GitHub, and would no longer count as installed by Google Play.
2. Play Console → **Create app**: name Waypoint, language, App, Free, accept the declarations.
3. **Test and release → Testing → Internal testing**:
   - *Testers* tab: create an email list with the Google account that is on your phone, tick it, save.
   - *Create new release*: accept Google's signing key, upload `waypoint-play.aab`, Next, save and roll out to internal testing.
4. If the Console asks about foreground services: Waypoint uses *location* (guidance with the screen off) and *data sync* (map downloads you start).
5. Copy the link under *Testers → How testers join your test*.

Android Auto needs no switch in the Console: Google Play sees the car support in the file.

## 3. On the phone
1. In Waypoint: Saved places → save them to a file. Note your TomTom key if you use one.
2. **Uninstall Waypoint.** Google signs its edition with another key, so Android refuses to put one over the other. Downloaded maps go too.
3. Open the link from step 2.5 on the phone, accept, and install from Google Play. It can take a few hours until the link works the first time.
4. Open Waypoint once and **allow location**; the car cannot ask. Bring back the saved places, and download India again on Wi-Fi.

## 4. In the car
1. Connect the phone, with a cable the first time.
2. Waypoint is in the car's app list. If not: phone → Android Auto settings → **Customize launcher**, tick Waypoint, and connect again.

## Updates
Every release on GitHub has a new `waypoint-play.aab`. Upload it as a new release on the internal testing track; Google Play then updates the phone. The GitHub edition keeps updating itself.

## For everyone, later
Open testing and production are reviewed against Google's [car app quality rules](https://developer.android.com/docs/quality-guidelines/car-app-quality). Still missing for that: a simulated drive for the reviewer (`onAutoDriveEnabled`), a privacy policy, store pictures, and for a new personal account the 12 testers.
