LARES  |  Copyright (c) 2026 Yannie D. Forest. All rights reserved.
NO LICENCE IS GRANTED. See LICENCE.txt.

# A signing key of your own, for Lares on Fire tablets and Android

Android installs an update over an app only when both carry the same
signature. Until you give the cloud build a key, it signs each app with a key
made for that build alone, so a tablet must remove the Lares it has before it
installs the next one. A key that you make, and only you hold, ends that.

You make the key on your own computer. No one else should see it: not a chat,
not an assistant, not a repository.

**Before you begin.** The first app signed with your key still needs the old
Lares removed, once. Removing it also removes that tablet's sign-in and
choices, which are made again. From then on, each update installs over the one
before and keeps them.

## On a Mac, in Terminal

1. Make the key. Choose a long password when asked, and keep it in your
   password manager. It is asked for several times.

```bash
mkdir -p ~/Lares-key && cd ~/Lares-key && openssl req -x509 -newkey rsa:4096 -days 10000 -subj "/CN=Lares" -keyout key.pem -out cert.pem
```

```bash
openssl pkcs12 -export -name lares -inkey key.pem -in cert.pem -out lares-android.keystore && rm key.pem
```

2. Copy the key file, as text, to the clipboard.

```bash
base64 -i lares-android.keystore | pbcopy
```

3. On GitHub, in this repository, open **Settings**, then **Secrets and
   variables**, then **Actions**, and press **New repository secret** twice:
   * `LARES_ANDROID_KEYSTORE`: paste what you copied.
   * `LARES_ANDROID_PASSWORD`: the password you gave the key file.
4. Copy something else, so that the key leaves the clipboard. Keep
   `lares-android.keystore` and its password in two safe places. If either is
   lost, no later build can update the app you have installed.
5. Open **Actions**, then **Build Lares for Fire and Android**, then **Run
   workflow**. Its summary says *Signed with the owner's own key* and gives the
   fingerprint of its certificate, which stays the same from then on.

## How the build uses it

The first job builds the app and tries it on an emulator, and never sees your
key. A second job, which runs nothing but GitHub's own actions and the scripts
in this repository, signs the tested app with `tools/sign_with_own_key.sh` and
publishes it. GitHub hides secrets from pull requests that come from other
people's copies of the repository.

## What this does not do

GitHub holds the key as a secret, so anyone who can change this repository's
build files could use it. Keep the GitHub account behind a passkey or an
authenticator app.
