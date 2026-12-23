# Domonap (intercom / домофон)

Read from public sources on 2026-08-15. The tablet itself was inspected the same day, and a real
incoming call was captured on 2026-08-16 — see [Recorded on the tablet](#recorded-on-the-tablet-2026-08-15)
and [a real incoming call](#recorded-on-the-tablet--a-real-incoming-call-2026-08-16), which supersede
the guesses further down wherever they disagree. **No Domonap endpoint has been called.** Everything
below about the *backend* comes from a third-party Home Assistant integration, not from Domonap. Do
not invent endpoints on top of it.

## Face recognition (2026-12-17)

### Domonap's own Face ID

Domonap already opens the **entrance door** by face. Settings on the tablet shows
`Аватары для входа`. The installed APK (9852) carries `feature_avatar` screens and three endpoints by
name: `client-api/Face/CreateFace`, `client-api/Face/GetFaces` and `client-api/Face/DeleteFace`.
It has no bundled face model, so matching happens on the intercom or Domonap's servers; which one is
unknown. The public FAQ on domonap.ru describes these steps:
- upload one clear photo per person: contrasting background, good light, no glasses or hat;
- relatives without a smartphone can be added to the resident's profile.

It does not mention liveness or photo-attack protection. One Google Play review reports it working
"every other time". The panel calls none of these endpoints.

### Log-only recogniser on the panel

`DomonapFaceService` is an accessibility service that **only logs**. While `domonapCalls` reports a
call, it takes screenshots, up to 90 per call, through `AccessibilityService.takeScreenshot`. Each frame goes through two InsightFace `buffalo_l` models:
- `det_10g.onnx`, the SCRFD-10G detector, on a 640-pixel letterbox;
- `w600k_r50.onnx`, ArcFace R50 trained on WebFace600K, on a five-point aligned 112x112 crop.

Each face's cosine similarity to the enrolled family photos goes into one record per call. It never
opens the door, draws nothing, and does not answer or end the call. ONNX Runtime runs with two
threads on one background-priority thread, and models are loaded per call, then closed.

**Seen on the tablet, 17–19 Dec 2026.** Five real calls were logged with an empty family gallery.
Two had a face in most frames, at up to 320 px wide, and three had none. Two inspected crops were
upright and centred. So screenshots do carry Domonap's video, and detection and alignment work on
it. Why the three calls showed no face is unknown; the frames had not been saved yet.

Until 2026-12-23 frames arrived about every 1.65 seconds: 0.5 s of analysis and 0.1 s of capture
(measured on frames without a face; about 0.7 s of analysis with one), then a fixed one-second wait.
The logged calls lasted 2–23 seconds, so most got one to ten frames. There is no fixed wait now
until the rule below is met; after that it waits one second between frames, to keep watching for a
second face. Android 13 on this tablet refuses screenshots less than 333 ms apart. The expected
0.6–0.8 s per frame, and the effect of the extra work on Domonap's video, are not yet measured.

**Still unverified:**
- matching scores, which need family photos in `family/`;
- that recognition does not degrade call video or audio.

Unit tests cover matching, alignment, SCRFD decoding, the per-call record and retention.

The InsightFace weights are **non-commercial research only**. They are never committed and are
side-loaded to the tablet. Files live in the app's external files dir so adb works on release builds:

```
/sdcard/Android/data/ru.domovoy/files/faces/
  models/det_10g.onnx, models/w600k_r50.onnx   from InsightFace buffalo_l.zip (v0.7 release)
  family/<name>/*.jpg|png                      reference photos, or 112x112 crops picked from crops/
  gallery.json                                 per person: photos, usable, least similar photo pair
  calls.jsonl                                  one CallFaceRecord per call
  crops/<call start ms>/<frame>-<face>[-<name>-<score>].jpg   aligned 112x112 face crops
  crops/<call start ms>/frame-<frame>.jpg     the screenshot at half resolution, for offline re-runs
  crops/<call start ms>/frames.jsonl          per frame: ms from call start, capture and analysis ms,
                                              face boxes in screenshot pixels, detection score, match
```

Setup: push the two models with `adb push`, enable "Лица у домофона (только журнал)" in Settings →
Accessibility, then add family photos on the panel (below) or with `adb push`. `calls.jsonl` and `crops/` are deleted after 30 days. Crops
and frames include strangers' faces and the Domonap call screen, so treat the folder as private.

Record status values:
- `ok`;
- `models missing` or `models failed: <exception>`;
- `gallery empty`, which still saves crops for enrolment.

`captureFailures` counts screenshot errors, using `AccessibilityService.ERROR_TAKE_SCREENSHOT_*`
codes, and analysis errors.

`wouldOpenFor` names the person the rule **would** pick, as a measurement; nothing acts on it:
- one family member scores at least `MATCH_THRESHOLD` (0.5) in `MATCHING_FRAMES` (3) different
  pictures. Domonap opens a call with a still preview that stays up for several frames; a repeated
  picture counts once, also in `framesAboveThreshold`. Records before 2026-12-23 counted every frame;
- no frame shows a second face.

Retune both from real calls. The rule is not safe to arm as it stands. A single RGB intercom camera
cannot rule out a printed photo or a phone screen, and the door is the shared entrance.

### Family photos added on the panel (2026-12-22)

**Защита → Лица семьи** adds and deletes the recogniser's reference photos, on Android 11 or newer.
It asks for the tablet's PIN if one is set. On a tablet without a screen lock, anyone at the wall can
see, add or delete photos, which is acceptable only while the recogniser just logs. Require
authentication before a match could ever open a door. These photos are separate from Domonap's
`Аватары для входа`: they are never sent to Domonap and do not affect which doors it opens.

- The panel takes the picture itself (CameraX, since 2026-12-23), with an oval frame for the face over
  the preview. It starts with the front camera. Android asks for the camera permission once. The
  camera runs only while that screen is open, and the screen closes after two minutes. The preview
  is mirrored; the saved photo is not, because faces in the call video are not mirrored either.
- An existing photo can be chosen instead (2026-12-23) in Android's photo picker, which hands over
  only that photo, so the panel has no storage permission. The original stays where it was. The
  picker is not on the kiosk allowlist, so in protected mode the panel offers only the camera.
- The recogniser's own detector checks the photo: exactly one face, at least 112 px wide. The
  person then sees a preview and saves or discards it.
- A saved photo is upright, has no camera metadata, and goes to `family/<name>/<ms>.jpg`. The next
  call uses it. Family photos have no retention limit; they stay until deleted.
- An incoming call, or leaving the panel for anything but the picker, closes the section
  and drops an unsaved photo.

Unit tests cover names, storage, the photo rules, the PIN, the dialog and the camera screen's layout.
On the tablet the section opened (2026-12-22), a photo chosen in the picker was saved, and cancelling
Android's camera prompt returned to the section with a message (2026-12-23). The same day the live
preview, taking a picture and switching cameras both ways worked, and closing the screen released the
camera.
**Not yet checked on the tablet:** the face check and saving after an in-panel photo, the camera
prompt in protected mode, and the PIN prompt.

### Recent calls on the panel (2026-12-23)

**Защита → Недавние звонки** shows `calls.jsonl` on the tablet, newest first: local time, duration,
result, best score per person, and the saved frames and face crops. A tap enlarges a picture. It
only reads the log, and it opens and closes under the same rules as **Лица семьи**. Without a screen
lock anyone at the wall can therefore see the pictures, strangers' faces included, for 30 days.

On the tablet (2026-12-23) the list, an enlarged picture and the way back worked with real logged calls.
**Not yet checked on the tablet:** a call with match scores, and closing on an incoming call.

## Tablet update and silent ringtone diagnosis (2026-11-08)

After a physical call showed notification buttons without sound or video, the installed base APK
was checked against the retained builds: it was still the portrait-only modification, without the
automatic-preview hook. The five production APKs in
`.toolchain/domonap-autovideo-20261031/candidate-signed/` were verified against their recorded hashes,
signatures and alignment, then installed in place while no call service was active. The installed
base hash matches the auto-preview candidate; application data was retained. The offline probe APK
was not installed.

The tablet's internal and external ringer modes were both `SILENT`, with `STREAM_RING` muted and DND
off. Static inspection of `RingtoneUtils.start()` confirms that Domonap skips ringtone playback in
silent/vibrate mode. It uses `STREAM_RING` and does not set its volume to maximum. The system sound
setting was changed to Sound, then ring volume set to 15/15. Read-back confirms `NORMAL`, an unmuted
ring stream and speaker routing. The panel was returned to the foreground.

The preview's 11 JVM behavior checks, independent DEX comparison, project unit tests and
`ktlintCheck` passed. Physical calls confirmed audible ringing and automatic screen opening; the
video and answer failures from the repeat test are recorded below. Two-way audio after manual
answer and ordinary end/reject behavior remain unverified. The retained scratch directory above holds
the candidate, rollback references and private diagnostic evidence; keep it until physical validation
and rollback are no longer needed. The narrow ringtone decompilation is in `lifecycle/RingtoneUtils.java`.
A UI dump was written to `/sdcard/window.xml` on the tablet during diagnosis; it was retained because
prior ownership of that conventional path was not established. No physical call was observed in the
90-second post-update capture; the empty-call capture and disposable settings screenshot were removed.

### Physical repeat: sound and preview work, live video and answer do not

The user repeated the call with the tablet in hand, disconnected from USB. Audible ringing and the
video screen appeared, but the image seemed frozen and Answer was grey. Open Door and close were
available; the user manually pressed Open Door and confirmed that it worked. No answer or door
action was automated. Live motion and two-way audio were not confirmed.

The detached five-minute recorder's log was retrieved from
`/data/local/tmp/domovoy-call-20261108T162458Z/logcat.txt` after USB reconnection. The retained local
capture directory is `.toolchain/domonap-autovideo-20261031/captures/20261108T162458Z/`; it contains
`device-logcat.txt`, the fuller `reconnected-logcat.txt`, network/audio snapshots, recorder metadata
and the sanitized `review.json`. Keep the private evidence until diagnosis is complete; deletion of
the tablet-side log still needs authorization.

The repeat-call log, in Moscow time, establishes:

- 19:28:53.716: native ringtone playback started; 19:28:53.890: automatic preview requested.
- 19:29:03.746: SignalR's `OkHttpWebSocketWrapper` timed out during the TLS handshake.
- 19:29:09.676: WebRTC's renderer reported **0 received, 0 rendered frames** over four seconds.
- 19:29:11.469: native SIP teardown was observed after the user's door action.

Static inspection explains Answer's disabled state: `LiveLayerState.isAnswerAvailable` follows
`IncomingCallViewState.isSipConnected`, which the ViewModel sets after `SipRegState.Ok`. This is
SIP account registration readiness, not proof of an answered voice call. The normal preview intent
does not set a preview-only restriction, and the hook uses that same intent. Do not force-enable
Answer or infer a SIP failure merely from the normal Telecom `LOCAL` handoff.

The video layout keeps `PreviewImage` over the WebRTC renderer while the live stream is loading.
`initPushData` enables the preview layer when either a live-stream URL or a preview-image URL is
present. Thus the user's visible frozen image is consistent with a static preview awaiting video,
not evidence that a previously running video stream froze. Narrow decompilations supporting these
findings are retained under the existing `lifecycle/` scratch directory (`LiveLayerState.java`,
`VideoLayerState.java`, `VideoLayerKt.java`, `WebRTCPlayerHelper.java`, `SipCallProvider.java` and
`WebRtcRepository.java`); retain them with the private capture until this diagnosis is resolved.

The SignalR timeout is not itself a WHEP/video or SIP error: the preview uses WHEP over HTTP, while
Linphone's SIP transport is TCP. Logs do not yet establish the root cause of either missing media
or missing SIP readiness. At reconnection, Domonap's UID was included in the active Amnezia VPN's
ranges. ### Direct-network repeat: video and answer readiness recovered

The user authorized a controlled repeat without VPN. Amnezia was disconnected using its normal
button; a connectivity snapshot confirmed no active VPN transport. The Domonap APK and audio
settings were unchanged. The user repeated a real call with the tablet disconnected from USB.
At 19:39:40.083 the preview opened; at 19:39:45.019 the WebRTC renderer reported **10 received and
10 rendered frames** over four seconds, versus zero in the previous VPN test. The user confirmed
working video, an active Answer button and clearly audible sound on the tablet. Audio at the
intercom was probably audible according to the user, but was not confidently confirmed.

This comparison implicates the prior VPN path for video and SIP-readiness failures on this tablet;
it does not identify the exact failed protocol/hop or establish that every VPN would fail. After
confirming no active call service, Amnezia was reconnected using the normal button. Connectivity
read-back confirmed an active, validated VPN transport. Existing split tunneling is enabled in
Directly mode. The user subsequently authorized a permanent bypass for **only `com.domonap.app`**.
After the user finished their own sound settings, VPN was briefly disconnected because Amnezia
locks editing while connected. Domonap was added through the installed-app picker in Directly mode,
then VPN was reconnected. The saved list showed Domonap. System connectivity read-back confirmed an
active, validated VPN and exclusion of Domonap's application UID plus its paired SDK-sandbox UID;
all other application UID routes matched the pre-change ranges. Android maps an app UID to its
[paired SDK-sandbox UID](https://android.googlesource.com/platform/frameworks/base/+/HEAD/core/java/android/os/Process.java),
so that additional system range change does not represent another selected application.
The panel was returned to the foreground. A fresh physical call with VPN enabled and this final
exclusion has not been made; the preceding direct-network call confirmed video and answer readiness.

The five-minute on-device log was retrieved from
`/data/local/tmp/domovoy-direct-20261108T163745Z/logcat.txt`; local metadata, direct/restored-network
snapshots, app log, sanitized `review.json` and `exclusion-review.json` are in
`captures/direct-20261108T163745Z/` under the
same task scratch directory. Retain the private evidence until the routing fix is validated and
rollback is unnecessary; tablet-side deletion requires separate authorization.

### Call with VPN plus exclusion: media recovered, quiet uplink remains

The user made further physical calls with VPN enabled and Domonap excluded. Video and the door
button worked. Tablet playback volume was normal, but sound quality was poor. Speech from the
tablet was extremely quiet at the intercom; moving to 10–15 cm from the tablet did not make it
noticeably louder. This supersedes the earlier uncertainty about the reverse audio direction.

In the captured repeat, WebRTC received/rendered 10 frames over four seconds. Eight snapshots
during active Domonap recording show `VOICE_COMMUNICATION`, 48 kHz mono PCM, `silenced:false`, and
**`MODE_NORMAL`**, with no communication-mode owner. Hardware AEC is listed for the recording;
the vendor's disabled Linphone echo-cancellation flag therefore does not establish that all AEC
is absent. The earlier call's HAL log selected `rec-sub-mic`; that label alone does not prove a
blocked physical microphone or establish the cause of the quiet uplink.

Static inspection identified a packaging defect: the installed production APK lacks class
definitions for `androidx.media.AudioAttributesCompat`, `AudioFocusRequestCompat` and
`AudioManagerCompat` in every DEX; the split APKs contain no DEX. Linphone's
`AndroidPlatformHelper.isAndroidXMediaAvailable()` checks those classes, so it cannot create its
`AudioHelper`. The call-state callback returns immediately without that helper. Normally, after
`StreamsRunning`, the helper requests voice-call audio focus and sets `MODE_IN_COMMUNICATION`,
then restores normal mode when the call ends. The missing optional dependency explains the absent
mode/focus path; whether repairing it resolves quiet uplink and poor sound requires a physical
comparison. The matching upstream [Linphone implementation](https://github.com/BelledonneCommunications/liblinphone/blob/master/wrappers/java/classes/org/linphone/core/tools/AndroidPlatformHelper.java)
documents the same class checks.

The user authorized adding the missing dependency and installing an update. AndroidX Media 1.7.1
was downloaded from official Google Maven, together with the required Core 1.6.0,
VersionedParcelable 1.1.1 and annotation 1.2.0 artifacts. `audio-fix/build_media_fix.py` takes the
transitive class closure of the three audio entry points, excluding existing definitions. D8 adds
30 official AndroidX classes in a new `classes5.dex` (23,192 bytes). Every original non-signature APK
entry, including all four existing DEX files, manifest, resources and native libraries, is
byte-identical to the installed auto-preview baseline. All four splits are unchanged. No gain or
echo-processing setting was changed.

A separate instrumentation fixture on the offline Android 13 emulator exercises the **real bundled
Linphone `AudioHelper`**, initializing its native factory but creating no call. It first failed on
the baseline with `NoClassDefFoundError: AudioAttributesCompat$Builder`. With the new dependency it
passed: voice/speech transient audio focus, actual `MODE_IN_COMMUNICATION` owned by Domonap in
Android's dump, then cleared focus and restored `MODE_NORMAL` on release. The fixture is separate
from the production APK and was installed only on the emulator. The emulator was shut down after
verification without wiping its existing AVD. The preview's 11 JVM checks, project unit tests
(708 cases) and `ktlintCheck` also passed.

All five update APK signatures, matching update certificate and ZIP alignment were verified.
After checking no call service was active, the update was installed in place on the Samsung tablet;
the installed base hash matches `audio-fix/candidate-signed/base.apk`. Application data was retained
and the panel was returned to the foreground. This validates packaging and the restored SDK audio
path on the emulator, **not yet improved physical intercom microphone loudness or sound quality**.
A new real call must verify conversation mode during speech, voice volume in both directions,
sound quality, ordinary ringtone and end/reject cleanup. The prior auto-preview APK set remains the
same-certificate rollback; do not uninstall Domonap.

Build inputs, the reproducible builder, production APKs, `build-report.json`, emulator red/green
evidence and `tablet-installation.json` are retained under the existing task directory's `audio-fix/`.
Keep them until real-call validation and rollback are no longer needed. Disposable unsigned/aligned
build APKs and derived D8 inputs were removed after installation; no tablet-side evidence was deleted.

After installation, the tablet's active VPN and Domonap bypass were read back successfully, and
the package was not stopped. A new five-minute on-device audio/log recorder was armed for the first
physical call after the repair. Recorder metadata is in
`.toolchain/domonap-autovideo-20261031/captures/audio-fixed-20261108T172208Z/metadata.json`; tablet-side
files are under `/data/local/tmp/domovoy-audio-fixed-20261108T172208Z/`. Retrieve them after the user's
next USB reconnection and retain until voice-quality validation is complete and deletion is authorized.

### Physical audio-mode validation and microphone gain step

The user reported that sound improved after the audio dependency update and requested louder
speech at the intercom. The real-call capture confirms `MODE_IN_COMMUNICATION` throughout ten active
Domonap microphone snapshots and a HAL route change from `rec-sub-mic` to
`voip-comm-speaker-mic`/`voip-comm-speaker`; mode returned to normal at call end. Evidence and the
compressed full audio snapshots are retained in `captures/audio-fixed-20261108T172208Z/`.

There is no useful unbounded software "maximum": `Call.setMicrophoneVolumeGain` accepts 0–1,
while `Core.setMicGainDb` has no safe hard maximum. The bundled SDK's native component is
`5.4.42-3-g4781e2b5c`, matching SDK 5.4.43. Its exact
[MediaStreamer volume implementation](https://github.com/BelledonneCommunications/mediastreamer2/blob/ee9c75ada4d9fac61d7d4bff4046e88799d7dada/src/audiofilters/msvolume.c#L262)
uses `pow(10, db/10)` followed by int16 saturation. Therefore a gain value of `3.0` is approximately
twice the PCM amplitude in this version; do not describe `6.0` as a twofold amplitude change.
That does not guarantee twofold perceived loudness or absence of clipping.

The next update adds only `Core.setMicGainDb(3.0f)` at the end of vendor
`SipCallProvider.configureAudio(Core)`. An independent semantic DEX comparison checked 9,258 classes
and 54,701 methods: the only behavior change is this constant plus interface invocation, exactly
five code units. All other payload entries and splits are byte-identical to the audio dependency
build; gain, not speaker volume, is the intended change. Echo processing, AGC and video parameters
were not changed. The original preview verifier still passes after adding microphone-patch support
to the common verifier.

A separate offline emulator instrumentation test invokes the real vendor configuration method on
a real unstarted native Core through the application's actual ContextProvider. Baseline gain was
0.0 and failed the desired-value check; the candidate returned 3.0 while preserving the other
configuration behavior. The real AudioHelper focus/mode regression also passed against the same
candidate. No test account or call was created. The emulator was stopped after testing. Project
unit tests and `ktlintCheck` passed.

The microphone-gain update was installed in place, its installed base hash verified, and the panel
returned to the foreground. VPN remained active with Domonap excluded. Current production APKs,
the builder, semantic verification, signature hashes and installation evidence are under
`audio-fix/microphone-gain/`; the immediately preceding `audio-fix/candidate-signed/` is the rollback.
Real-call gain adequacy, clipping and echo remain to be checked by the user.

The user confirmed that video stutters during the answered conversation; the pre-answer stage was
not observed carefully. Answered video uses SIP rather than the WebRTC preview. Aggregate Android
UI stats alone do not measure SIP input frame rate or prove the cause of a video stall. A five-minute
on-device recording was armed at `/data/local/tmp/domovoy-mic-gain-20261108T173752Z/`, with audio/log
capture and low-frequency UI rendering/CPU/SurfaceFlinger latency snapshots. Local metadata is in
`captures/mic-gain-20261108T173752Z/`; retrieve the private device files after USB reconnection. No
video smoothness fix is claimed yet. Keep new build/test/capture evidence until physical validation
and rollback are unnecessary; tablet-side deletion still requires authorization.

### Automatic end near one minute: vendor watchdog and bounded conversation fix

The user reported much better video with small remaining stalls, followed by an unrequested end;
their son saw the picture freeze. The captured preview started at 20:38:59.085, conversation mode
began at 20:39:02.271, and audio/video teardown began around 20:39:59.691. The app was not killed
and no crash, ANR or Wi-Fi loss was observed. UI rendering continued through the last pre-end
sample; these UI counters do not establish whether new SIP video frames were arriving.

Static inspection found an explicit local `EndCallTimer`: the service starts a 60,000 ms
`CountDownTimer`, the SIP CONNECTED observer restarts it, and `onFinish()` unconditionally requests
`stopCallService()`. Answering did not remove the one-minute cap. The observed timing closely matches
this watchdog, but the old build did not log expiry, so this capture alone does not establish that
the timer, rather than a concurrent remote/native event, caused this particular end. The bundled
native SDK defaults are different: incoming timeout 45 seconds, total in-call limit 0 and no-RTP
timeout 30 seconds.

The local update selects 60,000 ms while unanswered and 300,000 ms after the user has accepted the
call. Manual answer rearms the timer after setting the accepted flag, so a missed CONNECTED event
cannot leave the original ringing deadline in place. The existing CONNECTED restart and normal
service-destruction cancellation remain. Safe `DomonapCallTimer` markers record the selected deadline
and local expiry without caller data. This changes three vendor methods: the countdown constructor,
its expiry log and manual answer rearming; the independent DEX verifier checked all other methods
and metadata and all non-DEX payloads stayed byte-identical to the microphone-gain baseline.

Offline instrumentation on the real vendor timer first reproduced answered duration 60,000 ms,
then confirmed 300,000 ms after acceptance, cancellation of replaced timers, clearing on cancel and
60,000 ms for the next unanswered call. Audio focus/mode and microphone-gain regressions passed
against the same final APK, as did project unit tests and `ktlintCheck`. The emulator's temporary
test-only hidden-API policy override was restored to its original value and the emulator stopped.
Production permissions and manifest were not changed.

The update was installed in place and the installed hash verified. Current production files and
installation/semantic verification evidence are under `audio-fix/call-timeout/`; the preceding
`audio-fix/microphone-gain/candidate-signed/` set is the rollback. A physical answered call beyond
70–90 seconds is still pending; this update does not prove that any remote timeout or video stall
is resolved. A five-minute recorder with the timer markers was armed at
`/data/local/tmp/domovoy-call-timeout-20261108T175454Z/`, with metadata in local
`captures/call-timeout-20261108T175454Z/`. Prior end/performance evidence is in
`captures/mic-gain-20261108T173752Z/`. Keep the private captures and these build/test inputs until
physical validation and rollback are unnecessary; remote deletion requires authorization.

The user subsequently confirmed that microphone loudness and speech quality are satisfactory,
without reported distortion or echo. Keep the gain3.0 configuration. The long-call test was
explicitly deferred to **2026-11-09**; call stability beyond one minute and any remaining SIP video
stalls are still unverified. No further tablet changes are needed before that test. The current
recorders are bounded to five minutes; arm a fresh capture when the user is ready tomorrow.

Private evidence is in `.toolchain/domonap-autovideo-20261031/captures/audio-20261108T170423Z/`:
`review.json`, `device-logcat.txt`, `prior-call-logcat.txt`, audio/policy baselines, and the complete
compressed `audio-snapshots.txt.gz`. The tablet-side recorder files are under
`/data/local/tmp/domovoy-audio-20261108T170423Z/`; keep them until this diagnosis is resolved and
deletion is authorized. Supporting narrow decompilations are in the existing `lifecycle/`
directory: `AudioRouteUtils.java`, `IncomingCallScreenKt.java`, `AndroidPlatformHelper.java` and
`AudioHelper.java`. Local and tablet captures contain diagnostics, not a recording of the speech.

## APK investigation and preview candidate (2026-10-31)

Static inspection of Domonap **9852** changes the interpretation of the earlier call capture:
`IncomingDomofonCallViewModel` deliberately calls `disconnectTelecomWhenRegistered()` when its
screen opens. A `LOCAL` Telecom disconnect is a normal handoff to the app's own SIP UI;
`CallOrchestrator` does not stop SIP on this cause. Therefore the earlier section titled
"It worked, and it killed the call" establishes a system Telecom disconnect, **not by itself an
intercom/SIP disconnect**. The old timestamps remain observations; actual video/audio survival in
that capture was not established.

A separate failure path is real: if the preview cannot resolve its call push, `clearAndFinish()`
stops `TelephonyService`, whose destruction tears down SIP. The normal preview intent carries only
the call ID and relies on cached call data. An experimental APK now opens the existing preview
after a real `TelecomCall.Registered`, with the complete matching Parcelable push, and rechecks
the current call before launching. It never adds an answer/reject/door-release action and preserves
the vendor's Telecom-to-SIP handoff. The hook runs after the vendor's ended-call check.

The candidate passed 11 JVM behavior checks, independent DEX verification (one changed vendor
method), signatures/alignment, and an offline Android 13 emulator test: a delayed synthetic incoming
Telecom call opened the preview over the launcher, and the foreground call service survived the
normal `LOCAL` handoff. No additional background-launch permission was needed in that emulator.
The synthetic fixture had no SIP credentials or live video URL, so this is **not** a real-call
video/audio result or proof of Samsung background behavior.

At that time the tablet had the earlier **portrait-only** APK modification installed, with the welcome screen
physically verified as full-height. The new automatic-preview candidate was **prepared, not installed
on the tablet**; the user deferred the real call test. The update on 2026-11-08 is recorded above. Local ignored artifacts, the deliverable
five-APK archive, and a read-only capture script are under
`.toolchain/domonap-autovideo-20261031/`. The candidate has the same local signing certificate as the
installed portrait build and can be updated in place; do not uninstall it for this update.

Remaining validation: sign in, update the candidate while no call is active, ring the actual
intercom with the panel in front, observe live preview without automatic answer/door release,
then manually answer and check two-way audio and ordinary end/reject behavior. Screen-off/locked
behavior needs its own real test. Do not interpret Telecom `LOCAL` alone as failure.

## Recorded on the tablet (2026-08-15)

Read off the actual panel tablet — Samsung SM-T875 (`gts7l`), Android 13 / API 33 — with the app
installed and logged in. Everything in this section is observed output, not inference; the two
inferences are labelled. Reproduce with:

```bash
adb shell dumpsys notification --noredact     # channels, and the live record during a call
adb shell dumpsys telecom                     # phone accounts, call state
adb shell dumpsys package com.domonap.app     # permissions, components
adb pull "$(adb shell pm path com.domonap.app | head -1 | cut -d: -f2)" base.apk
aapt2 dump xmltree base.apk --file AndroidManifest.xml
```

**Package.** `com.domonap.app`, versionName/versionCode `9850`, `minSdk=24`, **`targetSdk=36`**.

**Notification channels** — four, all created by the app, names in Russian:

| id | name | importance | sound |
|---|---|---|---|
| `telecom_incoming_channel3` | Входящие звонки | **5 (MAX)** | `null` |
| `telecom_silent_channel3` | Тихий канал | 2 (LOW) | `null` |
| `telecom_ongoing_channel3` | Исходящие звонки | 3 (DEFAULT) | default |
| `telecom_missed_channel3` | Уведомление | 3 (DEFAULT) | default |

The incoming channel is `mImportance=5`, `mBypassDnd=false`, `mSound=null`, `mAudioAttributes=null`.
Sound being null means **the ringtone is not the channel's** — it is played by the app/Telecom.
Domonap respects the system ringer mode and volume; it does not guarantee maximum volume. The panel
leaves playback to Domonap. The tablet needs Sound mode and a suitable ring volume; see the
2026-11-08 diagnosis above.

**The call is a real Telecom call, not just a notification.** `dumpsys telecom` shows a registered
self-managed phone account:

```
PhoneAccount: ComponentInfo{com.domonap.app/androidx.core.telecom.internal.JetpackConnectionService},
  Capabilities: SelfManaged   Audio Routes: BESW   Schemes: tel   Extras: [isCoreTelecomAccount=true]
```

So Domonap drives the call through **Jetpack `androidx.core.telecom`**, and the system gives it
call-grade audio focus and lifecycle. This was not known before and is the most consequential fact
here: it means there is a second, system-level signal for "a call is up" besides the notification.

**The call screen** is a declared activity:

```
com.domonap.telephony.presentation.activity.incoming.IncomingDomofonCallActivity
  exported=true  launchMode=singleTop  noHistory=true
  showOnLockScreen=true  showWhenLocked=true  turnScreenOn=true
  configChanges=0x0d80  (orientation|screenLayout|screenSize|smallestScreenSize)
```

`showWhenLocked` + `turnScreenOn` were read here as meaning **the platform already puts this screen
on top and wakes the tablet**. **Half of that is wrong, and the capture of 2026-08-16 says so:** the
tablet is woken (by the app's own `SCREEN_BRIGHT_WAKE_LOCK`, not by this activity), but the activity
**never launches** — not when awake, not over the keyguard. These manifest flags say what the screen
*may* do once started; they were never evidence that anything starts it. See
[the call screen did not come up](#the-call-screen-did-not-come-up--in-either-state).

Supporting components: `com.domonap.telephony.presentation.service.TelephonyService`
(`foregroundServiceType=0x4`, i.e. `phoneCall`, `directBootAware=true`),
`com.domonap.telephony.presentation.broadcast.NotificationIntentReceiver` (the accept/decline
actions), `com.domonap.platform.gms.FirebaseMessagingService` and
`com.domonap.app.services.push.signalR.SignalRService` — so pushes arrive over **both FCM and
SignalR**. There is also `com.domonap.app.ui.widgets.WidgetProvider`, a Glance AppWidget.

**Permissions requested** (relevant subset): `USE_FULL_SCREEN_INTENT`, `MANAGE_OWN_CALLS`,
`FOREGROUND_SERVICE_PHONE_CALL`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`,
`CAMERA`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `ACCESS_NOTIFICATION_POLICY`.

**Orientation: the app does not force landscape *in the manifest*.** `screenOrientation` occurs
**zero times** in the whole manifest, and there is no `resizeableActivity`, `minAspectRatio` or
`maxAspectRatio` either; `IncomingDomofonCallActivity` declares `configChanges` including
`orientation`, i.e. it handles rotation itself. The panel display is 1600×2560 at density 340 →
**smallest width ≈ 753 dp**, and `wm get-ignore-orientation-request` reads `false` for display 0.

The conclusion drawn from that here — "this kills case 2; if the call screen ever appears landscape,
that is the tablet's rotation lock, not Domonap" — **is wrong, and the capture of 2026-08-31 says
so.** The manifest facts above all still hold. What they do not cover is `setRequestedOrientation()`,
which a manifest dump cannot see: Domonap forces landscape **at runtime**. See
[the app forces landscape at runtime](#recorded-on-the-tablet--the-app-forces-landscape-at-runtime-2026-08-31).

## Recorded on the tablet — a real incoming call (2026-08-16)

**The intercom was rung once at 22:02 and the whole event captured.** This supersedes the "still
missing" note that stood here: the notification record is no longer a guess. Method: three
independent pollers against the tablet — `dumpsys notification --noredact` every ~200 ms,
`dumpsys telecom` every ~100 ms, screen/lock state every 1 s — plus `adb logcat -v threadtime`,
all armed before the ring. Device clock ran 262 ms ahead of the capture host; **all times below are
the tablet's own**, taken from `when=`/`mCreationTimeMs` and from logcat, not from the poller.

Conditions, because they turn out to decide the outcome: the tablet was **awake and unlocked**
(`mWakefulness=Awake`, `isKeyguardShowing=false`) for the whole call, and the foreground app was the
Samsung launcher — not our panel. Notification access had been granted at 22:00:30 and the listener
was bound.

| device time | event |
|---|---|
| 22:02:22.656 | `ActivityManager: Background started FGS: Allowed` for `com.domonap.app` |
| 22:02:22.668 | notification **id=200** posted on `telecom_incoming_channel3`, `flags=0x42` (ONGOING\|FOREGROUND_SERVICE) — **extras empty**: `android.title=null`, `android.text=null`, no actions, `fullscreenIntent=null` |
| 22:02:22.693 | **same key updated** — `flags=0xc2`, CallStyle, 3 actions, `fullscreenIntent` present |
| 22:02:22.702 | `NotificationManager: com.domonap.app: notify(200, null, …)` |
| 22:02:22.71–23.00 | the app starts the ringtone **itself**, `MediaPlayer` on the *system default* ringtone (`Over the Horizon`), `setVolume(1.0, 1.0)` |
| 22:02:23.047 | SystemUI `mHeadsUpShowing: false -> true` — shown as a **heads-up banner** |
| 22:02:23.554 | Telecom `CREATED (com.domonap.app;null, INCOMING, false)` |
| 22:02:23.575, .580 | two further `notify(200)`, flags settle at `0xe2` |
| 22:02:23.579 | Telecom `SET_RINGING (successful incoming call)` |
| 22:02:23.665 | `PHONE_STATE` broadcast; keyguard sees `IDLE => RINGING` |
| 22:02:35.500, .511 | `notify(1002)` on `telecom_missed_channel3` |
| 22:02:35.520 | Telecom `SET_DISCONNECTED`, cause **`REJECTED`** |
| 22:02:35.525 | FGS count → 0; id=200 gone, **no explicit `cancel(200)` logged** |

**The notification arrives first, by 886 ms.** Posted 22:02:22.668, Telecom `CREATED` 22:02:23.554
(`SET_RINGING` 911 ms after the post). The notification is the earlier signal on this device, and by
a margin far larger than any measurement error here.

### The record

```
key=0|com.domonap.app|200|null|10130   id=200  tag=null  importance=5 (mImportance=HIGH)
channel=telecom_incoming_channel3      category=call     vis=PUBLIC   actions=3
flags: 0x42 → 0xc2 → 0xe2   (originalFlags=0xc2; the system adds NO_CLEAR)
fullscreenIntent=PendingIntent{… com.domonap.app startActivity …}
contentIntent=null   deleteIntent=null   contentView=null   sound=null   vibrate=null
extras:
  android.title            = <дом/подъезд/этаж/квартиры>   ← the DOOR, not a person
  android.text             = "Входящий вызов"              ← constant
  android.template         = android.app.Notification$CallStyle
  androidx.core.app.extra.COMPAT_TEMPLATE = androidx.core.app.NotificationCompat$CallStyle
  android.callType         = 1        android.callIsVideo = false
  android.callPerson       = Person (opaque in dumpsys — prints as android.app.Person@…)
  android.answerIntent     = PendingIntent (startActivity)
  android.declineIntent    = PendingIntent (broadcastIntent)
  android.hangUpIntent     = null     android.largeIcon = null   android.subText = null
actions:
  [0] "Отклонить"     -> broadcastIntent
  [1] "Открыть дверь" -> startActivity
  [2] "Ответить"      -> startActivity
```

`android.title` carries the **door address — building, entrance, floor and the flat range** — which
AGENTS.md forbids committing, so only its shape is recorded here. It is not a caller name: nothing
in the record names a person, and `android.callPerson` is a `Person` that `dumpsys` prints only as
an object hash, so **whether it carries a name or photo is still unconfirmed** and needs the
listener to read it, not `dumpsys`.

Note `android.callIsVideo=false` on a video intercom, and `handle=tel:…` — Telecom carries a phone
number (redacted here and partly redacted by `dumpsys` itself). The `Открыть дверь` action means
**door release is reachable straight from the notification**. The panel does not use it and this
note is not a proposal that it should.

### Updated in place, never replaced

Four posts, one key: `0|com.domonap.app|200|null|10130` throughout, `tag=null`, `id=200`. The
ringing notification is **updated (same key)**, and the answered case did not arise (below). The
first post — the one the `phoneCall` foreground service attaches — is on the incoming channel but
**carries no extras at all**; the populated update follows **25 ms** later. Anything that reads
`android.title`/`android.text` on the first `onNotificationPosted` gets nulls.

The call ending posts a **separate** notification: `id=1002`, key
`0|com.domonap.app|1002|null|10130`, channel `telecom_missed_channel3`, `flags=0x10` (AUTO_CANCEL),
`vis=PRIVATE`, **no `category`**, `fullscreenIntent=null`, `android.title="Уведомление"`,
`android.text="Пропущенный звонок от <door>"`.

**Channels never seen in this capture:** `telecom_ongoing_channel3` and `telecom_silent_channel3` —
neither was posted to at any point. The silent-channel worry recorded earlier did not materialise
here, and the ongoing channel remains untested because the call was never answered on the tablet.

### The call screen did not come up — in either state

**`IncomingDomofonCallActivity` never launched.** Zero occurrences across both captures' logcat: no
`ActivityTaskManager` start, no window, no `Displayed`. The full-screen intent sits on the record
and is *not used*. This was checked in both of the states that could plausibly differ:

| | call 1, 22:02 | call 2, 22:23 |
|---|---|---|
| screen at ring | **Awake, unlocked** | **Dozing, keyguard showing** |
| `IncomingDomofonCallActivity` | never launched | never launched |
| `mKeyguardOccluded` | n/a (unlocked) | **`false` throughout** |
| how it surfaced | heads-up banner over the launcher | screen woken, notification over the lock screen |
| ended by | answered on another phone | **rang out unanswered, ~18.3 s** |

The awake case could be explained away as ordinary platform behaviour — Android prefers a heads-up
over firing a full-screen intent when the device is awake and unlocked. **The locked case removes
that explanation.** A dozing, keyguarded tablet is exactly the condition under which the platform
*does* launch a full-screen intent, and it still did not: `mKeyguardOccluded` stayed `false` for the
whole ring, and no full-screen-intent launch appears anywhere in the log.

**What Domonap does instead is wake the screen and leave the notification on the lock screen:**

```
22:23:44.624  PowerManagerService: acquire WakeLock SCREEN_BRIGHT_WAKE_LOCK 'app:call'
                                   ACQUIRE_CAUSES_WAKEUP (uid=10130)
22:23:45.127  PowerManagerService: acquire WakeLock SCREEN_BRIGHT_WAKE_LOCK 'EDGELIGHTING:app:call'
22:23:45.127  PowerGroup: Waking up power group from Dozing (reason=application,
                          details=EDGELIGHTING:app:call)
22:23:45.133  WindowManager: Started waking up... (why=ON_BECAUSE_OF_APPLICATION)
```

So the tablet does light up — but by the **app's own wake lock**, not by `turnScreenOn` on an
activity that never starts. The keyguard is never occluded, so **the call screen is reached only by
tapping the notification** (`android.answerIntent` is a `startActivity`).

This overturns the reading recorded on 2026-08-15 that "the platform already puts this screen on top
and wakes the tablet". The waking half is right; **the putting-on-top half is wrong**. Whatever the
panel is showing stays on screen, with a notification over it.

### Second capture — locked and unanswered (2026-08-16, 22:23)

Same structure as the first call, which is the point: it reproduces.

- Same key `0|com.domonap.app|200|null|10130`, same flag progression `0x42 → 0xc2 → 0xe2`, same
  three `notify(200)` calls. **Updated in place, twice out of twice.**
- **The notification still arrives first, but the margin is not stable:** `notify(200)` at
  22:23:44.630 against Telecom `CREATED` at 22:23:44.805 — **175 ms**, against 886 ms on the first
  call. The ordering held both times; the size of the lead should not be relied on.
- **Ring-out is ~18.3 s** (22:23:44.6 → `SET_DISCONNECTED` 22:24:02.973) with nobody answering.
- The missed-call notification is posted on the **same key** as the previous call's
  (`0|com.domonap.app|1002|null|10130`) — after two calls there is still exactly **one** record.
  Missed calls do not accumulate; the newest replaces the last.
- Samsung's `NotificationService` logs `Category call notification, so make not work edgelighting`
  while still taking an `EDGELIGHTING:app:call` wake lock — noted only because it explains the
  wake-lock name; nothing here depends on it.
- The screen returned to `Dozing` on its own after the call.

### Sending the full-screen intent ourselves — tried, and withdrawn (2026-08-16, 22:41)

Because the platform does not launch the call screen, the panel was made to: on the first post of a
ringing call carrying a `fullScreenIntent`, `DomonapCallListener` sent that intent and nothing else
— never `android.answerIntent`, never `Открыть дверь`. Built, installed on the tablet and rung once,
screen locked.

**It worked, and it killed the call.**

| device time | event |
|---|---|
| 22:41:39.981 | Domonap posts `notify(200)` |
| **22:41:40.200** | `START u0 … IncomingDomofonCallActivity … from uid 10130` — our send |
| 22:41:40.244 | Telecom `CREATED` — **44 ms after we had already launched the screen** |
| 22:41:40.325 | `SET_RINGING` |
| 22:41:40.519 | call screen resumed, `mKeyguardOccluded=true`, rendering, `keepScreenOn=true` |
| **22:41:40.616** | `SET_DISCONNECTED`, cause **`LOCAL`** |
| 22:41:52.9 | the screen was dismissed by hand — 12 s *after* the call was already dead |

The mechanical part succeeded: the activity launched **over the keyguard**, exactly once, and the
background-activity-start was allowed because a `PendingIntent` runs as its creator (`uid 10130`,
Domonap). No send failure was logged.

Then the call ended 416 ms later with `LOCAL` — the local side hanging up. No one had touched the
tablet: the only input lines in that window are the touchscreen powering on with the display.

**An A/B the same evening confirms the association.** The launch was removed, the reverted build
installed, and the intercom rung again under the same locked-screen conditions:

| | with the launch, 22:41 | reverted, 22:49 | baselines, 22:02 and 22:23 |
|---|---|---|---|
| call screen launched | yes, once | **no** | no |
| disconnect cause | **`LOCAL`** | `REJECTED` | `REJECTED`, `REJECTED` |
| time to disconnect | **0.42 s** | 4.6 s | 12.5 s, 18.3 s |

`LOCAL` appears in exactly the run that launched the screen, and in none of the three that did not.
One trial per condition, so this is a strong association and not a proven mechanism.

**The likely mechanism, untested:** we launch off the *notification*, which the earlier captures
measured as arriving **175–886 ms ahead of the Telecom call** — here 44 ms ahead of `CREATED`. So
the screen came up before the call it belongs to existed, and Domonap, finding no call session,
hung up cleanly. If that is right, the fix is to trigger on the Telecom call rather than the
notification, or to wait for the call to register. Both are guesses until watched.

The `fullscreenIntent`/`android.answerIntent` shared `PendingIntentRecord` (`d42d046`) is *not*
implicated: the call went `LOCAL`-disconnected, never `SET_ACTIVE`, so nothing answered it.

**Where this leaves the panel:** the listener is read-only. `DomonapCalls` tracks notification keys
on the incoming and ongoing call channels and publishes only `Idle` or `Active`. It does not inspect
the full-screen intent, retain a call-start time or return a screen-launch decision. Polling pauses
while any tracked call key remains; no code launches or dismisses Domonap's screen.
A panel that shows nothing while the intercom rings is a poor wall panel; one that hangs up on
whoever is at the door is a broken intercom, and that trade is not close.

### What the panel did during the captures — unanswered, and why

Nothing observable. The listener bound at 22:00:30 and stayed bound (no disconnect, no rebind), but
**the panel emits no log line on this path**, and its process logged nothing during the call. The
panel was also not in the foreground — the launcher was — so there was no yield to see and no tab to
come back to. Whether polling paused and whether the panel restores its tab are **still
unconfirmed**; this run could not answer them, and confirming them needs either logging on that path
or a call raised while the panel is the foreground app.

### `REJECTED` says nothing about what happened

The first call was answered on another household phone; the second rang out with nobody answering.
**Both produced `DisconnectCause: REJECTED`** on the tablet, and both posted a missed-call
notification. So answered-elsewhere, declined-here and nobody-answered are **indistinguishable** on
this evidence. Nothing should be built on the disconnect cause, and "missed" on this panel does not
mean the door went unanswered.

**What the panel keys on** (`DomonapCalls`): package `com.domonap.app` plus channel id
`telecom_incoming_channel3` or `telecom_ongoing_channel3`. The capture says this is right for
detecting the ring — the very first post is already on `telecom_incoming_channel3` — and that the
missed-call notification correctly does not trigger it. The ongoing-channel branch stays untested.

## Recorded on the tablet — the app forces landscape at runtime (2026-08-31)

Raised because the panel's owner reported the app opening upright and then flipping to landscape a
moment later. That "opens portrait, then turns" is the fingerprint of a runtime orientation request,
not a manifest one, and it is what the tablet shows. Same device, `versionCode=9850` unchanged.

**The live activity asks for landscape.** With the app running, `dumpsys activity activities` on its
`ActivityRecord`:

```
* Hist #0: ActivityRecord{… com.domonap.app/com.domonap.authorization.AuthorizationActivity}
    mOrientation=SCREEN_ORIENTATION_LANDSCAPE
    configChanges=0x3
```

**And the manifest still declares none.** Re-dumped the same day from the installed APK:
`aapt2 dump xmltree base.apk --file AndroidManifest.xml | grep -c screenOrientation` → **0**.

An activity whose `mOrientation` is `SCREEN_ORIENTATION_LANDSCAPE` while the manifest sets no
`screenOrientation` can only have got there one way: **`setRequestedOrientation()` at runtime.** The
method name is present in all three dex files (`strings classes*.dex | grep setRequestedOrientation`
→ 1 hit each). The call site was not decompiled; the `mOrientation` reading is the direct evidence
and it does not need one.

This adds a **third case** to the diagnosis below, which had only ever listed two — manifest, or
tablet rotation lock — and had ruled the manifest out on a manifest dump. A manifest dump cannot see
a runtime call. That is the hole.

Two things drifted on the device at the same time, and only the first is Domonap's doing:

| | recorded design | read 2026-08-31 |
|---|---|---|
| `wm get-ignore-orientation-request` | `false` | `false` → **set to `true`** |
| `accelerometer_rotation` | `0` (docs/ui.md) | **`1` — auto-rotate back on** |
| `user_rotation` | `0` (portrait) | `0` |
| `mUserRotationMode` | locked | **`USER_ROTATION_FREE`** |

docs/ui.md predicted exactly this: "a settings reset puts landscape back". Auto-rotate had been
turned back on at some point between then and now.

**The fix applied: `adb shell wm set-ignore-orientation-request true`.** Accepted on this Samsung
Android 13 build — `wm get-ignore-orientation-request` reads back `true for displayId=0`. It works at
the display level, so it overrides a runtime `setRequestedOrientation()` just as it would a manifest
one; Domonap keeps asking for landscape (`mOrientation` is unchanged) and the display stops
listening. The app gets letterboxed upright instead.

**On whether it survives a reboot, there is now evidence against the guess below.**
`/data/system/display_settings.xml` — where WindowManager persists per-display settings — has an
mtime of the exact minute the command was run, so the setting **is written to disk** rather than held
in memory. The file is `system:system 0600` and unreadable without root, and no reboot has been done
since, so this is an inference from the write, not a measured reboot. Worth a real reboot test before
anyone relies on it.

**Not fixable from our side, and this is the point.** Nothing in the panel can change what another
app's activity requests. There is no API for it, by design. Every lever is on the device — the `wm`
flag above, a per-app compat override, or the platform growing up (fixes A–D below). No code in this
repo changes to fix this, and a build that claimed to would be lying.

### The letterbox bars are large, and on this build they cannot be made smaller

Measured the same day, with the app in front: `mLetterboxInsets=[0,729][0,831]`, app window
`mBounds=Rect(0, 729 - 1600, 1729)`. So Domonap gets a **1600×1000 px band and 1560 px of bars** —
**39 % of the glass**, 729 above and 831 below, on a dark `#161c20`.

That is arithmetic, not a misconfiguration. The display is 1600×2560 (ratio 1.6); a landscape window
that is not allowed to rotate gets the display's ratio inverted, 1600 ÷ 1.6 = **1000**. Any
landscape-locked app shown upright on this screen lands on exactly those numbers.

Shrinking the bars means letting the app lay out *portrait*, which means defeating its
`setRequestedOrientation()`. Every mechanism for that was tried on 2026-08-31 and **none exists on
this build**:

| lever | result |
|---|---|
| `am compat enable OVERRIDE_ENABLE_COMPAT_IGNORE_REQUESTED_ORIENTATION` | `Unknown or invalid change` — Android 14+ |
| `wm set-letterbox-style --aspectRatio …` | `Unknown command` — not in this One UI 5 build |
| `device_config list window_manager` letterbox keys | none |
| Samsung `CustomLetterboxConfiguration` | cosmetic only: `CornersRadius=32, BlurRadius=66`, wallpaper hiding — no size control |
| `OVERRIDE_MIN_ASPECT_RATIO*`, `FORCE_RESIZE_APP` | present, but all constrain a window *further* |

**So on Android 13 the choice is binary:** upright with 61 % of the screen as bars (flag on), or
filling the screen with the tablet rotated to landscape (flag off). There is no third state on this
OS, and — see [the tablet cannot be updated](#the-tablet-cannot-be-updated-and-that-closes-fixes-b-and-c) —
**there is no Samsung update that creates one.**

### The tablet cannot be updated, and that closes fixes B and C

Checked 2026-08-31, because both B and C are written below as "wait for the platform". **For this
tablet there is nothing to wait for.**

The Galaxy Tab S7 (SM-T875) launched on Android 10 under Samsung's *three* OS-upgrade policy, so its
last major version is **Android 13 / One UI 5.1.1** — it never got Android 14, and the four-upgrade
commitment postdates it. The device agrees: `ro.build.version.oneui=50101`, build date 2024-08-02,
firmware `T875XXS8DXH1`, and a **security patch of 2024-08-01 — two years stale**. Nothing has
arrived in two years because nothing is coming.

So:

- **Fix B needs Android 14** and Samsung will never ship it here. Closed permanently, not "until the
  tablet is upgraded".
- **Fix C** — "a free fix the day the tablet is upgraded" — is **not free and not coming** by the
  official route, for the same reason.

The only route to either is a **custom ROM**. LineageOS officially supports this exact codename
(`gts7l`, install instructions gated on the model being exactly SM-T875), currently on **23.2 —
Android 16**. That is precisely fix C's condition: Android 16 ignores orientation restrictions by
default on displays with sw ≥ 600 dp, this display is sw 752 dp, and Domonap targets SDK 36. On that
ROM the bars would go away with no `wm` flag at all.

**It is not recommended, and the reason is specific to this panel, not general caution.**
`docs/domonap.md` records that Domonap receives pushes over **both FCM and SignalR** — and FCM needs
Google Play Services, which LineageOS does not ship. A ROM without GApps risks the intercom call
never arriving, which is the one thing on this panel that must not break. Flashing also wipes the
tablet (re-installing the panel, re-granting notification access, re-authorising Yandex/Aqara/Tuya,
signing Domonap back in), trips Knox irreversibly, and puts a door-answering wall panel that reboots
unattended on weekly community builds.

The honest trade: the ROM fixes the letterbox **and** a two-year-old security patch level, at the
cost of the call path's only push transport being unverified. Nobody has tested Domonap on
LineageOS. Do not treat it as a plan until someone has.

**Which activities force landscape:** both that have been seen — `.ui.main.MainActivity` and
`com.domonap.authorization.AuthorizationActivity`, each `SCREEN_ORIENTATION_LANDSCAPE`. For contrast,
on the same tablet `ru.domovoy/.MainActivity` and the Samsung launcher are `UNSPECIFIED` and Xiaomi
is `USER` — **Domonap is the only app here that forces the display around.**
`IncomingDomofonCallActivity` has still never launched, so whether the *call* screen is letterboxed
the same way is unmeasured; given the other two, expect it is.

**Noticed while doing this and unrelated to orientation: the app was signed out.** Launching it
resolved to `com.domonap.authorization.AuthorizationActivity`, not `.ui.main.MainActivity`. Per the
launcher-tile section above, a signed-out Domonap posts no incoming-call notification and the panel
cannot tell that apart from an intercom nobody rang — so the call takeover is dead until someone
signs back in on the tablet.

## Verified — as facts about the public record, not about the API

**Official developer API: none.** No developer portal, no API docs, no published terms. Domonap
is a resident-facing service (door release, video call from the panel, guest keys, building chat,
news); everything runs through the mobile app. There is no web дверь-open either.

**Auth model, as far as anyone outside can tell:** by phone number registered in the app. There is
no client registration, no OAuth, no key to obtain — which also means no cost, and no permission.

**What the community integration `svmironov/domonap_intercom` says** (HA custom component,
installed via HACS; author states it is "никак не связано и не одобрено ООО «ДОМОНАП»"):

- Hosts: `https://api.domonap.ru` (API), `https://hls.domonap.ru` (video), `https://s3-api.domonap.ru`
  (photos, avatars).
- One endpoint is named explicitly: `client-api/CallLog/GetCallLogs` — the call history, which is
  also where the caller's `photoUrl` comes from ("получает исходный photoUrl так же, как приложение
  Domonap").
- Video: HLS at `https://hls.domonap.ru/{doorId}/index.m3u8`, and a WebRTC/WHEP session. The
  integration runs a **local WHEP proxy inside HA** — `/api/domonap/webrtc_proxy/<secret>/<camera_id>/whep`
  — which "сам обновляет токен и проксирует WebRTC-сессию", so go2rtc can connect without
  authenticating to Domonap. Note those proxy paths are Home Assistant's, not Domonap's.
- It raises a `domonap_incoming_call` event carrying door id, address and video URLs.
- Stated limitation: **"Существует ограничение на одновременное использование одного номера
  телефона в приложении Domonap и интеграции HA"** — one phone number cannot be used in the app and
  in a second client at the same time. This is the single most consequential fact for us, see below.

**The Android app** is `com.domonap.app` (RuStore listing), minimum Android 7.

## Inferred / explicitly unverified

- **How the HA integration detects a call is unknown.** The README does not say. Secondary
  write-ups claim it polls `GetCallLogs`, which fits `GetCallLogs` being the only endpoint named —
  but polling a call *log* means the call is noticed after it has started ringing, and for a
  takeover screen that latency is the whole feature. Not our path, but worth knowing if we ever
  reconsider.
- The real app almost certainly gets an FCM push for the call. We cannot subscribe to it — FCM
  goes to the app registered with Domonap's sender — but we do not need to: the notification the
  app raises in response is readable, and arrives at the same moment.
- Door release endpoint: **not documented anywhere I found.** The integration opens doors; the path
  is not published. Do not guess it.
- Token lifetime, refresh mechanism, SMS-code step: unknown.
- Legality/ToS: replaying a private mobile API is likely against the user agreement. For a resident
  controlling their own door in their own flat this is a personal risk decision, not a technical
  one. Asking Domonap support whether an API exists costs one email and is the only path that ends
  with something supportable.

### How the panel handles a call

**The Domonap app owns the call screen.** It stays installed and logged in. Our panel does not call
`api.domonap.ru` at all, so none of the unverified endpoints above become load-bearing, there is no
ToS question, and the one-phone-number limitation never bites — the app remains the only client.

**Corrected by the 2026-08-16 capture:** "its own full-screen UI takes over" is not what happens on
an awake, unlocked tablet. The call screen did not launch at all; the call arrived as a heads-up
banner over the foreground app, with the full-screen intent present on the notification and unused.
Whether it takes over when the tablet is locked is still unverified. See
[a real incoming call](#recorded-on-the-tablet--a-real-incoming-call-2026-08-16).

Our side is a **notification listener**. With notification access granted, it tracks Domonap's
incoming and ongoing notification keys. The panel pauses polling and closes an open device sheet
while a call is active; removing the final tracked key resumes polling. It does not launch an intent
or alter audio. A launcher tile opens the app on purpose.

What the extras actually carry, now that they are recorded: the **door** (building, entrance, floor,
flat range) in `android.title`, a constant `"Входящий вызов"` in `android.text`, and an
`android.callPerson` whose contents `dumpsys` will not show. There is **no caller name** in the
record; a photo is unconfirmed.

### The launcher tile (shipped)

"Домофон", in the **Коридор** — the intercom is answered at the front door, which is the room the
panel hangs in, so it is the first section on the wall. It opens `com.domonap.app` and nothing
else: no `api.domonap.ru` call, no endpoint from the unverified list above becomes load-bearing.

The tile is the *deliberate* direction — looking at the call log, or letting someone in before they
ring. It is not the call path: the takeover is Domonap's own screen, arrives on its own and is
untouched by this.

It shows **no state and no age**, unlike every other tile on the panel. Nothing polls it, nothing
about the intercom is read on it, so there is nothing to be stale; the line under the name says
`opens the app · no state to read`. If the app is not installed the tile refuses the tap and says
`not installed · com.domonap.app` instead of swallowing it.

The package is verified — read off the tablet, above. The manifest declares
`<queries><package android:name="com.domonap.app" /></queries>`: targeting API 30+, a package we do
not name is invisible to `getLaunchIntentForPackage` and the tile would read "not installed" on a
tablet that plainly has the app.

**Verified end to end on the tablet, 2026-08-15.** `versionCode=9850` unchanged, the launcher
intent resolves to `com.domonap.app/.ui.main.MainActivity`, the panel renders the tile in the
Коридор section after that room's lights —

```
Коридор
Споты в коридоре      on · never read
Трек в коридоре       on · never read
Акара в коридоре      on · 91 d ago
Домофон               opens the app · no state to read
```

— and tapping it brings Domonap to the foreground.

What came up was `com.domonap.authorization.AuthorizationActivity` — because the account was signed
out by hand at
the time of the check, not because a session had expired. **The app stays authorized on this
tablet**, which is what the call path above assumes.

One property that launch happens to demonstrate, and it is a real one: a Domonap that is not signed
in posts no incoming-call notification, and the panel cannot tell that apart from an intercom
nobody has rung. That is inherent to keying on notifications rather than anything to fix here — it
is only worth knowing when the takeover is next tested and nothing happens.

This rested on one unverified assumption: **that Domonap posts a notification we can see**, rather
than only firing a full-screen intent. **Answered on 2026-08-16: it posts one, and it is the earlier
signal** — on `telecom_incoming_channel3`, 886 ms before Telecom registers the call. The full-screen
intent is on the record but went unused on an awake tablet. The assumption the call path rests on
holds.

Two caveats: notification access is a user-granted toggle in Settings plus a manifest service, both
"ask first" under AGENTS.md; and notification listeners are known to need rebinding after some
reboots, which matters on a tablet that reboots unattended.

Verified on the tablet on 2026-08-15: with `android:exported="true"` guarded by
`android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"`, the service resolves
(`cmd package query-services -a android.service.notification.NotificationListenerService`) and, once
the toggle is granted, the system binds it —

```
Live notification listeners:
  ComponentInfo{ru.domovoy/ru.domovoy.integrations.domonap.DomonapCallListener} (user 0)
```

The process stays up with no exception, so `onListenerConnected` and its `activeNotifications`
replay are good on this device.

**Reboot, measured on 2026-08-15 — the listener comes back on its own, but only after unlock.**

| time | state |
|---|---|
| 16:48:42 | `adb reboot` |
| 16:50:13 | `sys.boot_completed=1` |
| still locked | `strongAuthRequired=0x1` (required after boot), our process **not running**, listener **not bound**, grant intact |
| 16:50:51 | tablet unlocked by hand |
| ≤ 7 s later | process started and listener **bound**, no app launch, no user action beyond the unlock |

So nobody has to open the panel after a reboot — but **the credential lock screen gates it**. This
tablet requires a PIN, so between an unattended reboot and someone physically unlocking it, the
intercom takeover is dead: no listener, no yielding, and the call screen is Domonap's problem alone.
For a panel whose whole premise is that the tablet "reboots unattended", that is the gap to close.

Two candidate fixes, **neither verified**: drop the credential lock so storage unlocks at boot (a
security decision, not a technical one), or try `android:directBootAware="true"` on the listener —
Domonap's own `TelephonyService` sets it. Whether the framework will bind a notification listener
before user unlock at all is unknown and needs testing before anyone relies on it.

What the reboot did *not* exercise is `requestRebind` itself: the process died with the reboot, so
`onListenerDisconnected` never ran. That path was seen once, when notification access was revoked
by hand — the listener disconnected and correctly stayed down, `requestRebind` not being able to
override a withdrawn grant, which is the behaviour we want.

Rejected: our panel logging in and rendering the call itself. It would fix the orientation problem
below, but it rests entirely on an unverified private API, and if the one-session-per-number limit
is real it would force the Domonap app off the tablet.

## Orientation: the app is landscape, the tablet hangs portrait

### Diagnose before fixing — these are three different problems

1. **The tablet is rotation-locked to landscape.** Then it is a device setting and nothing to do
   with Domonap.
2. **The app declares `android:screenOrientation="landscape"`.** Then no amount of rotation-locking
   helps — the app forces the display around. **Ruled out, twice:** the manifest contains no
   `screenOrientation` anywhere, on 2026-08-15 and again on 2026-08-31.
3. **The app calls `setRequestedOrientation(LANDSCAPE)` at runtime.** Same effect as case 2 and
   **invisible to a manifest dump** — which is why ruling case 2 out was once mistaken for ruling the
   app out entirely. **This is the actual cause, confirmed 2026-08-31:** the live `ActivityRecord`
   reads `mOrientation=SCREEN_ORIENTATION_LANDSCAPE` against a manifest that declares none. See
   [the app forces landscape at runtime](#recorded-on-the-tablet--the-app-forces-landscape-at-runtime-2026-08-31).

Tell them apart — and note the manifest alone cannot, which is the trap: read the **live** request
with `adb shell dumpsys activity activities | grep -A1 mOrientation=` while the app is in front, and
compare it against `aapt2 dump xmltree base.apk --file AndroidManifest.xml | grep screenOrientation`
on the pulled APK. Manifest silent + `ActivityRecord` landscape ⇒ case 3. The visible tell from the
wall is timing: case 2 is landscape from the first frame, case 3 opens upright and flips.

### Fixes, best first

**A. Make the display ignore orientation requests.** A display-level switch:

```bash
adb shell wm set-ignore-orientation-request true
```

(`-d 0` targets the built-in display; `adb shell wm get-ignore-orientation-request` reads it back.)
The app then gets **letterboxed** — a landscape-shaped window drawn upright inside the portrait
screen, with bars above and below. Readable while the tablet hangs vertically, which is what we
want; the app just doesn't fill the glass. **Applied and read back on the tablet on 2026-08-31**
(`true for displayId=0`), so the command is no longer second-hand: it is accepted on this Samsung
Android 13 build. Being display-level, it beats case 3 as well as case 2 — it does not care whether
the request came from the manifest or from `setRequestedOrientation()`.
Caveats: it affects **every** app on that display — harmless here, since our panel is portrait by
design. On surviving a reboot the earlier guess here was "very likely not"; the 2026-08-31 check
found `/data/system/display_settings.xml` rewritten at the moment the command ran, so it is
**persisted to disk** and probably does survive. Nobody has actually rebooted and re-read it —
do that before relying on it, because AGENTS.md says the tablet reboots unattended.

**B. Per-app compat override.** Android documents exactly two relevant ones:

```bash
adb shell am compat enable OVERRIDE_ENABLE_COMPAT_IGNORE_REQUESTED_ORIENTATION com.domonap.app
adb shell am compat enable OVERRIDE_ENABLE_COMPAT_IGNORE_ORIENTATION_REQUEST_WHEN_LOOP_DETECTED com.domonap.app
```

Verified from the Android docs, including that "the commands only temporarily apply or remove the
override" — so this too resets. Widely reported (not in the docs) to be refused for non-debuggable
release apps on retail builds.

**Tried on the tablet 2026-08-31: it does not exist on this build.**

```
$ adb shell am compat enable OVERRIDE_ENABLE_COMPAT_IGNORE_REQUESTED_ORIENTATION com.domonap.app
Unknown or invalid change: 'OVERRIDE_ENABLE_COMPAT_IGNORE_REQUESTED_ORIENTATION'.
```

Not "refused for a release app" — **absent**. The change landed in Android 14; this tablet is
Android 13 (`T875XXS8DXH1`, API 33). The full set of orientation/aspect changes `dumpsys
platform_compat` knows here is `OVERRIDE_MIN_ASPECT_RATIO{,_MEDIUM,_LARGE,_PORTRAIT_ONLY}`,
`FORCE_RESIZE_APP` and `FORCE_NON_RESIZE_APP` — every one of them *constrains* a window further, so
none is a way out of a fixed-orientation letterbox. B is unavailable until the tablet is on 14.

**C. Wait for the platform, or check the tablet's own settings.** Verified from the Android docs:
Android 16 (API 36) already ignores orientation restrictions by default on displays with smallest
width ≥ 600dp, and Android 17 (API 37) ignores `android:screenOrientation`, `resizableActivity`,
`minAspectRatio`, `maxAspectRatio`, `setRequestedOrientation()` and `getRequestedOrientation()`
outright on sw > 600dp — but **only for apps targeting that SDK**. Domonap in fact targets SDK 36
and this display is sw ≈ 753 dp, so both conditions are already met on the *app* side — what is
missing is the platform: the tablet runs Android 13. This was written as "a free fix the day the
tablet is upgraded". **It is not: the tablet cannot be upgraded** — Android 13 is its last Samsung
version, see [the tablet cannot be updated](#the-tablet-cannot-be-updated-and-that-closes-fixes-b-and-c).
C is reachable only via a custom ROM, with the FCM caveat recorded there. What *is* worth two minutes: many large-screen
builds expose a per-app **aspect ratio / full screen** item under Settings → Apps → Domonap. If this
tablet has it, that is fix A with no adb at all.

**D. Rotation lock, for case 1 only.** `settings put system accelerometer_rotation 0` then
`settings put system user_rotation 0` (0 = portrait). Second-hand, and useless if the app forces
landscape.

**Recommendation:** A, which is applied as of 2026-08-31 and confirmed to take on this tablet.
Accept letterboxed landscape for the duration of a call. Note D is *not* a substitute now that case
3 is the known cause — a rotation lock does not stop an app that asks the display to turn — though
restoring it is still worth doing on its own account, since `accelerometer_rotation` had drifted back
to `1` against what docs/ui.md specifies. Rendering the call ourselves would sidestep all of this,
and is rejected above for reasons that have nothing to do with layout.

## Open questions

Closed by the two captures of 2026-08-16: what the notification contains; that it is updated in
place, same key, both times; that it is the earlier signal, both times; that the call screen does
**not** take over, awake or locked; and that the disconnect cause is uninformative. Still open:

- **The answered-on-the-tablet path.** `telecom_ongoing_channel3` was never posted to in either
  capture — one call was answered elsewhere, the other rang out. Whether that channel is used at
  all, and what the notification does on answer, needs someone to tap `Ответить` **on the tablet**.
- **What `android.callPerson` carries.** `dumpsys` prints it as an object hash. Reading it needs the
  listener, not adb — and it is the only place a caller name or photo could still be hiding.
- **Does the panel yield?** Not observable in either run: the panel emits no log line on this path,
  and it was not the foreground app. Answering it needs logging on that path, or a call raised while
  the panel is foreground. Note the panel is **not** the HOME app on this tablet (`Role: ru.domovoy
  not qualified for android.app.role.HOME`), so there is nothing that returns to it automatically —
  including after the call screen the panel now opens is dismissed.
- **Why does launching the call screen ourselves end the call?** It does — measured, and A/B'd
  against a reverted build the same evening. The timing hypothesis (the screen goes up before
  Telecom has registered the call) is untested. Until somebody tests it, the panel does not launch
  anything; see [tried, and withdrawn](#sending-the-full-screen-intent-ourselves--tried-and-withdrawn-2026-08-16-2241).
- **Is there any signal that fires *after* the call is registered?** Telecom's own call state is the
  obvious candidate and the panel cannot see it without becoming an `InCallService`, which is a much
  larger commitment than a notification listener. Worth pricing before another attempt.
- Does the call screen come up portrait? Still untested — it has never come up. It can be reached by
  tapping the notification, which would answer this. What *is* now known is that the app forces
  landscape at runtime and that `wm set-ignore-orientation-request true` is applied on the tablet, so
  the expectation is a letterboxed upright call screen; nobody has seen one.
- **Does the `wm` flag survive a reboot?** Inferred yes from `display_settings.xml` being written,
  never measured. One reboot answers it, and the answer decides whether the orientation fix holds on
  a tablet that reboots unattended.
- Does Domonap have any official/partner API? (One email to support.)

## Sources

- [svmironov/domonap_intercom](https://github.com/svmironov/domonap_intercom) — unofficial HA integration
- [Domonap](https://domonap.ru/) — service description
- [Domonap in RuStore](https://www.rustore.ru/catalog/app/com.domonap.app) — package name, min Android
- [Device compatibility mode](https://developer.android.com/guide/practices/device-compatibility-mode) — compat overrides
- [Android 17: restrictions on orientation and resizability are ignored](https://developer.android.com/about/versions/17/changes/ff-restrictions-ignored)
- [Behavior changes: apps targeting Android 16+](https://developer.android.com/about/versions/16/behavior-changes-16)

## Recorded responses

No HTTP response — the panel calls nothing. What has been read off the device is in
[Recorded on the tablet](#recorded-on-the-tablet-2026-08-15), and the incoming-call notification
record — captured 2026-08-16 — is in
[a real incoming call](#recorded-on-the-tablet--a-real-incoming-call-2026-08-16). The door address
and the phone handle it contains are redacted there, per AGENTS.md.
