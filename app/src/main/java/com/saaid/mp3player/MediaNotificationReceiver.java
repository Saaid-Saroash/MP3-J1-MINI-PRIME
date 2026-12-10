package com.saaid.mp3player;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Handles notification transport buttons without opening or bringing the Activity
 * to the foreground. The active player receives the action on its main thread.
 */
public class MediaNotificationReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        MainActivity.dispatchNotificationAction(intent.getAction());
    }
}
