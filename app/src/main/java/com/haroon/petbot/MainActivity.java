package com.haroon.petbot;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

/** Setup + settings screen (built in code, no layout XML). */
public class MainActivity extends Activity {
    private TextView status;
    private Button toggle;
    private float dp;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Color.rgb(245, 247, 252));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (18 * dp);
        col.setPadding(p, p * 2, p, p * 2);
        sv.addView(col);

        TextView title = text("🤖 Desktop Pet Bot", 26, true);
        col.addView(title);
        col.addView(text("Tumhara chhota robot dost: screen par ghoomta hai, icons par baithta aur chadhta hai.", 14, false));

        status = text("", 14, false);
        status.setPadding(0, p, 0, p / 2);
        col.addView(status);

        col.addView(button("1) Overlay permission do (zaroori)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
            }
        }));
        col.addView(button("2) Accessibility on karo (icons par chadhne ke liye)", new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
        }));
        col.addView(button("3) Notifications allow karo (reminders)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
            }
        }));
        col.addView(button("4) Battery: Unrestricted karo (pet na ruke)", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (Throwable t) { }
            }
        }));

        toggle = button("", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (PetService.running) {
                    startService(new Intent(MainActivity.this, PetService.class).setAction(PetService.ACTION_STOP));
                } else if (!Settings.canDrawOverlays(MainActivity.this)) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                } else {
                    Prefs.put(MainActivity.this, "enabled", true);
                    startPet();
                }
                v.postDelayed(new Runnable() { @Override public void run() { refresh(); } }, 600);
            }
        });
        toggle.setBackgroundColor(Color.rgb(60, 150, 255));
        toggle.setTextColor(Color.WHITE);
        col.addView(toggle);

        col.addView(heading("Behaviour"));
        col.addView(check("Speech bubbles", "bubbles", true));
        col.addView(check("Text box buddy (keyboard/text box par baithe)", "textbox", true));
        col.addView(check("Apps ke buttons par bhi chadhe (sirf home screen nahi)", "allApps", false));
        col.addView(check("Phone start hote hi chalu ho", "boot", true));

        col.addView(heading("Look & speed"));
        col.addView(spinner("Size", "size", new String[]{"Chhota", "Medium", "Bara"}, 1));
        col.addView(spinner("Speed", "speed", new String[]{"Slow", "Normal", "Fast"}, 1));
        col.addView(skinSpinner());

        col.addView(heading("Reminders"));
        col.addView(check("Reminders on", "reminders", true));
        col.addView(check("Pani peene ka reminder", "water", true));
        col.addView(minutes("Pani har", "waterMins", new int[]{20, 30, 45, 60, 90}, 45));
        col.addView(check("Break ka reminder", "break", true));
        col.addView(minutes("Break har", "breakMins", new int[]{30, 45, 60, 90, 120}, 60));
        col.addView(check("Har ghante time batao", "hourly", true));
        col.addView(check("Notification bhi bhejo", "notify", true));

        col.addView(heading("Tips"));
        col.addView(text("• Pet par tap = reaction, double tap = bara jump, pakar kar kheencho/phenko = throw.\n"
                + "• Pet ko long-press karo = ye settings screen khulti hai.\n"
                + "• Pet band karne ke liye upar ka button ya notification ka Stop.\n"
                + "• Accessibility sirf icons/text boxes ki POSITION leti hai. Tumhara likha hua kabhi read ya save nahi hota.", 13, false));
        setContentView(sv);
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

    private void startPet() {
        Intent s = new Intent(this, PetService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
    }

    private void pushPrefs() {
        if (PetService.running) startService(new Intent(this, PetService.class).setAction(PetService.ACTION_REFRESH));
    }

    private void refresh() {
        boolean ov = Settings.canDrawOverlays(this);
        boolean ac = a11yOn();
        boolean run = PetService.running;
        status.setText((ov ? "✅" : "❌") + " Overlay permission\n"
                + (ac ? "✅" : "⚠️") + " Accessibility (icons/text boxes)" + (ac ? "" : " - band hai, pet sirf screen ke kinaron par chalega") + "\n"
                + (run ? "🟢 Pet chal raha hai" : "⚪ Pet band hai"));
        toggle.setText(run ? "Pet band karo" : "Pet chalu karo");
    }

    private boolean a11yOn() {
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        String me = new ComponentName(this, PetAccessibilityService.class).flattenToString();
        for (String x : s.split(":")) if (x.equalsIgnoreCase(me)) return true;
        return false;
    }

    // ------------------------------------------------------------ tiny UI helpers

    private TextView text(String t, int sp, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t); v.setTextSize(sp); v.setTextColor(Color.rgb(30, 35, 55));
        if (bold) v.setTypeface(v.getTypeface(), android.graphics.Typeface.BOLD);
        return v;
    }

    private TextView heading(String t) {
        TextView v = text(t, 17, true);
        v.setPadding(0, (int) (20 * dp), 0, (int) (4 * dp));
        return v;
    }

    private Button button(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t); b.setAllCaps(false); b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (6 * dp);
        b.setLayoutParams(lp);
        return b;
    }

    private CheckBox check(String label, final String key, boolean def) {
        CheckBox c = new CheckBox(this);
        c.setText(label); c.setChecked(Prefs.b(this, key, def));
        c.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton v, boolean on) { Prefs.put(MainActivity.this, key, on); pushPrefs(); }
        });
        return c;
    }

    private LinearLayout row(String label, Spinner sp) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL); r.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text(label, 14, false);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(t); r.addView(sp);
        return r;
    }

    private LinearLayout spinner(String label, final String key, String[] items, int def) {
        Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, items));
        sp.setSelection(Prefs.i(this, key, def));
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) {
                if (Prefs.i(MainActivity.this, key, -1) != pos) { Prefs.put(MainActivity.this, key, pos); pushPrefs(); }
            }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        return row(label, sp);
    }

    private LinearLayout skinSpinner() {
        final String[] skins = {"bolt", "bubblegum", "midnight", "mint", "sunny"};
        Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, skins));
        String cur = Prefs.s(this, "skin", "bolt");
        for (int i = 0; i < skins.length; i++) if (skins[i].equals(cur)) sp.setSelection(i);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) {
                if (!skins[pos].equals(Prefs.s(MainActivity.this, "skin", "bolt"))) { Prefs.put(MainActivity.this, "skin", skins[pos]); pushPrefs(); }
            }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        return row("Colour", sp);
    }

    private LinearLayout minutes(String label, final String key, final int[] vals, int def) {
        String[] names = new String[vals.length];
        for (int i = 0; i < vals.length; i++) names[i] = vals[i] + " min";
        Spinner sp = new Spinner(this);
        sp.setAdapter(new ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, names));
        int cur = Prefs.i(this, key, def);
        for (int i = 0; i < vals.length; i++) if (vals[i] == cur) sp.setSelection(i);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View v, int pos, long id) {
                if (Prefs.i(MainActivity.this, key, -1) != vals[pos]) Prefs.put(MainActivity.this, key, vals[pos]);
            }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        return row(label, sp);
    }
}
