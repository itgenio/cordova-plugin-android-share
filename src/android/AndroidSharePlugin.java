package io.itgen.cordova.androidshare;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Base64;
import android.webkit.MimeTypeMap;

import androidx.core.content.FileProvider;

import org.apache.cordova.CallbackContext;
import org.apache.cordova.CordovaPlugin;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

public class AndroidSharePlugin extends CordovaPlugin {
  private static final String ACTION_SHARE = "share";
  private static final String FILES_DIR = "android-share";
  private static final String PROVIDER_SUFFIX = ".androidshare.provider";
  private static final String DEFAULT_FILE_NAME = "file";
  private static final String DEFAULT_TYPE = "*/*";
  private static final long OLD_SHARES_MAX_AGE_MS = 60 * 60 * 1000;
  private static final int REQUEST_CODE_SHARE = 1;

  private CallbackContext shareCallback;

  @Override
  public boolean execute(String action, JSONArray args, CallbackContext callbackContext) {
    if (!ACTION_SHARE.equals(action)) return false;

    synchronized (this) {
      if (shareCallback != null) {
        callbackContext.error("Share is already in progress");
        return true;
      }

      shareCallback = callbackContext;
    }

    JSONObject data = args.optJSONObject(0);

    cordova.getThreadPool().execute(() -> {
      try {
        Intent chooser = Intent.createChooser(buildShareIntent(data != null ? data : new JSONObject()), null);
        cordova.getActivity().runOnUiThread(() -> startChooser(chooser));
      } catch (Throwable e) {
        finishShare(e);
      }
    });

    return true;
  }

  @Override
  public void onActivityResult(int requestCode, int resultCode, Intent intent) {
    finishShare(null);
  }

  @Override
  public synchronized void onReset() {
    shareCallback = null;
  }

  private void startChooser(Intent chooser) {
    try {
      cordova.startActivityForResult(this, chooser, REQUEST_CODE_SHARE);
    } catch (Throwable e) {
      finishShare(e);
    }
  }

  private synchronized void finishShare(Throwable error) {
    if (shareCallback == null) return;

    if (error == null) {
      shareCallback.success();
    } else {
      shareCallback.error(error.getMessage() != null ? error.getMessage() : error.toString());
    }

    shareCallback = null;
  }

  private Intent buildShareIntent(JSONObject data) throws JSONException, IOException {
    String title = optText(data, "title");
    String text = joinLines(optText(data, "text"), optText(data, "url"));
    ArrayList<SharedFile> files = saveFiles(data.optJSONArray("files"));

    if (TextUtils.isEmpty(text) && files.isEmpty()) {
      throw new IllegalArgumentException("Nothing to share");
    }

    Intent intent = new Intent(files.size() > 1 ? Intent.ACTION_SEND_MULTIPLE : Intent.ACTION_SEND);
    intent.setType(files.isEmpty() ? "text/plain" : getCommonType(files));

    if (!TextUtils.isEmpty(title)) {
      intent.putExtra(Intent.EXTRA_SUBJECT, title);
      intent.putExtra(Intent.EXTRA_TITLE, title);
    }

    if (!TextUtils.isEmpty(text)) intent.putExtra(Intent.EXTRA_TEXT, text);

    if (files.isEmpty()) return intent;

    ArrayList<Uri> uris = new ArrayList<>();
    ClipData clipData = null;

    for (SharedFile file : files) {
      uris.add(file.uri);

      if (clipData == null) {
        clipData = ClipData.newRawUri(null, file.uri);
      } else {
        clipData.addItem(new ClipData.Item(file.uri));
      }
    }

    if (uris.size() == 1) {
      intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
    } else {
      intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
    }

    intent.setClipData(clipData);
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

    return intent;
  }

  private ArrayList<SharedFile> saveFiles(JSONArray filesData) throws JSONException, IOException {
    Context context = cordova.getContext();
    File rootDir = new File(context.getCacheDir(), FILES_DIR);
    deleteOldShares(rootDir);

    ArrayList<SharedFile> files = new ArrayList<>();
    if (filesData == null || filesData.length() == 0) return files;

    File shareDir = new File(rootDir, UUID.randomUUID().toString());
    String authority = context.getPackageName() + PROVIDER_SUFFIX;

    for (int i = 0; i < filesData.length(); i++) {
      JSONObject fileData = filesData.getJSONObject(i);
      File fileDir = new File(shareDir, String.valueOf(i));

      if (!fileDir.mkdirs()) {
        throw new IOException("Cannot create directory " + fileDir);
      }

      String name = getSafeFileName(optText(fileData, "name"));
      String type = getType(optText(fileData, "type"), name);
      File file = new File(fileDir, addExtension(name, type));

      try (FileOutputStream stream = new FileOutputStream(file)) {
        stream.write(Base64.decode(optText(fileData, "data"), Base64.DEFAULT));
      }

      files.add(new SharedFile(FileProvider.getUriForFile(context, authority, file), type));
    }

    return files;
  }

  private static void deleteOldShares(File rootDir) {
    File[] shareDirs = rootDir.listFiles();
    if (shareDirs == null) return;

    long minTime = System.currentTimeMillis() - OLD_SHARES_MAX_AGE_MS;

    for (File shareDir : shareDirs) {
      if (shareDir.lastModified() < minTime) deleteRecursively(shareDir);
    }
  }

  private static String getCommonType(ArrayList<SharedFile> files) {
    String type = files.get(0).type;
    String typeGroup = type.split("/")[0] + "/";

    for (SharedFile file : files) {
      if (!file.type.startsWith(typeGroup)) return "*/*";
      if (!file.type.equals(type)) type = typeGroup + "*";
    }

    return type;
  }

  private static String getSafeFileName(String name) {
    String fileName = new File(name).getName();

    if (fileName.isEmpty() || fileName.equals(".") || fileName.equals("..")) return DEFAULT_FILE_NAME;

    return fileName;
  }

  private static String getExtension(String fileName) {
    int dotIndex = fileName.lastIndexOf('.');

    return dotIndex > 0 ? fileName.substring(dotIndex + 1).toLowerCase(Locale.ROOT) : "";
  }

  private static String getType(String type, String fileName) {
    String normalizedType = Intent.normalizeMimeType(type);
    if (!TextUtils.isEmpty(normalizedType)) return normalizedType;

    String typeFromExtension = MimeTypeMap.getSingleton().getMimeTypeFromExtension(getExtension(fileName));

    return TextUtils.isEmpty(typeFromExtension) ? DEFAULT_TYPE : typeFromExtension;
  }

  private static String addExtension(String fileName, String type) {
    if (!getExtension(fileName).isEmpty()) return fileName;

    String extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(type);

    return TextUtils.isEmpty(extension) ? fileName : fileName + "." + extension;
  }

  private static String optText(JSONObject data, String key) {
    return data.isNull(key) ? "" : data.optString(key);
  }

  private static String joinLines(String first, String second) {
    if (TextUtils.isEmpty(first)) return second;
    if (TextUtils.isEmpty(second)) return first;

    return first + "\n" + second;
  }

  private static void deleteRecursively(File file) {
    File[] children = file.listFiles();

    if (children != null) {
      for (File child : children) {
        deleteRecursively(child);
      }
    }

    file.delete();
  }

  private static class SharedFile {
    final Uri uri;
    final String type;

    SharedFile(Uri uri, String type) {
      this.uri = uri;
      this.type = type;
    }
  }
}
