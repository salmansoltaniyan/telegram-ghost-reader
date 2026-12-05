# Telegram Reader 👻

A read-only Telegram client. It reads messages without marking them as read, so the sender does not get the second tick.

## How it works

It uses TDLib, Telegram's official client library, through the [`dev.g000sha256:tdl-coroutines`](https://github.com/g000sha256/tdl-coroutines) package. TDLib marks a message as read only after a call to `viewMessages` or `openChat`, and this app never makes those calls. It also sets the `online` option to `false`, so the app does not show the account as online.

## Building

GitHub Actions builds the APK on every push to `main` and publishes it ([.github/workflows/build.yml](.github/workflows/build.yml)):

- Each build is published as a new release (`v1.0.<run number>`) on the **Releases** page.
- In the app, **Check for update** (in the ⋮ menu, or at the bottom of the login screen) downloads the newest release and opens the installer. The first time, Android asks for permission to install apps from this app.
- To install new versions over old ones without logging in again, every build must be signed with the same key. Store that key, base64-encoded, in the repo secret `SIGNING_KEYSTORE_B64`. It is a debug keystore (password `android`, alias `androiddebugkey`).

You can also open the folder in Android Studio and run the app from there.

## Using it

1. On the first screen, enter the `api_id` and `api_hash` that you get from [my.telegram.org](https://my.telegram.org) → *API development tools*.
2. Log in with your phone number and the login code. If two-step verification is on, enter that password too.

To keep Telegram from distracting you, turn notifications fully off for the official Telegram app (Settings → Apps → Telegram → Notifications). This app sends no notifications.

## Limitations of this version

- Read only: you cannot send messages.
- Photos download automatically and open full screen with zoom. Videos and GIFs download when you tap them and play in the app. Voice notes and audio messages can be downloaded and played inline without marking them as listened. Documents show as a title.
- Chats automatically sync your Telegram folders (when configured) and can also be switched in the ⋮ menu to built-in type tabs (`All`, `Private`, `Bots`, `Groups`, `Channels`), with search in both the chat list and inside chats.
- Edited or deleted messages refresh only when you open the chat again.
