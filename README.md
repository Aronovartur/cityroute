# CityRoute

An Android app for snowplow operators. Give it a picture of your beat with your streets highlighted,
and it plans a route that covers every one with little repeat driving, then tracks your progress.

## What you need
- An Android phone or tablet with Android 8.0 or newer and GPS
- A computer with [Android Studio](https://developer.android.com/studio) to build the app
  (there is no ready-made download)
- Internet, for the first build and for setting up beats

No accounts or API keys are needed.

## Install with Android Studio (easiest)
1. Get the code: `git clone https://github.com/Aronovartur/cityroute.git`, or use
   **Code > Download ZIP** on GitHub and unzip it.
2. In Android Studio choose **Open** and pick the `cityroute` folder.
3. Wait for the Gradle sync to finish. The first one downloads several hundred MB. Accept any offer to
   install **Android SDK Platform 37** or to update Android Studio if it says the project's Android
   Gradle plugin (9.5) is too new.
4. On the phone, open **Settings > About phone** and tap **Build number** seven times. Then turn on
   **USB debugging** under **Developer options**.
5. Plug the phone in and accept the prompt on it. (Or use **Pair Devices Using Wi-Fi** in Android Studio.)
6. Pick your phone in the toolbar and press **Run**.

The app stays on the phone; you can unplug it.

## Install from the command line
You need the Android SDK and a JDK (the one inside Android Studio works). Gradle downloads the other
tools it needs. Point the two variables at your installs, for example:

macOS:

    export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    export ANDROID_HOME="$HOME/Library/Android/sdk"
    ./gradlew installDebug

Linux (adjust the Android Studio path):

    export JAVA_HOME="/opt/android-studio/jbr"
    export ANDROID_HOME="$HOME/Android/Sdk"
    ./gradlew installDebug

Windows (PowerShell):

    $env:JAVA_HOME="C:\Program Files\Android\Android Studio\jbr"
    $env:ANDROID_HOME="$env:LOCALAPPDATA\Android\Sdk"
    .\gradlew.bat installDebug

`assembleDebug` instead of `installDebug` only builds `app/build/outputs/apk/debug/app-debug.apk`,
which you can copy to a phone and open.

## Using the app
The same guide is inside the app under **Help**.

1. **Vehicle:** *Tractor (sidewalks)* plans two passes per street and ignores one-way signs.
   *Car (roads)* obeys one-way streets. Each keeps its own streets and progress.
2. **New beat from a picture:** choose a photo or screenshot of your beat map.
3. Drag the corners to crop to the map, without the legend. Tap a highlighted street to set the color.
4. **Line it up:** tap an intersection on the picture, then the same one on the map (or type its two
   street names, such as `Main and First`, and press **Use it**). At least 2, far apart; 4 is better.
5. **Check the streets:** orange is two passes, teal one, gray not yours. Tap to change.
6. Tap where you start, **Plan route**, then **Start driving** and allow precise location.

While driving, orange is not passed, green needs another pass and purple is done. **Free drive** draws a
line behind you; from a beat's **More** menu it also colors that beat. **Finish** gives an efficiency
score and a picture of the map you can save or share. Beats are saved on the phone and can be reopened,
restarted, renamed or deleted.

## Troubleshooting
| Problem | Try |
| --- | --- |
| Gradle says Google libraries are not found | Turn off VPNs such as Cloudflare WARP and sync again |
| `SDK location not found` | Set `ANDROID_HOME` as above, or open the project once in Android Studio |
| Phone is not listed | Accept the USB debugging prompt; use a data cable, not a charge-only one |
| Streets will not download | The free street server is busy; wait a few minutes |
| Streets missing or extra | Add matching points farther apart, crop closer, or tap streets to fix them |
| Tracking stops in the background | Set the app's battery use to **Unrestricted** |

## Privacy
The app has no accounts, ads or analytics. To work, it requests map tiles from
[OpenFreeMap](https://openfreemap.org) and street data from public
[Overpass](https://wiki.openstreetmap.org/wiki/Overpass_API) servers, which therefore see the area you are
looking at. Your beat picture is processed on the phone and is not uploaded.

## Limits and safety
- Do not operate the screen while moving, and obey posted signs.
- Turn restrictions, height and weight limits, median breaks and closures are not considered.
- Routes for one-pass plans and beats in separate pieces are near-shortest, not guaranteed shortest.
- No voice guidance.

## For developers
- `app/src/main/java/com/cityroute/core/`: street matching, routing and progress, in plain Kotlin
- `app/src/main/java/com/cityroute/`: Jetpack Compose screens and GPS tracking
- Tests: `./gradlew testDebugUnitTest`

## License
Apache License 2.0. See [LICENSE](LICENSE).

Map data (c) OpenStreetMap contributors; tiles by OpenFreeMap.
