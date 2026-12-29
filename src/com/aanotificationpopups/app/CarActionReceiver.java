package com.aanotificationpopups.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.core.app.RemoteInput;

/** Reply, Mark as read and dismiss, as Android Auto sends them back for a forwarded message. */
public class CarActionReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        String key = intent.getStringExtra(CarMessage.EXTRA_KEY);
        if (action == null || key == null) return;
        Forwarder f = Forwarder.get(context);
        switch (action) {
            case CarMessage.ACTION_REPLY: {
                Bundle results = RemoteInput.getResultsFromIntent(intent);
                CharSequence text = results != null ? results.getCharSequence(CarMessage.REPLY_KEY) : null;
                f.onReply(key, text);
                break;
            }
            case CarMessage.ACTION_READ:
                f.onMarkRead(key);
                break;
            case CarMessage.ACTION_DISMISS:
                f.onDismissed(key);
                break;
            default:
                break;
        }
    }
}
