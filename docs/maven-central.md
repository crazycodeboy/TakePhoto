# Preparing a Maven Central deployment

This maintainer task creates a signed ZIP locally. For 5.0.0 use the
[Android setup guide](android-build.md). Keep that version tied to its
Git tag. Later fixes need a new version.

## Prepare the build

1. Confirm access to the [Portal namespace](https://central.sonatype.org/register/namespace/)
   `com.geekailab`. Check the candidate version against Git tags and Central.
2. Use a reviewed checkout with JDK 17 and the Android SDK.
3. Select a signing key with `gpg --list-secret-keys`. Verify the fingerprint
   and check [public key availability](https://central.sonatype.org/publish/requirements/gpg/)
   before uploading. Keep private keys and passphrases out of the repository.

PowerShell example for a local rehearsal with GnuPG and pinentry

```powershell
$version = '5.0.1-localtest'
$fingerprint = Read-Host 'Full GnuPG signing key fingerprint'
if ($fingerprint -notmatch '^[0-9a-fA-F]{40}$') { throw 'Expected a v4 fingerprint' }
.\gradlew.bat --no-daemon --no-configuration-cache '-PtakePhotoCentral=true' "-PtakePhotoVersion=$version" "-Psigning.gnupg.keyName=$fingerprint" :takephoto_library:clean :takephoto_library:centralBundle
if ($LASTEXITCODE -ne 0) { throw 'Build failed. Discard any previous ZIP.' }
```

Alternatively, omit the GnuPG property and inject an ASCII-armored key
and passphrase into `TAKEPHOTO_SIGNING_KEY` and `TAKEPHOTO_SIGNING_PASSWORD`
from a secret manager for the build process only. Avoid debug logs and
configuration caching. No Central token is needed. Run the ordinary
`quickstartBundle` separately without the Central flag.

## Verify and deploy

1. Extract `takephoto_library/build/distributions/takephoto-<version>-central.zip`
   into an empty directory. Check that the root path is
   `com/geekailab/takephoto/<version>/`. Inspect the AAR, POM, Gradle
   module metadata, sources and Javadoc against the
   [Central requirements](https://central.sonatype.org/publish/requirements/).
   For each file, run `gpg --verify <file>.asc <file>`, compare fingerprints
   and check the MD5, SHA-1, SHA-256 and SHA-512 digests.
2. Extract the ZIP into `takephoto-repo/` in a separate copy of
   `examples/quickstart`. Set the dependency to the candidate version and
   build debug and release. Never upload rehearsal builds.
3. For a release, repeat with the approved version and signing identity.
   Follow the [Portal upload guide](https://central.sonatype.org/publish/publish-portal-upload/).
   Review validation results and coordinates before clicking Publish.
   Drop incorrect deployments. Published versions are immutable.
4. After publication, run the [Central-only sample check](../examples/quickstart/README.md)
   with `-PtakePhotoFromCentral=true --refresh-dependencies` to skip the local repository.
   Update installation instructions once dependency resolution succeeds.
