# Orion TEST signing key (public, not secret)

`orion-test.jks` (alias `orion-test`, password `orion-test`) signs CI **test** APKs when the repository has no
`ORION_KEYSTORE_*` secrets. It exists only so a test build can update over the previous test build.

It is public, so anyone can sign an APK that Android treats as a valid update of an Orion *test* build.
Install test APKs only from this repository's releases. Real releases must use a private key supplied through
the `ORION_KEYSTORE_B64`, `ORION_KEYSTORE_PASSWORD`, `ORION_KEY_ALIAS` secrets, which take priority over this file.
Moving from this key to a private key needs one uninstall/reinstall.
