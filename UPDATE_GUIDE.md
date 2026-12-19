# CREATZ NEXT updates

CREATZ NEXT checks the latest published GitHub Release from Settings → App updates.
A release must include an APK asset for the in-app download link to appear.

## One-time signing setup

Configure these GitHub Actions repository secrets before publishing the first release:

- `CREATZ_KEYSTORE_BASE64`: base64-encoded Android signing keystore
- `CREATZ_KEYSTORE_PASSWORD`
- `CREATZ_KEY_ALIAS`
- `CREATZ_KEY_PASSWORD`

Keep the keystore and passwords private and backed up. Never commit them to the repository.
All update APKs must use the same application ID (`com.creatz.music`) and the same signing key.
The workflow intentionally fails tagged release builds if the persistent signing secrets are missing.
Preview builds use a temporary CI debug key and are not suitable for upgrading an installed release.

## Publish a release

1. Confirm the branch builds successfully.
2. Create and push a version tag such as `v0.1.1` from the intended release commit.
3. The Android workflow builds the APK with version name `0.1.1` and publishes it as a GitHub Release asset.
4. Users can check Settings → App updates and download the APK. Android displays its normal installation confirmation.

Use increasing version tags. Do not reuse a published tag.
