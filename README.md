# new4-dash

Status: **proof of concept**.

A small Android app (plain Java, no Gradle, no dependencies) that turns a phone into a remote for an
Android TV box, plus a Wi-Fi audio receiver for the box's sound.

## What it demonstrates

- **TV remote**: media keys, a D-pad/touch pad, volume, text entry and app launch chips, sent as simple
  HTTP GETs (`/media`, `/key`, `/vol`, `/text`, `/launch`) to an `n4remote` server on the box (port 7070),
  authenticated with an `X-N4` token header.
- **Now playing card**: polls `/np` and `/art` once a second; looks up the track tempo on the public
  Deezer API and animates the card in time with it.
- **Audio sink** (`Sink` service): the phone dials *out* to the box on port 5056 (pull mode, because some
  Android skins block inbound connections to apps), sends the token, then plays raw s16le 44.1 kHz stereo
  PCM and computes per-10 ms band levels so the animation follows what you actually hear.
- **Agent hooks over adb**:
  - `am start -n n4.dash/.Dash --ei sink 1|0` starts/stops the audio sink.
  - `am start -n n4.dash/.Clip [--es b64 <base64 text>]` reads or writes the clipboard through a
    transparent focus-taking activity (Android 10+ restriction); reads land in
    `/sdcard/Android/data/n4.dash/files/clip.txt`.

The box side (`n4remote` HTTP server and the PCM stream) is not part of this repo.

## Build and run

```sh
cp config.example.xml res/values/config.xml   # set token and box_hosts
export ANDROID_BUILD_TOOLS=$ANDROID_HOME/build-tools/34.0.0
export ANDROID_JAR=$ANDROID_HOME/platforms/android-34/android.jar
./build.sh                                     # -> n4dash.apk (debug keystore created if missing)
adb install -r n4dash.apk
```

`box_hosts` is a comma-separated list, LAN address first (short connect timeout), then fallbacks such as
an overlay-network address. The example uses documentation addresses (`192.0.2.10`, `100.64.0.12`).

The UI strings are in Turkish.
