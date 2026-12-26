# HomeSnap

HomeSnap removes the delay when you swipe home with a third-party launcher on ColorOS 17.

ColorOS keeps a launcher like Nova hidden until its own animations finish. The app shrinks away, only your wallpaper is left on screen, then your icons appear all at once. Taps during that wait are ignored. HomeSnap ends the wait early. On ColorOS 17.0.2.301 the wait happens on some swipes, where 17.0.0.101 had it on every swipe.

It runs alongside the normal gesture navigation, including predictive back, and doesn't change your navigation mode. It needs [Shizuku](https://shizuku.rikka.app/) but not root.

## What you need

- ColorOS 17. The app installs on Android 15 and newer. The phones it has been tried on are listed under [Limits and risks](#limits-and-risks).
- [Shizuku](https://github.com/RikkaApps/Shizuku/releases) installed and running. Its [setup guide](https://shizuku.rikka.app/guide/setup/) explains how to start it with wireless debugging.
- A third-party launcher set as your home app. The delay doesn't affect the ColorOS launcher.

## Install

1. Start Shizuku.
2. Download the latest APK from [Releases](https://github.com/mostrowski123/homesnap/releases/latest) and install it.
3. Open HomeSnap and turn on the switch.
4. Allow HomeSnap when Shizuku asks. The status line should change to "On."

To update, install a newer APK over the old one.

## After a reboot

Start Shizuku the way you normally do. HomeSnap checks about once a minute and reconnects by itself, so you don't have to open it. In testing it was back 51 seconds after Shizuku started. Opening HomeSnap makes it reconnect straight away.

## Optional recovery after restarting Shizuku

If Android has reclaimed HomeSnap's app process, restarting Shizuku can leave you
waiting for the next scheduled check. To reconnect sooner, send an explicit
broadcast once Shizuku is ready. This wakes HomeSnap without opening its screen.
HomeSnap must already be switched on and authorized in Shizuku.

In Tasker, if it already has `android.permission.DUMP`, add **Send Intent** after
the step that waits for Shizuku. Leave the other fields at their defaults.

| Field | Value |
|---|---|
| Action | `moe.matthew.homesnap.RECOVER` |
| Package | `moe.matthew.homesnap` |
| Class | `moe.matthew.homesnap.RecoveryReceiver` |
| Target | Broadcast Receiver |

Alternatively, use ADB:

```sh
adb shell am broadcast -a moe.matthew.homesnap.RECOVER -n moe.matthew.homesnap/moe.matthew.homesnap.RecoveryReceiver
```

Android checks the sender's `android.permission.DUMP` permission. The receiver
cannot turn on HomeSnap, grant Shizuku access or run a supplied command.
To verify recovery, swipe home and try tapping an icon right away. Broadcast
delivery alone doesn't confirm that the helper started.

## What the status line means

| Status | Meaning |
|---|---|
| Off. | The switch is off, and going home works the way ColorOS normally does. |
| Could not confirm the helper stopped. | The switch is off. Reopen HomeSnap when Shizuku is ready to retry stopping the helper. |
| On. | HomeSnap is working. |
| Starting... | The helper is starting. This should only take a moment. |
| Waiting for Shizuku. | HomeSnap hasn't connected yet. Check that Shizuku is running. |
| Allow HomeSnap when Shizuku asks. | HomeSnap needs permission. If Shizuku doesn't ask, allow it in the Shizuku app. |

## Troubleshooting

### The old delay came back

Open Shizuku and check that it says it's running. In testing, one start attempt after a reboot looked fine but left Shizuku stopped. Then open HomeSnap to reconnect.

### The status stays on "Starting..."

The helper failed to start. HomeSnap tries again about once a minute. If it still says "Starting..." after a few minutes, a ColorOS update may have changed something the helper relies on. Turn the switch off and [open an issue](https://github.com/mostrowski123/homesnap/issues) with your phone model, your ColorOS version and the output of `adb logcat -d -s HomeSnap`.

### You end up on an empty screen with only your wallpaper

Swipe up again. Version 0.1 can cause this on phones that take longer than a Find N6 to switch screens. It was reported on a realme GT3, and later versions wait longer.

It also happened once in testing on the Find N6, on the first swipe after using a landscape app on the inner screen and then folding the phone. The log points to ColorOS and HomeSnap took no action, but the same steps haven't been repeated with HomeSnap off.

### It doesn't come back after a reboot

Open HomeSnap once. Force-stopping an app makes Android cancel its background checks until you open it again. If this keeps happening after normal reboots, try allowing HomeSnap to auto-launch in its app settings. The test phone didn't need that.

## Limits and risks

HomeSnap uses an internal Android API in a way it wasn't designed for, so any ColorOS update could break it. If gestures misbehave, turn the switch off. If that doesn't fix them, reboot.

The closing animation of the app you're leaving gets cut short, because your home screen appears before it would normally finish.

It has been tested on an Oppo Find N6 (CPH2765) on ColorOS 17.0.0.101 and 17.0.2.301, with Nova Launcher and Shizuku 13.6.0. Users have reported results on two other phones:

- OnePlus 15 (CPH2747) on ColorOS 17.0.2.301 with Nova Launcher 9.0.8: works.
- realme GT3 (RMX3709) on Android 16 with Omalauncher: works, except that version 0.1 sometimes ended on an empty screen.

Other launchers should behave the same way, because the delay comes from ColorOS and HomeSnap detects your home app automatically. If you use it on a different phone or launcher, please [open an issue](https://github.com/mostrowski123/homesnap/issues) saying how it went.

Picture-in-picture, split screen, long-term use and battery life haven't been tested.

A new release is published automatically whenever the app's code changes, and not every one gets tried on a phone first. To go back to an older version, uninstall HomeSnap and install the older APK from [Releases](https://github.com/mostrowski123/homesnap/releases).

## Privacy and permissions

HomeSnap has no internet permission and collects nothing. It asks for Shizuku access and for permission to run at boot.

Through Shizuku, its helper runs with the same access as ADB shell. That's a high level of access, so you may want to read the code. The helper is one short file, [HelperService.java](app/src/main/java/moe/matthew/homesnap/HelperService.java). It watches which task comes to the front and sends window commands.

Releases are signed with a certificate with this SHA-256 fingerprint:

```
68c50249271d93d6437b154bd1441e336b1a13d9f6d87da375f9b8245198316f
```

## Turning it off or removing it

Turn the switch off and the helper stops right away, and going home works the way ColorOS normally does. Turn the switch off before you uninstall, because uninstalling with it on leaves the helper running. If you already did that, it should stop when you reboot.

## How it works

ColorOS's own launcher handles the home gesture, even when another launcher is your home app. When you lift your finger it starts your launcher, which is ready within a few tens of milliseconds. ColorOS then keeps it hidden until two things finish: its own exit animation (about 680 ms at 0.5x animator scale) and a fixed 500 ms scroll in its hidden Recents screen.

The helper watches for the Recents screen coming to the front, followed directly by your home screen. That pair happens at the end of a home gesture and when you leave the Recents screen for home. Back gestures don't cause it, so they are left alone. 60 ms later it does three things:

1. It marks Recents as translucent, so that your launcher stays drawn.
2. It starts an empty sleep transition, which makes the window manager cancel the wait and show your launcher.
3. ColorOS then moves Recents on top, so the helper moves your launcher back above it and clears the translucent flag. When you leave the Recents screen for home, ColorOS skips this move and the helper only clears the flag.

The 60 ms delay is there for quick switch, which brings the home screen forward for up to about 30 ms before the app you're switching to.

## Timings

Time from the first visible movement to the finished home screen, for scripted swipes out of the Settings app. They were timed from 120 fps screen recordings on an Oppo Find N6 with Nova Launcher and animation scales at 0.5x.

| ColorOS | Swipe | HomeSnap off | HomeSnap on |
|---|---|---|---|
| 17.0.2.301 | Normal (180 ms) | 283, 283 and 1011 ms | 217-226 ms |
| 17.0.0.101 | Normal (180 ms) | 826-835 ms | 201-209 ms |
| 17.0.0.101 | Fast flick (40 ms) | 725-742 ms | 92-109 ms |

The 17.0.2.301 row covers three swipes each way, and the 17.0.0.101 rows cover five. The 17.0.0.101 recordings with HomeSnap on had no black frames or flicker.

## Building

You need JDK 21 and the Android SDK.

```
./gradlew testDebugUnitTest assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/`. Local builds keep the same version number, so if you change the helper, turn the switch off and on to load the new code.

Each push to `main` that changes more than docs builds a signed APK and publishes it to [Releases](https://github.com/mostrowski123/homesnap/releases).

## Licence

MIT. See [LICENSE](LICENSE).

HomeSnap isn't affiliated with OPPO, OnePlus, realme, Nova Launcher or Shizuku.
