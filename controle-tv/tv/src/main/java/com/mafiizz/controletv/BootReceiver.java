package com.mafiizz.controletv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        try { c.startService(new Intent(c, WatchService.class)); } catch (Exception ignored) { }
    }
}
