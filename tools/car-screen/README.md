# Seeing the screens without a car

## Phone screens

`./gradlew :ui:jvmTest --tests '*ScreenPictures*' -Pscreens` draws the dashboard, Configure, runs and drives with made-up
data and saves pictures to `ui/build/screens`, at the Honor Magic 7 Pro's size (the one to judge by), a small phone's, and the small one with large text.
Nothing is compared: look at them. Add a screen in `ScreenPictures.draw()`. Install Android's font
(`sudo apt install fonts-roboto-unhinted`) so lines break where they do on a phone. It doesn't cover Android Auto, touch
speed, Bluetooth or permissions.

## Trying changes without a release

Debug builds install as a second app, **SuzukiScope Dev**, beside the Play Store one, with its own settings:

```
./gradlew :androidApp:assembleDebug
adb install -r androidApp/build/outputs/apk/debug/<the apk>
```

Under WSL use `/mnt/c/platform-tools/adb.exe -P 5038`, after copying the APK to a Windows folder. For it to appear in
Android Auto, turn on **Unknown sources** in Android Auto's developer settings.

## Android Auto

Google's Desktop Head Unit shows a phone's Android Auto in a window. The phone draws it, so it uses the installed app.

### USB (WSL)

WSL can't see a USB phone, so Windows runs the tools. Once: unpack Google's Windows `platform-tools` to
`C:\platform-tools` and `desktop-head-unit` to `C:\desktop-head-unit`, and turn on **USB debugging** in the phone's
developer options. Each time: plug in, accept the prompt on the phone, **Start head unit server** in Android Auto's
menu, then run `tools/car-screen/car-screen.sh`.

The same Windows tools also work over Wi-Fi: turn on **Wireless debugging**, pair once with
`/mnt/c/platform-tools/adb.exe -P 5038 pair <pairing address>` (start the launcher once first, or any adb server on
port 5038), then run `tools/car-screen/car-screen.sh <address on the Wireless debugging page>`.

### Wi-Fi (Linux)

Once on this machine: `sudo apt install libc++1 libc++abi1` and `sdkmanager "extras;google;auto"`.

Once on the phone (Android 11 or newer for the wireless part):
1. Android Auto settings: tap **Version** until it offers developer settings.
2. Developer options: turn on **Wireless debugging**, then **Pair device with pairing code**.
3. Here: `~/android-sdk/platform-tools/adb pair <address shown>` and type the code.

Each time:
1. Phone and PC on the same Wi-Fi. Android Auto settings, three-dot menu: **Start head unit server**.
2. `tools/car-screen/car-screen.sh <address on the Wireless debugging page>` (not the pairing address).

Start the head unit server on the phone before the launcher; if the window says it's waiting for the phone, close it and
run the launcher again. Typing `screenshot name.png` in the launcher's terminal saves the car screen next to the
simulator. It quits at once if its input is closed, so a background launch needs it held open (`tail -f file | ...`).

`swift.ini` is close to the Swift's screen, not exact. A spacer width set here still needs checking in the car.
