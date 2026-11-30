# Install

Yariu needs Android 13 or later. Its package ID is `io.github.a_r_m_i_n.yariu`. It installs separately from Burble and starts with its own settings and pairings.

1. Once the first release is published, download `yariu-<version>.apk` from [Yariu Releases](https://github.com/a-r-m-i-n/yariu/releases), or add `https://github.com/a-r-m-i-n/yariu` to [Obtainium](https://github.com/ImranR98/Obtainium).
2. Open Yariu, tap **Allow microphone**, then turn on Yariu in Accessibility settings. Accessibility is the only way Android lets an app type into other apps.

## If Play Protect asks to scan the app

Play Protect hasn't seen a new release before, so it may recommend a scan. **Scan app** sends the APK to Google first. To skip the scan, tap **More details**, then **Install without scanning**.

## If Android blocks the accessibility switch

Android may block it for an app installed from a file. Yariu shows these steps when that happens:

1. In Accessibility settings, tap Yariu, then **Close**.
2. Open Yariu's App info, tap **⋮**, then **Allow restricted settings**.
3. Back in Accessibility settings, turn on Yariu.

## Check the APK

Every release is signed with this certificate. Check its SHA-256 with `apksigner verify --print-certs yariu-<version>.apk` or [AppVerifier](https://github.com/soupslurpr/AppVerifier):

```text
82:2F:29:E8:FD:CB:26:D1:93:28:D4:69:34:FE:23:9E:83:96:6C:0F:BC:38:AE:BB:21:70:AB:58:BA:F9:32:6F
```
