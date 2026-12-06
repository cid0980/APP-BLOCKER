package com.whatsapp.w4b;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

/** Harmless stand-in for WhatsApp Business used only by the automated device test. */
public class Main extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView tv = new TextView(this);
        tv.setTextSize(22);
        tv.setPadding(40, 200, 40, 40);
        tv.setText("FAKE WA BUSINESS\n(automated test stub)");
        setContentView(tv);
    }
}
