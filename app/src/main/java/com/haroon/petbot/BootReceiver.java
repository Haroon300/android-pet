package com.haroon.petbot;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (!Prefs.b(c, "enabled", false) || !Prefs.b(c, "boot", true)) return;
        if (!Settings.canDrawOverlays(c)) return;
        Intent s = new Intent(c, PetService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s);
    }
}
