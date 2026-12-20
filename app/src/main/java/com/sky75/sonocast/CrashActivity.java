package com.sky75.sonocast;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;

/** Runs in its own process so it can still open after the main app crashed. */
public final class CrashActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String text;
        try {
            FileInputStream in = openFileInput(SonoApp.CRASH_FILE);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            text = bo.toString("UTF-8");
        } catch (Exception e) {
            text = "No crash details were saved.";
        }
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.parseColor("#0B0F14"));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(40, 80, 40, 40);
        TextView head = new TextView(this);
        head.setText("SonoCast hit an error");
        head.setTextSize(22);
        head.setTextColor(Color.parseColor("#FF2D95"));
        box.addView(head);
        TextView hint = new TextView(this);
        hint.setText("Take a screenshot of this screen and send it to the developer.");
        hint.setTextColor(Color.parseColor("#7F8EA3"));
        box.addView(hint);
        TextView body = new TextView(this);
        body.setText(text);
        body.setTextSize(11);
        body.setTextColor(Color.parseColor("#E8F1F8"));
        body.setTextIsSelectable(true);
        box.addView(body);
        sv.addView(box);
        setContentView(sv);
    }
}
