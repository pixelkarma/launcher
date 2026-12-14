# Launcher

A small Android launcher with a text based home screen, folders, an app drawer, themes, and adjustable clock and list styles. It is written in Kotlin with native Android views and does not require a Google account or Google Play services.

## Build on macOS

Install JDK 17 and Android SDK Platform 35, then build the debug APK:

```sh
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The app uses the local Android debug signing key, so keep `~/.android/debug.keystore` if you want future builds from this Mac to install as updates.

To install it on a connected phone with Android Debug Bridge:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

You can also serve the APK to a phone on the same local network:

```sh
python3 serve_apk.py
```

Open `http://<Mac-local-IP>:8765/launcher.apk` on the phone, then open the downloaded APK. Android may ask you to allow installs from the browser. Stop the server with Ctrl+C when finished.

## Using the launcher

Choose **Launcher** as the Home app when Android asks, or open the app's **Set as launcher** control in Settings. Tap the clock/date area and hold to open Settings. Swipe left from the right side of the screen, starting a little in from the edge, for the app list. Press Back to return home. Long press a home item or app to see its actions. Tap the **●** to add an app or folder, or to rearrange the home list.

## Check for updates

Open Settings and tap **Check for updates**. This is a manual check; the app does not check in the background. If a newer GitHub Release is available, the control changes to **Update to x.y.z**. Tap it to open that version’s GitHub release page in your browser. Download the APK there and open it from Downloads to install it.

Launcher reads a small manifest from the public `github.com/pixelkarma/launcher` release-download URL to find the current release. The repository and releases must be publicly accessible. Android only accepts an update signed with the same key as the installed app. Releases from `release.sh` use this Mac's debug key; keep `~/.android/debug.keystore` and publish releases from the same Mac. Android may ask you to allow installs from the app you open the APK with.

## Publish a release

Install GitHub CLI and sign in once:

```sh
brew install gh
gh auth login
```

Commit or stash all changes, then run:

```sh
./release.sh
```

The script increments the patch version in `VERSION` (for example, `0.2.0` to `0.2.1`), builds the APK, writes a SHA-256 checksum and update manifest, commits the new version, pushes the branch and version tag together, uploads the APK and update files to a draft GitHub Release, and publishes the draft. If publishing fails after the release commit, run `./release.sh --resume` from that commit to finish the same version. The app's manual update check uses the latest published release. Review the generated release notes on GitHub after publishing.

## Fonts

Bundled font files and their license notices are in `app/src/main/assets/fonts` and `app/src/main/assets/font-licenses`.

## License

Launcher’s source code is released under the [Unlicense](UNLICENSE). Bundled fonts are covered by their respective license notices.
