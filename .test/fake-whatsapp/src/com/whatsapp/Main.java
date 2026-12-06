package com.whatsapp;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** Harmless stand-in for WhatsApp used only by the automated device test. */
public class Main extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView tv = new TextView(this);
        tv.setTextSize(22);
        tv.setPadding(40, 200, 40, 40);
        tv.setText("FAKE WHATSAPP\n(automated test stub)");
        setContentView(tv);
    }
}
