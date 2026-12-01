# Releasing

Android and Windows have independent versions and release drafts in `a-r-m-i-n/yariu`.
Push only the tag for the app you want to release:

| App | Tag | Files attached automatically |
| --- | --- | --- |
| Android | `android-v1.2.3` | `yariu-1.2.3.apk` and its SHA-256 checksum |
| Windows | `windows-v.1.2.3` | `Yariu-Windows-x64-v1.2.3.zip` |

The dot after `windows-v` is part of the tag. Plain `v1.2.3` tags no longer start a release.

- **The Android identity.** Yariu uses `io.github.a_r_m_i_n.yariu` and its own release key
  (alias `yariu`). Android needs the same package ID and signing key across Yariu releases.
  Both build paths below check the certificate against [docs/install.md](docs/install.md).
- **The Android asset name.** Use one `yariu-<version>.apk` per release so Obtainium can find it.
  Use MAJOR.MINOR.PATCH with minor and patch below 100. Android's `versionCode` is
  major×10000 + minor×100 + patch and must increase with each release.

Keep a protected backup of the Yariu release keystore (`yariu-release.p12`) and password.
Neither belongs in the repository.

## CI: `.github/workflows/release.yml`

Pushing a tag `android-v1.2.3`:

1. checks the tag is a release version and the four `YARIU_*` secrets are set, and stops there
   with an error saying which are missing if not, before building anything;
2. checks the Gradle wrapper jar against Gradle's published checksum, installs a fixed JDK
   (Temurin 21.0.13), platform `android-37.0` and build-tools 37.0.0;
3. runs `lintRelease` without the key in its environment;
4. decodes the keystore into the runner's temp folder, builds `assembleRelease` with it, then deletes it;
5. runs [tools/verify-apk.sh](tools/verify-apk.sh): apksigner must verify the APK, and its one signing
   certificate must be the one docs/install.md publishes, or the run fails;
6. creates a **draft** release `android-v1.2.3` with `yariu-1.2.3.apk` and `yariu-1.2.3.apk.sha256`.
   It includes the APK's SHA-256 and certificate, plus generated notes when a previous Android
   release exists. If a draft for the tag already exists, it keeps your notes and replaces the
   files. A release that is already published is never touched: the run fails instead.

Nothing is published automatically. You read the draft, then press **Publish**.

The secrets are only readable by the build job. Only the release job, which runs none of the
repository's code, can write to the repository. Actions are pinned to commit SHAs.

### Configure Android signing once

The new Yariu repository needs these four Actions secrets. `gh secret list --repo a-r-m-i-n/yariu`
shows the names but never the values. Run these commands with the Yariu keystore in the current
directory outside the checkout. The PKCS#12 store and key use the same password.

```bash
base64 < yariu-release.p12 | gh secret set YARIU_KEYSTORE --repo a-r-m-i-n/yariu
gh secret set YARIU_KEYSTORE_PASSWORD --repo a-r-m-i-n/yariu
gh secret set YARIU_KEY_PASSWORD --repo a-r-m-i-n/yariu
printf yariu | gh secret set YARIU_KEY_ALIAS --repo a-r-m-i-n/yariu
```

Then do a dry run: **Actions → Android release → Run workflow** (or `gh workflow run release.yml -f
version=0.0.1`). It builds, signs and checks the certificate, writes the APK's SHA-256 and
certificate in the run's summary, and creates no release. Without the secrets the same run builds
an unsigned `yariu-0.0.1-unsigned.apk` and says signing was skipped.

### Test build before a release

A dry run keeps its APK 3 days as the run's `release` artifact, signed with the release key, so it
installs over the released app. Give it the next version, so the phone takes it as an update:

```bash
gh workflow run release.yml -f version=1.2.4
gh run download "$(gh run list --workflow release.yml --limit 1 --json databaseId --jq '.[0].databaseId')" -n release
```

### Cut an Android release

```bash
git switch main && git pull
git tag android-v1.2.3 && git push origin android-v1.2.3
gh run watch "$(gh run list --workflow release.yml --limit 1 --json databaseId --jq '.[0].databaseId')"
```

Open the draft from the run summary and edit the notes there. Keep the `Yariu Android` title
prefix for Obtainium and publish with **Set as the latest release** checked.
A failed run can be rerun from Actions; it replaces the draft's Android files.

## CI: `.github/workflows/windows.yml`

```bash
git tag windows-v.1.2.3 && git push origin windows-v.1.2.3
```

The **Windows release** workflow builds the tagged commit with `windows/build.ps1 -PublishOnly`,
packages the self-contained x64 output (including `Yariu.exe` and `licenses/`), and attaches
the ZIP to a Windows-only draft. The executable is unsigned. Review the draft, then publish
it with **Set as the latest release** unchecked so GitHub's **Latest** still points at Android.
Normal Windows workflow runs produce an Actions artifact only.

## Android locally (fallback)

Use this when Actions is down or the secrets aren't set. Set `ANDROID_HOME` and put JDK 21 on
`PATH` for `apksigner`. Keep the keystore outside the repository. The build reads it only from
these variables:

```bash
read -rs PW
YARIU_KEYSTORE=/path/to/yariu-release.p12 YARIU_KEY_ALIAS=yariu \
  YARIU_KEYSTORE_PASSWORD="$PW" YARIU_KEY_PASSWORD="$PW" \
  ./gradlew --no-daemon -PversionName=1.2.3 assembleRelease
unset PW
```

Without the key, `assembleRelease` refuses rather than sign with the debug key.
`-PunsignedRelease` builds `app-release-unsigned.apk` instead, which nothing installs.

Name it, check the certificate, and publish it like CI does:

```bash
cp app/build/outputs/apk/release/app-release.apk yariu-1.2.3.apk
tools/verify-apk.sh yariu-1.2.3.apk             # fails unless signed with docs/install.md's certificate
shasum -a 256 yariu-1.2.3.apk > yariu-1.2.3.apk.sha256
git tag android-v1.2.3 && git push origin android-v1.2.3
gh release create android-v1.2.3 yariu-1.2.3.apk yariu-1.2.3.apk.sha256 --draft --verify-tag --latest --title "Yariu Android 1.2.3"
```

Once Actions runs on the repository, the tag push also starts release.yml. It finds your draft and
replaces its files with its own build of the same commit, signed with the same key.
