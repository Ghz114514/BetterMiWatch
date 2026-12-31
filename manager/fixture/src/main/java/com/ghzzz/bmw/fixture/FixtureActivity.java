package com.ghzzz.bmw.fixture;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

public final class FixtureActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView label = new TextView(this);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(19);
        boolean settings = getIntent().getComponent().getClassName().endsWith(".Settings");
        SharedPreferences prefs = getSharedPreferences("fixture", MODE_PRIVATE);
        String title = settings ? "Fixture Settings" : "Fixture Launcher";
        Runnable refresh = () -> label.setText(title + "\nLocal flag: " +
                (prefs.getBoolean("flag", false) ? "on" : "off"));
        label.setOnClickListener(view -> {
            prefs.edit().putBoolean("flag", !prefs.getBoolean("flag", false)).apply();
            refresh.run();
        });
        refresh.run();
        setContentView(label);
    }
}
