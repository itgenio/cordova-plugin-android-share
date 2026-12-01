# cordova-plugin-android-share

Opens the Android system share sheet for text, links and files.

Android only: on iOS the plugin is not installed (no native code, no JS), use `navigator.share` there.
The plugin does not replace `navigator.share`, it lives in its own namespace `cordova.plugins.androidShare`.

## Requirements

- cordova-android 12 or newer (AndroidX, `androidx.core.content.FileProvider`)
- No permissions are added to the app

## Install

Cordova:

```
cordova plugin add https://github.com/itgenio/cordova-plugin-android-share.git#<commit>
```

Meteor (`.meteor/cordova-plugins`):

```
cordova-plugin-android-share@https://github.com/itgenio/cordova-plugin-android-share.git#<commit>
```

## API

```js
await cordova.plugins.androidShare.share({ title, text, url, files });
```

Same shape as Web Share `navigator.share(data)`; all fields are optional, but there must be text, url or files.

- `text` and `url` are sent as `EXTRA_TEXT` (joined with a newline), `title` as `EXTRA_SUBJECT` and `EXTRA_TITLE`.
- `files` is an array of `File` objects. They are copied to the app cache and shared via `FileProvider`.
  Every share gets its own folder, so sharing several images in a row never replaces a file
  the receiving app may still be reading. Folders older than an hour are deleted on the next share.
- A file without an extension gets one from its MIME type (`story` + `image/png` → `story.png`),
  a file without a type gets it from the extension (`story.png` → `image/png`).
- Files pass through the Cordova bridge as base64, so the plugin is meant for images and other small files, not video.
- The promise resolves when the share sheet closes, whether the user picked an app or cancelled.
  Android does not report cancellation, so there is no `AbortError` like in Web Share.
- The promise rejects if there is nothing to share, a file cannot be saved, or another share is still in progress.

## Usage with Web Share

Prefer `navigator.share` where it exists (iOS, browsers) and fall back to the plugin in the Android app:

```js
async function share(data) {
  const hasFiles = Boolean(data.files?.length);

  if (navigator.share && (!hasFiles || navigator.canShare?.(data))) {
    return navigator.share(data);
  }

  const androidShare = window.cordova?.plugins?.androidShare;

  if (androidShare) {
    return androidShare.share(data);
  }

  throw new Error('Share is not supported');
}
```

Old app builds without the plugin hit the last branch, so keep a fallback there, e.g. copying the link to the clipboard.

## Implementation notes

- Files are written to `cacheDir/android-share/<uuid>/<index>/<name>` and exposed via a dedicated
  provider `${applicationId}.androidshare.provider` (`exported="false"`, `grantUriPermissions="true"`).
- One file is sent with `ACTION_SEND`, several with `ACTION_SEND_MULTIPLE`. The MIME type is the common type
  of all files (`image/png`, `image/*` or `*/*`).
- Read access is granted to the receiving app via `ClipData` and `FLAG_GRANT_READ_URI_PERMISSION`.

## License

[MIT](LICENSE)
