package com.ghzzz.bmw.m;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The system's own package-replacement event only; repairs the obsolete alias if needed. */
public final class LegacyLauncherRecoveryReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent != null && Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())
                && "com.ghzzz.bmw.m".equals(context.getPackageName())) {
            LauncherVisibility.recover(context);
        }
    }
}