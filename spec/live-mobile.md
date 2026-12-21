# Live Mobile

The **Mobile** sidebar entry opens **Live Mobile**. The
[a13n-go plugin](README.md) operates the same Android device that hosts
Harness UI. Ordinary owner WebUI conversations receive six mobile tools.
Guest, bot, scheduled, child and unrelated realtime runs receive no Mobile
attachment. The owner can also start a dedicated realtime session.

## Live session

The plugin reuses [Live Computer](https://github.com/converge-ai-labs/agent-foundation/blob/main/spec/a13n-harness-ui/17-live-computer.md)
model selection, credential resolution and the Harness Live loop. It builds
a dedicated agent with only the mobile plugin. Observations come from
on-demand accessibility snapshots. There is no desktop environment,
continuous video or screen recording.

The owner WebUI uses the HUI App SDK to list eligible models at
`GET /api/apps/a13n-go/models` and connect to `/api/apps/a13n-go/live`
over WebSocket. One ephemeral session can run at a time for up to 180
seconds. Send `{"model":"<resource id>"}` within ten seconds. After
`ready`, send `{"type":"text","text":"..."}` or binary signed 16-bit
little-endian mono PCM at the reported `rate` in Hz, up to 16384 bytes per
frame in a non-voice session. The page displays available transcripts, tool names and responses.
Sending `{"type":"stop"}` or disconnecting ends the run and releases
sharing. Returning to Go ends sharing but leaves Live available for another
request. A new app launch requires another approval.

## Native voice

The owner chooses Voice in the foreground. The initial message includes
`"voice":true`. The model must support audio output. Android requires a
native confirmation for each session, microphone permission and an enabled
notification channel. A non-exported microphone foreground service keeps
capture active across app switches. Screen off, transport closure, the
notification action, End or the voice capsule stop button ends voice.
A phone grant has a separate lifetime. Returning to Go or letting a grant
expire removes the capsule while the voice notification stays active.

A dedicated connection on the same UID- and PID-checked local socket
carries the run ID and the model's input and output rates in its initial
JSON request. Android uses AudioRecord and AudioTrack for mono PCM16LE.
Each subsequent frame has a signed big-endian 32-bit byte count. Positive
counts carry PCM. Android reports muted (-1), listening (-2) or paused (-3). The page
sends `toggle_mic` to HUI, which sends a zero count to Android. Pause on the matching run also mutes capture. Resume restores the
previous microphone state. The page cannot unmute during a pause.
If the grant ends while paused, input stays muted until explicitly enabled.
Muted capture sends silence to preserve turn timing. The WebSocket rejects
binary input in voice mode. It receives mic state and transcripts, while
model audio flows over the native connection. The plugin does not persist
audio files.

## Authorization

Android service enablement and a Mobile session are separate. Only the user
can enable the service in Android settings. A request from a visible a13n Go
window names a target app. Android presents the resolved identity and explains
that visible content can reach the model. Only native approval opens the app.
One session covers one run, one target package and at most two minutes.
A non-focusable Android accessibility overlay shows the shared app.
The compact capsule offers only pause or resume. Expanding reveals the
red stop icon to the left of the main button. During a pending action,
the compact subtitle prompts the user to expand for review. Only the
expanded capsule shows the check mark in place of pause. Each button
exposes a localized accessibility label.

The compact capsule shows one line for the current state, latest tool
action or pending approval, and one for the app. Overflowing lines scroll
independently. Tap the text to toggle wrapping. Expanded text scrolls
vertically beyond one third of the screen height. Expanding a prompt
does not approve it. Only the check mark approves pending actions.
Completed typing actions display a generic label without the entered text.

![Capsule during control, pending review and expanded approval](images/live-mobile-capsule.png)

Each session starts at the top center. Drag the logo to dock the capsule at
any corner, the top or bottom center, or a chosen height on either side.
Tap the logo to switch edges. If a confirmation would cover the target, the
capsule temporarily moves to the opposite edge. A manual move overrides
this adjustment. The selected position lasts until the session ends.

Stop revokes access. Expiry, lock, service loss, runtime
shutdown or run completion also end access. No grant survives a restart.

| Tool | Effect |
| --- | --- |
| `mobile_open_app` | Request approval to launch one installed app by package name. |
| `mobile_snapshot` | Return a bounded view of visible, non-password nodes and available actions in the approved foreground app. |
| `mobile_tap` | Request a click on an actionable node from the latest snapshot. |
| `mobile_swipe` | Request forward or backward scrolling on a scrollable node. |
| `mobile_type` | Request text replacement in an editable node. |
| `mobile_key` | Request Android Back or end sharing and return to a13n Go. |

The native approval dialog offers Control as the primary choice and Guide as
a read-only alternative. The tool receives the chosen mode. Guide can inspect
the app and return to chat. Only Control may send input to the target.

Control automatically runs Back, scrolling, recognized navigation taps and
ordinary text entry. The Android host checks the current node against
`MobilePolicy`. Unknown or checkable buttons, payment, deletion and send
controls, and sensitive or unfamiliar field types require confirmation.
Password nodes are unavailable. Labels, field types and view IDs are
heuristics. An app can mislabel a control or react to a text change.

The capsule watches for Android outside-touch notifications without taking
focus or intercepting the underlying gesture. An outside touch or Pause
invalidates node IDs and suspends reads and actions. Resume allows a waiting
snapshot to proceed. An interrupted input fails without replay. The two-minute
deadline and the per-request socket timeout still apply while paused.
System gestures may not deliver an outside touch. Expand the capsule to stop.

The service rechecks the grant, unlocked state, foreground package and node at
dispatch. A new snapshot or attempted mutation invalidates previous node
references. Screen text is untrusted content. The user should select only
apps whose visible information they are willing to share.

## Outcomes

A rejected, expired or stale request performs no input. If the target is
still opening, the agent can request a fresh snapshot. Android accepting an
action does not establish its effect. Verify the next screen before reporting
success. A connection lost after dispatch leaves the outcome unknown. Never
replay an input automatically. Stop cancels pending approvals, but cannot
undo a dispatched action.

## Device checks

Choose Voice and route synthesized speech through the emulator microphone.
Confirm the foreground notification and model playback. Ask to stay in Clock,
pause and resume from the capsule and give a second command without opening Go.
Verify the actual foreground window and tool results independently of speech.
Check that ending voice releases the recorder and removes the notification.

Test binary audio input in a fresh non-voice Live connection. Stream a synthesized request
to inspect Stopwatch without starting it, followed by silence for turn
detection. Send no text command. Verify the tab change, zero elapsed time,
return to Go and model report. In a separate run, disconnect while the
capsule is visible and verify it disappears.

On an emulator with AOSP Clock installed, ask the agent to open
`com.android.deskclock`, switch to Stopwatch, inspect it, switch back to Clock
and return to chat. Choose Control once. Both tab changes must complete
without another prompt. In Guide, verify the first snapshot succeeds and
the first tap fails.

In Control, touch the app before a snapshot. Confirm Paused remains visible
until Resume. Request a tap on Start in Stopwatch. Expect a confirmation.
Expand the capsule and verify the check mark appears without triggering Start.
Collapse it, touch outside the capsule and resume. The stopwatch must remain stopped.
Repeat with Stop instead of Resume. Verify the overlay disappears and
disable the service after testing.
