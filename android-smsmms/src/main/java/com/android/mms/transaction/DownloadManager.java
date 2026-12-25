
package com.android.mms.transaction;

import android.annotation.TargetApi;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.text.TextUtils;

import com.android.mms.MmsConfig;
import timber.log.Timber;

import com.klinker.android.send_message.BuildConfig;
import com.klinker.android.send_message.BroadcastUtils;
import com.klinker.android.send_message.MmsIntents;
import com.klinker.android.send_message.SmsManagerFactory;

import java.io.File;
import java.util.Collections;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In order to avoid downloading duplicate MMS.
 * We should manage to call SMSManager.downloadMultimediaMessage().
 */
public class DownloadManager {
    private static DownloadManager ourInstance = new DownloadManager();

    /** The locations being downloaded, until the worker that processes them is done */
    private static final Set<String> downloading = Collections.newSetFromMap(new ConcurrentHashMap<>());

    /** The locations received since the app started, which a carrier may announce again */
    private static final Set<String> downloaded = Collections.newSetFromMap(new ConcurrentHashMap<>());

    public static DownloadManager getInstance() {
        return ourInstance;
    }

    private DownloadManager() {

    }

    @TargetApi(Build.VERSION_CODES.LOLLIPOP)
    public void downloadMultimediaMessage(final Context context, final String location, Uri uri, int subscriptionId) {
        if (location == null || !downloading.add(location)) {
            if (BuildConfig.DEBUG) Timber.w("mms not downloaded: %s",
                    location == null ? "it names no place" : "it already is");
            return;
        }

        if (BuildConfig.DEBUG) Timber.v("asking Android to download the mms from %s on subscription %d",
                Uri.parse(location).getHost(), subscriptionId);
        final String fileName = "download." + Math.abs(new Random().nextLong()) + ".dat";
        File mDownloadFile = new File(context.getCacheDir(), fileName);
        Uri contentUri = (new Uri.Builder())
                .authority(context.getPackageName() + ".MmsFileProvider")
                .path(fileName)
                .scheme(ContentResolver.SCHEME_CONTENT)
                .build();

        // The result goes straight to the receiver the app declares, which Android starts or wakes
        // the app for. A receiver registered while the app runs, as this used to go through, is
        // held back from Android 14 on for as long as the app sits in the background, so a
        // downloaded message waited there until the app was opened again.
        Intent download = new Intent(MmsIntents.MMS_RECEIVED);
        BroadcastUtils.addClassName(context, download, MmsIntents.MMS_RECEIVED);
        download.putExtra(MmsIntents.EXTRA_FILE_PATH, mDownloadFile.getPath());
        download.putExtra(MmsIntents.EXTRA_LOCATION_URL, location);
        download.putExtra(MmsIntents.EXTRA_URI, uri);
        download.putExtra(MmsIntents.EXTRA_SUBSCRIPTION_ID, subscriptionId);
        // One pending intent per message being downloaded, so that two at once don't replace
        // each other: their intents differ only by their extras, which don't tell them apart
        final PendingIntent pendingIntent = PendingIntent.getBroadcast(
                context, location.hashCode(), download, PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        final SmsManager smsManager = SmsManagerFactory.createSmsManager(context, subscriptionId);

        Bundle configOverrides = new Bundle();
        String httpParams = MmsConfig.getHttpParams();
        if (!TextUtils.isEmpty(httpParams)) {
            configOverrides.putString(SmsManager.MMS_CONFIG_HTTP_PARAMS, httpParams);
        } else {
            // this doesn't seem to always work...
            // configOverrides = smsManager.getCarrierConfigValues();
        }

        grantUriPermission(context, contentUri);
        smsManager.downloadMultimediaMessage(context, location, contentUri, configOverrides, pendingIntent);
    }

    private void grantUriPermission(Context context, Uri contentUri) {
        context.grantUriPermission(context.getPackageName() + ".MmsFileProvider",
                contentUri,
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
    }

    public static void finishDownload(String location) {
        if (location != null) {
            downloading.remove(location);
        }
    }

    public static boolean isDownloading(String location) {
        return downloading.contains(location);
    }

    public static void setDownloaded(String location) {
        downloaded.add(location);
    }

    public static boolean isDownloaded(String location) {
        return downloaded.contains(location);
    }
}
