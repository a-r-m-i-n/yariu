# State machines

Where Yariu keeps state that moves through steps and what moves it. A new step
goes into the type that holds the machine, not into a new flag beside it. The UX each one serves
is in the planning repo's spec/ux.md.

## Typed

| Machine | Type | States | Moved by |
|---|---|---|---|
| A dictation | `Dictation.State` | Idle, Listening, Finishing, Done, Error (with `canRetry`, its audio can be retried or discarded) | `Dictation.toggle`, `stop`, `retry`, `cancel`, `recover`, the session's result |
| Settings pages | `Page` stack (Home) | a stack of pages | push and Back |
| Test audio | `TestAudio.State` | Idle, Sending, Heard, Failed | `TestAudio.send` |

## Flags kept on purpose

These look like a machine spread over booleans, but the flags are read on different threads or
can hold together, so one enum would need a lock where there is none, or would lose states.

- `DictationSession`: its `Phase` (RECORDING, SENDING, REPORTED; a retry goes back to SENDING)
  lives under its lock, but `stopping` (polled by the recording thread, volatile) and
  `cancelled` (any point) stay beside it.
- `S3Stream`: `finished` and `ended`, set from its writer and reader threads.
- `Dictation`'s `session` beside its state: a retryable error always has a session with audio;
  the debug hooks (`fakeListening`, `fakeError`) run without one.
- `YariuApp` checks the microphone permission on startup, after the permission dialog and on resume.
  Once granted, the app remembers that onboarding is complete.
