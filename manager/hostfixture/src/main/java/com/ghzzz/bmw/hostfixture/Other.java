package com.ghzzz.bmw.hostfixture;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Intent;
import android.os.Bundle;
import com.ghzzz.bmw.nativeprefs.Bridge;

/** Same UID and signing key, wrong calling component. */
public final class Other extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        startActivityForResult(Bridge.open("com.ghzzz.bmw.m.lab"), 1,
                ActivityOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
    }

    @Override protected void onActivityResult(int request, int code, Intent data) {
        if (code != RESULT_CANCELED || data != null) throw new AssertionError("unexpected data");
        android.util.Log.i("ManagerFixture", "empty result for wrong component");
        finish();
    }
}
